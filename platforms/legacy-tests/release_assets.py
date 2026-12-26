"""Stage checked GP3D 20 server artifacts for CASTLEDCODEX. No remote operations."""
from hashlib import sha256
import json
from pathlib import Path
import re
import sys
from tempfile import TemporaryDirectory

from split import ROOT, require

# Modrinth can filter by Minecraft version and loader, but not by mapping generation.
# Use a single listing per game. Stock Beta Quilt needs Gen1 server mappings.
ORNITHE_FILES = {"b1.7.3": ("Gen1", "Gen2"), "1.7.10": ("Gen2", "Gen1")}


def report(file, version):
    data = json.loads((ROOT / file).read_text(encoding="utf-8"))
    require(data["version"] == version and data["publish"] is False, f"Unexpected report {file}")
    return data["artifacts"]


def paper_versions(fabric):
    # Paper is the listing for the entire Bukkit family, including pre-Paper releases.
    versions = ["1.7.10"]
    for minor, last_patch in ((8, 9), (9, 4), (10, 2), (11, 2), (12, 2), (13, 2)):
        versions.extend(f"1.{minor}" + (f".{patch}" if patch else "") for patch in range(last_patch + 1))
    return versions + fabric[:fabric.index("26.4.1") + 1]


def stage(version):
    require(re.fullmatch(r"\d+\.\d+\.\d+", version) and int(version.split(".")[0]) >= 20,
            "Expected a GP3D 20+ release version")
    split = report("build/reports/legacy/split.json", version)
    legacy = report("build/reports/legacy/artifacts.json", version)
    quilt, = report("platforms/quilt-26.4/build/reports/ranged.json", version)

    def one(items, loader):
        item, = [row for row in items if row["modrinth"] and loader in row["modrinth"]["loaders"]]
        return item

    fabric = one(split, "fabric")
    games = fabric["modrinth"]["game_versions"]
    neo = one(split, "neoforge")
    require(neo["held_versions"] == ["26.4", "26.4.1"], "Review the NeoForge login hold")
    candidates = [
        ("paper", "Bukkit", one(split, "bukkit")),
        ("fabric", "Fabric", fabric),
        ("neoforge", "NeoForge", neo),
        ("babric", "Babric", one(legacy, "babric")),
        ("quilt", "Quilt", quilt),
        ("legacy-fabric", "LegacyFabric", one(legacy, "legacy-fabric")),
    ]
    for game, generations in ORNITHE_FILES.items():
        for generation in generations:
            # Gen2 uses the unqualified name in the historical build.
            source = "OrnitheGen1" if generation == "Gen1" else "Ornithe"
            filename = f"GriefPrevention3D-{source}-{game}.jar"
            row, = [item for item in legacy if Path(item["path"]).name == filename]
            require(row["modrinth"]["game_versions"] == [game], f"Wrong game for {filename}")
            candidates.append(("ornithe", f"Ornithe{generation}-{game}", row))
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
            if suffix == "paper":
                name = "GriefPrevention3D.jar"  # Stable GitHub download for SpigotMC.
                loaders = ["bukkit", "folia", "paper", "purpur", "spigot"]
                targets = paper_versions(games)
            else:
                name = f"GriefPrevention3D-{label}-{version}.jar"
                loaders = row["modrinth"]["loaders"]
                targets = row["modrinth"]["game_versions"]
                require(loaders == [suffix], f"Wrong loader for {name}")
            require(targets and len(set(targets)) == len(targets), f"Invalid game versions for {name}")
            require(not set(row.get("held_versions", ())).intersection(targets), f"On hold: {name}")
            number = title = f"{version}+{suffix}"
            metadata = {"loaders": loaders, "game_versions": targets}
            if suffix == "ornithe":
                game, = targets
                primary, alternate = ORNITHE_FILES[game]
                number += f"-{game}"
                title = f"{number} ({primary} default, {alternate} alternate)"
                metadata["primary"] = label == f"Ornithe{primary}-{game}"
            metadata.update(name=title, version_number=number)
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
                r"-(?:Fabric|NeoForge|Quilt|Babric|LegacyFabric|OrnitheGen[12]-(?:b1\.7\.3|1\.7\.10))"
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
