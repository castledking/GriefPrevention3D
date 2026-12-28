"""Stage checked GP3D 20 server artifacts for CASTLEDCODEX. No remote operations."""
from hashlib import sha256
import json
from pathlib import Path
import re
import sys
from tempfile import TemporaryDirectory

from split import ROOT, contents, require


def report(file, version):
    data = json.loads((ROOT / file).read_text(encoding="utf-8"))
    require(data["version"] == version and data["publish"] is False, f"Unexpected report {file}")
    return data["artifacts"]


def bukkit_versions(fabric):
    # Match the pre-1.7.10 CraftBukkit builds in the SugarTab companion matrix.
    versions = ["b1.7.3", "b1.8.1", "1.0", "1.1", "1.2.2", "1.2.3", "1.2.4", "1.2.5",
                "1.3.2", "1.4.2", "1.4.5", "1.4.6", "1.4.7", "1.5.1", "1.5.2", "1.6.2",
                "1.6.4", "1.7.2", "1.7.5", "1.7.9", "1.7.10"]
    for minor, last_patch in ((8, 9), (9, 4), (10, 2), (11, 2), (12, 2), (13, 2)):
        versions.extend(f"1.{minor}" + (f".{patch}" if patch else "") for patch in range(last_patch + 1))
    return versions + fabric[:fabric.index("26.4.1") + 1]


def combined_bukkit(modern, beta):
    """Keep both verified inputs intact except for the old standalone entry point."""
    payload = contents(modern)
    require(b"main: me.ryanhamshire.GriefPrevention.GriefPrevention" in payload["plugin.yml"],
            "Bukkit entry point changed")
    early = ROOT / beta["path"]
    require(sha256(early.read_bytes()).hexdigest() == beta["sha256"], "Beta input changed after verification")
    adapters = contents(early)
    del adapters["plugin.yml"], adapters["com/griefprevention/poseidon/PoseidonPlugin.class"]
    path = ROOT / "build/combined-bukkit/GriefPrevention3D.jar"
    merged = contents(path)
    require(payload.items() <= merged.items(), "Bukkit release changed a modern file")
    require(adapters.items() <= merged.items(), "Bukkit release lost a historical file")
    classic = merged.keys() - payload.keys() - adapters.keys()
    require(all(name.startswith("com/griefprevention/poseidon/Classic") and name.endswith(".class")
                and int.from_bytes(merged[name][6:8], "big") <= 52 for name in classic),
            "Unexpected file or bytecode in Classic Bukkit adapter")
    for entry in ("BetaRuntime", "ClassicRuntime", "EarlyBukkit", "ClassicProtection",
                  "ClassicEntityProtection", "BetaProtection"):
        require(f"com/griefprevention/poseidon/{entry}.class" in merged, f"Missing Bukkit adapter {entry}")
    return path.read_bytes()


def stage(version):
    require(re.fullmatch(r"\d+\.\d+\.\d+", version) and int(version.split(".")[0]) >= 20,
            "Expected a GP3D 20+ release version")
    split = report("build/reports/legacy/split.json", version)
    legacy = report("build/reports/legacy/artifacts.json", version)
    ornithe, = report("platforms/historical-fabric/build/reports/ranged.json", version)
    quilt, = report("platforms/quilt-26.4/build/reports/ranged.json", version)

    def one(items, loader):
        item, = [row for row in items if row["modrinth"] and loader in row["modrinth"]["loaders"]]
        return item

    fabric = one(split, "fabric")
    games = fabric["modrinth"]["game_versions"]
    neo = one(split, "neoforge")
    require(neo["held_versions"] == ["26.4", "26.4.1"], "Review the NeoForge login hold")
    candidates = [
        ("bukkit", "Bukkit", one(split, "bukkit")),
        ("fabric", "Fabric", fabric),
        ("neoforge", "NeoForge", neo),
        ("babric", "Babric", one(legacy, "babric")),
        ("quilt", "Quilt", quilt),
        ("legacy-fabric", "LegacyFabric", one(legacy, "legacy-fabric")),
        ("forge", "Forge-1.7.10", one(legacy, "forge")),
        ("ornithe", "Ornithe", ornithe),
    ]
    # Keep single-generation downloads on GitHub for pinned installations.
    for game in ("b1.7.3", "1.7.10"):
        for generation in ("Gen1", "Gen2"):
            # Gen2 uses the unqualified name in the historical build.
            source = "OrnitheGen1" if generation == "Gen1" else "Ornithe"
            filename = f"GriefPrevention3D-{source}-{game}.jar"
            row, = [item for item in legacy if Path(item["path"]).name == filename]
            require(row["modrinth"]["game_versions"] == [game], f"Wrong game for {filename}")
            candidates.append((None, f"Ornithe{generation}-{game}", row))
    output = ROOT / "build/release-assets"
    manifest = f"GriefPrevention3D-{version}.json"
    artifacts = []
    # Complete validation before replacing the previous local staging directory.
    with TemporaryDirectory(dir=output.parent) as work:
        temp = Path(work)
        for suffix, label, row in candidates:
            original = ROOT / row["path"]
            data = original.read_bytes()
            size, digest = len(data), sha256(data).hexdigest()
            require(0 < size <= 5_000_000 and size == row["bytes"] and digest == row["sha256"],
                    f"Checked input changed or exceeds 5 MB: {original}")
            name = f"GriefPrevention3D-{label}-{version}.jar"
            loaders = row["modrinth"]["loaders"]
            targets = row["modrinth"]["game_versions"]
            if suffix == "bukkit":
                data = combined_bukkit(original, one(legacy, "bukkit"))
                size, digest = len(data), sha256(data).hexdigest()
                require(size <= 5_000_000, "Combined Bukkit download exceeds 5 MB")
                loaders = ["bukkit", "folia", "paper", "purpur", "spigot"]
                targets = bukkit_versions(games)
            else:
                expected = suffix or "ornithe"
                require(loaders == [expected], f"Wrong loader for {name}")
            require(targets and len(set(targets)) == len(targets), f"Invalid game versions for {name}")
            require(not set(row.get("held_versions", ())).intersection(targets), f"On hold: {name}")
            metadata = None
            title = "GitHub only"
            if suffix:
                title = f"{version}+{suffix}"
                metadata = {"loaders": loaders, "game_versions": targets, "name": title, "version_number": title,
                            "environment": "dedicated_server_only", "filename": "GriefPrevention3D.jar",
                            "version_type": "release"}
            artifacts.append({"name": name, "bytes": size, "sha256": digest, "modrinth": metadata})
            (temp / name).write_bytes(data)
            print(f"{title}  {len(targets)} game versions  {size:,} bytes  {name}")
        result = {"version": version, "publish": False, "artifacts": artifacts}
        (temp / manifest).write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
        require(not output.is_symlink(), f"Refusing linked staging directory: {output}")
        output.mkdir(exist_ok=True)
        old = list(output.iterdir())
        for path in old:
            require(path.is_file() and not path.is_symlink() and re.fullmatch(
                r"GriefPrevention3D(?:\.jar|-\d+\.\d+\.\d+\.json|"
                r"-(?:Bukkit|Fabric|NeoForge|Quilt|Babric|LegacyFabric|Forge-1\.7\.10|Poseidon-b1\.7\.3|Ornithe|"
                r"OrnitheGen[12]-(?:b1\.7\.3|1\.7\.10))"
                r"-\d+\.\d+\.\d+\.jar)", path.name),
                f"Unexpected file in staging directory: {path}")
        staged = {path.name for path in temp.iterdir()}
        for row in artifacts:
            (temp / row["name"]).replace(output / row["name"])
        for path in old:
            if path.name not in staged:
                path.unlink()
        (temp / manifest).replace(output / manifest)


if __name__ == "__main__":
    stage(sys.argv[1])
