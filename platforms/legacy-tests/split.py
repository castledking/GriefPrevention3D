"""Verify local split candidates against the checked Universal build. No publishing."""
import hashlib
import json
from pathlib import Path
import sys
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]


def require(ok, message):
    if not ok:
        raise ValueError(message)


def contents(path):
    with ZipFile(path) as jar:
        entries = [entry for entry in jar.infolist() if not entry.is_dir()]
        data = {entry.filename: jar.read(entry) for entry in entries}
        require(len(data) == len(entries), f"Duplicate entries in {path}")
        return data


def verify(version, universal, bukkit, core, directory, fabric, neoforge, neo_control, login_report):
    reference = contents(universal)
    shared = contents(core).keys() | {name for name in reference if name.startswith(
        ("dev/faststats/", "META-INF/licenses/", "messages"))}
    shared.update({"alias.yml", "messages.yml", "META-INF/faststats.properties", "META-INF/faststats/griefprevention3d.token"})
    # Only draft the additional historical Bukkit tags. The public ranges remain
    # with the existing publisher. Do not combine the two mod loaders' game lists.
    candidates = [
        ("Bukkit", ["bukkit", "spigot"], ["1.7.10"]),
        ("Fabric", ["fabric"], fabric.split(",")),
        ("NeoForge", ["neoforge"], neoforge.split(",")),
    ]
    artifacts, covered = [], set()
    for label, loaders, games in candidates:
        # The configured NeoForge betas can fail during vanilla login even with
        # no mods installed. Keep the adapters, but withhold these new draft tags.
        held = [v for v in games if label == "NeoForge" and v in ("26.4", "26.4.1")]
        tags = [v for v in games if v not in held]
        path = Path(directory) / f"GriefPrevention3D-{label}-{version}.jar"
        size = path.stat().st_size
        require(0 < size <= 5_000_000, f"{label} outside the 5 MB budget")
        if label == "NeoForge":
            # verifyLoginJars checks every addition to the unmodified control, down
            # to the exact Mixin bytes. Require that same JAR under the split name.
            verified = json.loads(Path(login_report).read_text(encoding="utf-8"))
            require(verified["held_versions"] == held and verified["publish"] is False,
                    "NeoForge login hold changed")
            require(verified["control_sha256"] == hashlib.sha256(Path(neo_control).read_bytes()).hexdigest(),
                    "NeoForge control differs from the checked base JAR")
            require(verified["ranged"]["sha256"] == hashlib.sha256(path.read_bytes()).hexdigest(),
                    "NeoForge split differs from the checked ranged JAR")
            data = contents(neo_control)
        else:
            data = contents(path)
        require(all(reference.get(k) == v for k, v in data.items()), f"{label} differs from Universal")
        if label == "Bukkit":
            require(path.read_bytes() == Path(bukkit).read_bytes() and "plugin.yml" in data, "Bukkit plugin changed")
        else:
            family = label.lower()
            index = f"META-INF/griefprevention3d/{family}-adapters.properties"
            descriptor = {"fabric.mod.json"} if family == "fabric" else {"META-INF/mods.toml", "META-INF/neoforge.mods.toml"}
            mixins = {name for name in reference if name.endswith(".mixins.json")
                      and ("-neoforge-" in name) == (family == "neoforge")}
            classes = {name for name in reference if name.startswith(f"com/griefprevention/{family}/")}
            expected = shared | classes | mixins | descriptor | {index}
            require(data.keys() == expected, f"Missing or foreign {label} entries: {data.keys() ^ expected}")
        covered.update(data)
        artifacts.append({
            "path": str(path.relative_to(ROOT)), "bytes": size,
            "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
            "github": {"name": path.name, "label": f"Experimental {label} standalone"},
            "held_versions": held,
            "modrinth": {"game_versions": tags, "loaders": loaders, "version_type": "alpha"},
        })
        print(f"Checked {path.name} ({size} bytes)")
    require(covered == reference.keys(), f"Unassigned Universal files: {reference.keys() - covered}")
    return {"version": version, "publish": False, "artifacts": artifacts}


if __name__ == "__main__":
    report = ROOT / "build/reports/legacy/split.json"
    report.parent.mkdir(parents=True, exist_ok=True)
    report.unlink(missing_ok=True)
    report.write_text(json.dumps(verify(*sys.argv[1:]), indent=2) + "\n", encoding="utf-8")
