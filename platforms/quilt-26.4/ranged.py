"""Assemble the isolated Quilt candidate from the two verified adapter families."""
import csv
import hashlib
import json
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

INDEX = "META-INF/griefprevention3d/fabric-adapters.properties"
BOOT = "com.griefprevention.fabric.bootstrap.RangedQuiltBootstrap"
NATIVE = "com.griefprevention.fabric.bootstrap.QuiltEntrypoint"
PACKAGE = "com.griefprevention.quilt.mixin"
# Hold new rows for review until one adapter and the proper API requirement cover them.
FABRIC_API = ["1.14.4", "1.15.2", "1.16.5", "1.17.1", "1.18.2", "1.19.4", "1.20.1",
              "1.21.1", "1.21.11", "26.1", "26.2", "26.3"]
STANDALONE = ["26.4", "26.4.1"]


def require(condition, message):
    if not condition:
        raise ValueError(message)


def encoded(value):
    return (json.dumps(value, indent=2) + "\n").encode()


def classname(name):
    return name.replace(".", "/") + ".class"


def supported_games():
    with open("../legacy-tests/modern/results.csv", newline="") as source:
        tested = {(row["server"], row["minecraft"]) for row in csv.DictReader(source)
                  if all(row[key] == "pass" for key in ("dedicated_boot", "client_create", "client_restart"))}
    for server, versions in (("Quilt", FABRIC_API), ("Quilt standalone", STANDALONE)):
        for version in versions:
            require((server, version) in tested, f"No gameplay and restart record for {server} {version}")
    return FABRIC_API + STANDALONE


def build(fabric, adapter, standalone, entry, version):
    games = supported_games()
    with ZipFile(fabric) as base, ZipFile(adapter) as relocated, ZipFile(standalone) as native:
        data = {i.filename: base.read(i) for i in base.infolist() if not i.is_dir()}
        meta = json.loads(data["fabric.mod.json"])
        quilt = json.loads(native.read("fabric.mod.json"))
        require(meta["version"] == quilt["version"] == version, "Adapter versions differ")
        require(quilt["depends"]["minecraft"] == STANDALONE, "Unexpected standalone releases")
        require(meta["entrypoints"]["main"] == ["com.griefprevention.fabric.bootstrap.UniversalFabricBootstrap"],
                "Unexpected Fabric initializer")
        meta.update(name=quilt["name"], description="Quilt server mod. Requires matching Fabric API through 26.3.",
                    environment="server", entrypoints={"main": [BOOT]},
                    depends={"quilt_loader": ">=0.30.2", "minecraft": games, "java": ">=8"})
        data[classname(BOOT)] = entry.read_bytes()
        require(int.from_bytes(data[classname(BOOT)][6:8], "big") == 52, "Expected Java 8 bootstrap")
        expected = {name.replace("/fabric/", "/quilt/") for name in native.namelist()
                    if name.startswith("com/griefprevention/fabric/") and name.endswith(".class")
                    and "/bootstrap/" not in name}
        expected.add(classname(NATIVE))
        require(expected == {name for name in relocated.namelist() if name.endswith(".class")},
                "Unexpected relocated class set")
        for name in relocated.namelist():
            if not name.endswith(".class"):
                continue
            require(name not in data, f"Adapter collision at {name}")
            data[name] = relocated.read(name)
            require(b"net/fabricmc/fabric/api/" not in data[name], f"Fabric API reference in {name}")
        require(classname(NATIVE) in data and b"com/griefprevention/quilt/QuiltPlatform" in data[classname(NATIVE)],
                "Missing relocated Quilt initializer")

        for source in quilt["mixins"]:
            hooks = json.loads(native.read(source))
            require(hooks["required"] and hooks["plugin"].endswith(".AdapterMixinGate"), "Missing mixin gate")
            # All configs are parsed on Java 8 before the package gate selects only one adapter.
            hooks.update(package=PACKAGE, compatibilityLevel="JAVA_8")
            for mixin in hooks["mixins"]:
                require(classname(PACKAGE + "." + mixin) in data, f"Missing {mixin}")
            target = "quilt26_4-" + source
            meta["mixins"].append(target)
            data[target] = encoded(hooks)
        data["fabric.mod.json"] = encoded(meta)
        index = data[INDEX].decode()
        require("adapters=mc26_1," in index and "adapter.mc26_1.minecraft=>=26.1 <26.5-" in index,
                "Unexpected Fabric adapter ranges")
        index = index.replace("adapters=mc26_1,", "adapters=quilt26_4,mc26_1,")
        index = index.replace(">=26.1 <26.5-", ">=26.1 <26.4-")
        data[INDEX] = (index + "\nadapter.quilt26_4.minecraft=>=26.4 <=26.4.1\n"
                       f"adapter.quilt26_4.entrypoint={NATIVE}\nadapter.quilt26_4.mixins={PACKAGE}\n").encode()

    path = Path(f"build/ranged/GriefPrevention3D-Quilt-{version}.jar")
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, "w") as jar:
        for name in sorted(data):
            jar.writestr(ZipInfo(name), data[name], compress_type=ZIP_DEFLATED)
    require(0 < path.stat().st_size <= 5_000_000, "Outside the 5 MB budget")
    candidate = {
        "path": str(path.resolve().relative_to(Path(__file__).resolve().parents[2])),
        "bytes": path.stat().st_size,
        "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
        "github": {"name": path.name, "label": "Quilt server, matching Fabric API required through 26.3"},
        "modrinth": {"loaders": ["quilt"], "game_versions": games, "version_type": "alpha"},
    }
    report = Path("build/reports/ranged.json")
    report.parent.mkdir(parents=True, exist_ok=True)
    report.write_bytes(encoded({"version": version, "publish": False, "artifacts": [candidate]}))
    print(f"Checked {path.name} ({path.stat().st_size} bytes) for {len(games)} Quilt versions")


if __name__ == "__main__":
    build(*map(Path, sys.argv[1:5]), sys.argv[5])
