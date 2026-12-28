"""Verify the gated NeoForge split against the unmodified adapters and login controls."""
import hashlib
import json
from pathlib import Path
import sys
import tomllib
from zipfile import ZipFile

MANIFEST = "META-INF/MANIFEST.MF"
METADATA = "META-INF/neoforge.mods.toml"
LOGIN = "gp3d-neocompat.mixins.json"
FILTER = "com/griefprevention/neocompat/mixin/FilterRegistrationMixin.class"
GATE = "com/griefprevention/neocompat/FilterVersionGate.class"
VERSIONS = "gp3d-neocompat-versions.txt"
ENTRY = "com/griefprevention/neocompat/NeoCompatibility.class"
PROTECTION = "griefprevention3d-neoforge.mixins.json"
REQUIRED = {
    "neoforge": ("required", "[26.4.0.4-beta],[26.4.0.34-beta],[26.4.1.5-beta],[26.4.1.6-beta],[26.4.1.7-beta]", "SERVER"),
    "minecraft": ("required", "[26.4],[26.4.1]", "SERVER"),
}


def require(test, message):
    if not test:
        raise SystemExit(message)


def contents(path):
    with ZipFile(path) as jar:
        files = [name for name in jar.namelist() if not name.endswith("/")]
        require(len(files) == len(set(files)), f"Duplicate entries in {path}")
        return {name: jar.read(name) for name in files}


def verify(path, files, mod_id, configs, dependencies):
    size = path.stat().st_size
    require(size <= 5_000_000, f"{path} exceeds the JAR budget")
    meta = tomllib.loads(files[METADATA].decode())
    mod, = meta["mods"]
    require(mod["modId"] == mod_id and mod["displayTest"] == "IGNORE_ALL_VERSION", f"Wrong mod in {path}")
    deps = meta["dependencies"][mod_id]
    actual = {dep["modId"]: (dep["type"], dep["versionRange"], dep["side"]) for dep in deps}
    require(len(deps) == len(actual) and actual == dependencies, f"Recheck the loader allowlist in {path}")
    require([m["config"] for m in meta["mixins"]] == configs, f"Unexpected Mixin list in {path}")
    for name in configs:
        mixin = json.loads(files[name])
        require(mixin["required"], f"Optional Mixin config {name}")
        if name == LOGIN:
            require(mixin["server"] == ["FilterRegistrationMixin"] and mixin["injectors"]["defaultRequire"] == 1,
                    "Login filter must run on dedicated servers")
        for key in ("mixins", "server"):
            for cls in mixin.get(key, []):
                target = mixin["package"].replace(".", "/") + "/" + cls.replace(".", "/") + ".class"
                require(target in files, f"Missing {target}")
    for name, data in files.items():
        if name.endswith(".class"):
            require(data[:4] == b"\xca\xfe\xba\xbe" and int.from_bytes(data[6:8], "big") <= 65,
                    f"Unexpected class format in {name}")
    return dict(name=path.name, version=mod["version"], bytes=size, sha256=hashlib.sha256(path.read_bytes()).hexdigest())


def verify_ranged(split_path, ranged_path, companion):
    split, candidate = map(contents, (split_path, ranged_path))
    additions = {LOGIN, FILTER, GATE, VERSIONS}
    require(additions.isdisjoint(split), "Login fix leaked into the unmodified control")
    require(candidate.keys() == split.keys() | additions, "Unexpected ranged JAR contents")
    for name in split.keys() - {METADATA}:
        require(candidate[name] == split[name], f"Modified split file {name}")
    require(candidate[METADATA].startswith(split[METADATA]), "Changed split loader declaration")
    require(candidate[FILTER] == companion[FILTER], "Ranged filter differs from companion")
    config = json.loads(candidate[LOGIN])
    require(config["plugin"] == GATE.removesuffix(".class").replace("/", ".") and config["compatibilityLevel"] == "JAVA_17"
            and not config.get("mixins") and not config.get("client"), "Invalid ranged server filter gate")
    require(int.from_bytes(candidate[GATE][6:8], "big") <= 61, "Filter gate must load on Java 17")
    versions = candidate[VERSIONS].decode().splitlines()
    require(",".join(f"[{v}]" for v in versions) == REQUIRED["neoforge"][1], "Incorrect ranged allowlist")
    base = tomllib.loads(split[METADATA].decode())
    configs = [m["config"] for m in base["mixins"]]
    deps = {d["modId"]: (d["type"], d["versionRange"], d["side"])
            for d in base["dependencies"]["griefprevention3d"]}
    deps["gp3d_neocompat"] = ("incompatible", "[0,)", "SERVER")
    result = verify(ranged_path, candidate, "griefprevention3d", configs + [LOGIN], deps)
    return dict(result, enabled_versions=versions)


def main(adapter_path, companion_path, standalone_path, split_path, ranged_path):
    output = Path("build/reports/login.json")
    output.unlink(missing_ok=True)
    adapter, companion, standalone = map(contents, (adapter_path, companion_path, standalone_path))
    require(companion.keys() == {MANIFEST, METADATA, ENTRY, FILTER, LOGIN}, "Companion must contain only the login fix")
    diagnostic = verify(companion_path, companion, "gp3d_neocompat", [LOGIN], REQUIRED)
    deps = dict(REQUIRED, gp3d_neocompat=("incompatible", "[0,)", "SERVER"))
    combined = verify(standalone_path, standalone, "griefprevention3d", [PROTECTION, LOGIN], deps)
    ranged = verify_ranged(split_path, ranged_path, companion)
    require(diagnostic["version"] == combined["version"] == ranged["version"], "Version mismatch")
    index = standalone["META-INF/griefprevention3d/neoforge-adapters.properties"].splitlines()
    require(b"adapters=mc26_1" in index, "Expected only the 26.x adapter")
    require({MANIFEST, "messages.yml", "alias.yml", "dev/faststats/internal/LoggerFactory.class"} <= standalone.keys(),
            "Missing standalone runtime resources")
    for name in adapter.keys() - {MANIFEST, METADATA}:
        require(standalone.get(name) == adapter[name], f"Modified or missing adapter file {name}")
    for name in (LOGIN, FILTER):
        require(standalone.get(name) == companion[name], f"Different filter file {name}")
    for name in standalone.keys() - adapter.keys() - {LOGIN, FILTER, "alias.yml", "META-INF/faststats.properties"}:
        require(name.startswith("dev/faststats/") or (name.startswith("messages") and name.endswith(".yml")),
                f"Unexpected standalone file {name}")
    require(ENTRY not in standalone and "fabric.mod.json" not in standalone, "Mixed loaders or duplicate entrypoint")
    report = dict(publish=False, held_versions=["26.4", "26.4.1"], companion=diagnostic,
                  control_sha256=hashlib.sha256(split_path.read_bytes()).hexdigest(),
                  standalone=combined, ranged=ranged)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(report, indent=2) + "\n")


if __name__ == "__main__":
    main(*map(Path, sys.argv[1:]))
