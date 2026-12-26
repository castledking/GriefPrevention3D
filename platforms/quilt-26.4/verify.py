"""Check the standalone JAR without starting a server or publishing anything."""
import hashlib
import json
from pathlib import Path
import sys
from zipfile import ZipFile


def require(condition, message):
    if not condition:
        raise ValueError(message)


path = Path(sys.argv[1]).resolve()
games = ["26.4", "26.4.1"]
require(0 < path.stat().st_size <= 5_000_000, "Outside the 5 MB budget")
with ZipFile(path) as jar:
    files = set(jar.namelist())
    require(len(files) == len(jar.namelist()), "Duplicate JAR entries")
    require({"alias.yml", "messages.yml", "META-INF/faststats.properties"} <= files, "Missing resources")
    meta = json.loads(jar.read("fabric.mod.json"))
    require(meta["id"] == "griefprevention3d" and meta["environment"] == "server", "Wrong mod or side")
    require(meta["depends"] == {"minecraft": games, "quilt_loader": ">=0.31.0-beta.9", "java": ">=25"},
            "Unexpected runtime requirements")
    entrypoint, = meta["entrypoints"]["main"]
    index = jar.read("META-INF/griefprevention3d/fabric-adapters.properties").decode().splitlines()
    require("adapter.quilt26_4.entrypoint=" + entrypoint in index and entrypoint.replace(".", "/") + ".class" in files,
            "Missing or mismatched Quilt entrypoint")
    require(meta["mixins"] == ["griefprevention3d.mixins.json", "gp3d.quilt.mixins.json"], "Missing protection config")
    for config in meta["mixins"]:
        hooks = json.loads(jar.read(config))
        require(hooks["required"] and hooks["mixins"], f"Disabled hooks in {config}")
        for name in hooks["mixins"]:
            require((hooks["package"] + "." + name).replace(".", "/") + ".class" in files, f"Missing {name}")
    for name in files:
        require(not name.endswith(".jar"), f"Nested archive {name}")
        if name.endswith(".class"):
            require(not name.startswith(("net/minecraft/", "net/fabricmc/", "org/quiltmc/", "com/griefprevention/fixture/")),
                    f"Bundled game, loader or test class {name}")
            data = jar.read(name)
            require(data[:4] == b"\xca\xfe\xba\xbe" and int.from_bytes(data[6:8], "big") <= 65, f"Wrong bytecode {name}")
            require(b"net/fabricmc/fabric/api/" not in data, f"Fabric API dependency in {name}")

report = Path("build/reports/quilt.json")
report.parent.mkdir(parents=True, exist_ok=True)
candidate = {
    "path": str(path.relative_to(Path(__file__).resolve().parents[2])),
    "bytes": path.stat().st_size,
    "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
    "github": {"name": path.name, "label": "Experimental Quilt 26.4 and 26.4.1 standalone server"},
    "modrinth": {"loaders": ["quilt"], "game_versions": games, "version_type": "alpha"},
}
report.write_text(json.dumps({"version": meta["version"], "publish": False, "artifacts": [candidate]},
                             indent=2) + "\n", encoding="utf-8")
print(f"Checked {path.name} ({path.stat().st_size} bytes)")
