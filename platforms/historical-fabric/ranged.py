"""Bundle the four checked Calamus remaps and one identical copy of the server runtime."""
import hashlib
import json
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

from server_libraries import ORNITHE_GAMES, ornithe_versions

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "legacy-tests"))
from artifacts import MAPPINGS, ROOT, verify

SOURCE = "com/griefprevention/historical/"
PREFIX = "com/griefprevention/ornithe/"
GATE = PREFIX + "AdapterGate"
# Remap once per era and generation. The same Calamus names cover the tested patches.
BUILD_GAMES = {"beta": "b1.7.3", "release": "1.7.10"}
# The required target which distinguishes the two eras within each mapping generation.
MARKERS = {"beta1": "C_3881094", "beta2": "C_72739095", "release1": "C_4354908", "release2": "C_05587068"}


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def encoded(data):
    return (json.dumps(data, indent=2) + "\n").encode()


def build(gate, version):
    files = {GATE + ".class": gate.read_bytes()}
    configs = []
    common = None
    for era, game in BUILD_GAMES.items():
        for gen, platform in (("1", "OrnitheGen1"), ("2", "Ornithe")):
            key = era + gen
            target = PREFIX + key + "/"
            jar = Path(f"build/libs/GriefPrevention3D-{platform}-{game}.jar")
            verify(jar, platform, game, version)
            with ZipFile(jar) as original:
                shared = {n: original.read(n) for n in original.namelist()
                          if not n.endswith("/") and not n.startswith(SOURCE)}
                mod = json.loads(shared.pop("fabric.mod.json"))
                mixins = json.loads(shared.pop("gp3d.historical.mixins.json"))
                if common is None:
                    common = shared
                require(shared == common, f"Different shared payload in {jar}")
                expected = {target + n[len(SOURCE):] for n in original.namelist()
                            if n.startswith(SOURCE) and n.endswith(".class")}
            with ZipFile(f"build/ornithe/{key}.jar") as relocated:
                classes = [n for n in relocated.namelist() if n.endswith(".class")]
                require(len(classes) == len(expected) and set(classes) == expected, f"Class mismatch in {key}")
                for name in classes:
                    payload = relocated.read(name)
                    require(SOURCE.encode() not in payload, f"Unrelocated reference in {name}")
                    files[name] = payload
            require(("Lnet/minecraft/" + MAPPINGS[platform] + ";").encode()
                    in files[target + "mixin/MiningMixin.class"], f"Wrong generation for {key}")
            marker = "ChunkStorageMixin" if era == "beta" else "ConnectionMixin"
            require(("Lnet/minecraft/unmapped/" + MARKERS[key] + ";").encode()
                    in files[target + "mixin/" + marker + ".class"], f"Wrong game for {key}")
            mixins.update(package=(target + "mixin").replace("/", "."), plugin=GATE.replace("/", "."))
            configs.append(f"gp3d.ornithe.{key}.mixins.json")
            files[configs[-1]] = encoded(mixins)

    require(not common.keys() & files.keys(), "Shared payload overlaps Ornithe adapters")
    files.update(common)
    mod.update(name="GriefPrevention3D (Ornithe, experimental)", mixins=configs)
    mod["depends"]["minecraft"] = ornithe_versions()
    files["fabric.mod.json"] = encoded(mod)
    output = Path(f"build/libs/GriefPrevention3D-Ornithe-{version}.jar")
    with ZipFile(output, "w") as archive:
        for name, payload in sorted(files.items()):
            if name.endswith(".class"):
                require(payload[:4] == b"\xca\xfe\xba\xbe" and int.from_bytes(payload[6:8], "big") <= 52,
                        f"Expected Java 8 class {name}")
            archive.writestr(ZipInfo(name), payload, compress_type=ZIP_DEFLATED)
    require(0 < output.stat().st_size <= 5_000_000, "Ranged Ornithe JAR exceeds 5 MB")
    return {
        "path": str(output.resolve().relative_to(ROOT)), "bytes": output.stat().st_size,
        "sha256": hashlib.sha256(output.read_bytes()).hexdigest(),
        "github": {"name": output.name, "label": "Ornithe servers, Gen1 and Gen2"},
        "modrinth": {"game_versions": list(ORNITHE_GAMES), "loaders": ["ornithe"], "version_type": "release"},
    }


if __name__ == "__main__":
    report = Path("build/reports/ranged.json")
    report.parent.mkdir(parents=True, exist_ok=True)
    report.unlink(missing_ok=True)
    artifact = build(Path(sys.argv[1]), sys.argv[2])
    report.write_bytes(encoded({"version": sys.argv[2], "publish": False, "artifacts": [artifact]}))
    print(f"Checked {artifact['path']} ({artifact['bytes']} bytes)")
