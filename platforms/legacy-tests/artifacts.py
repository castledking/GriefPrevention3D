"""Build a local candidate manifest. No credentials, remote writes or release side effects."""
import hashlib
import json
from pathlib import Path
import sys
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
GP = "com/griefprevention/"
# The server interaction manager is a required Mixin target. Check its actual binary name
# so a Gen1, Gen2, Babric or Legacy Fabric remap cannot silently be packaged under another label.
MAPPINGS = {
    "Ornithe": "unmapped/C_14230742",
    "OrnitheGen1": "unmapped/C_2128050",
    "Babric": "class_70",
    "LegacyFabric": "class_799",
}
# Platform, Minecraft tag, Modrinth loader, precise GitHub asset label. The companion
# requires a hybrid and the Bukkit plugin. No standalone loader tag describes that contract.
TARGETS = [
    ("Poseidon", "b1.7.3", "bukkit", "Beta CraftBukkit, Poseidon or UberBukkit"),
    ("Babric", "b1.7.3", "babric", "Babric upstream intermediary, Fabric Loader"),
    ("Ornithe", "b1.7.3", "ornithe", "Ornithe Gen2, Fabric Loader"),
    ("OrnitheGen1", "b1.7.3", "ornithe", "Ornithe Gen1 server, Fabric or Quilt Loader"),
    ("Ornithe", "1.7.10", "ornithe", "Ornithe Gen2, Fabric or Quilt Loader"),
    ("OrnitheGen1", "1.7.10", "ornithe", "Ornithe Gen1, Fabric or Quilt Loader"),
    ("LegacyFabric", "1.7.10", "legacy-fabric", "Legacy Fabric"),
    ("Forge", "1.7.10", "forge", "Native Forge 1614"),
    ("Crucible", "1.7.10", None, "Crucible 5.4 or Thermos 57/58 companion, requires the matching GP3D plugin"),
    ("Thermos", "1.7.10", None, "Thermos 57/58 Bukkit plugin, requires the Crucible companion for machines"),
]


def verify(path, platform, game, version=None):
    def require(condition, reason):
        if not condition:
            raise ValueError(f"{path}: {reason}")

    require(0 < path.stat().st_size <= 5_000_000, "outside legacy artifact size budget")
    with ZipFile(path) as archive:
        names = archive.namelist()
        require(len(set(names)) == len(names), "duplicate entries")
        for name in names:
            require(not name.endswith(".jar") and not name.startswith(("gp3d.fixture.", GP + "fixture/")),
                    f"test or nested payload {name}")
            if name.endswith(".class"):
                require(name.startswith(GP) or name == "me/ryanhamshire/GriefPrevention/Alias.class"
                        or (platform == "Thermos" and name.startswith("me/ryanhamshire/GriefPrevention/")),
                        f"bundled dependency or game class {name}")
                require("Fixture" not in name and "Probe" not in name, f"test class {name}")
                data = archive.read(name)
                require(data[:4] == b"\xca\xfe\xba\xbe" and int.from_bytes(data[6:8], "big") <= 52,
                        f"invalid Java 8 class {name}")
        if platform == "Thermos":
            plugin = archive.read("plugin.yml").decode()
            require(f'version: "{version}"' in plugin and "main: me.ryanhamshire.GriefPrevention.GriefPrevention" in plugin,
                    "wrong Thermos plugin")
            require(GP + "thermos/InterfaceCalls.class" in names and GP + "thermos/AdaptPlugin.class" not in names,
                    "wrong Thermos adapter")
            require("me/ryanhamshire/GriefPrevention/GriefPrevention.class" in names
                    and not {"gp3d-crucible.marker", "fabric.mod.json", "gp3d-legacy.properties"}.intersection(names),
                    "wrong Thermos payload")
            return
        bridge = platform == "Crucible"
        for entry in ("gp3d-legacy.properties", GP + "legacy/LegacyClaims.class", GP + "legacy/LegacyDataFolder.class",
                      GP + "persistence/ClaimFileStore.class", GP + "internal/lib/snakeyaml/Yaml.class"):
            require((entry in names) != bridge, f"wrong shared payload {entry}")
        if platform in ("Forge", "Poseidon") or platform in MAPPINGS:
            for entry in (GP + "legacy/LegacyMessages.class", GP + "legacy/LegacyTrustList.class",
                          "gp3d-locales.txt", "legacy-messages.yml"):
                require(entry in names, f"missing legacy message support {entry}")
            require(b"claim #" not in archive.read("gp3d-legacy.properties").lower(),
                    "legacy defaults expose internal claim numbers")
            locales = archive.read("gp3d-locales.txt").decode().splitlines()
            require(sorted(locales) == sorted(p.name for p in (ROOT / "src/main/resources").glob("messages_*.yml")),
                    "legacy locale index differs from Paper")
            for name in locales:
                require(archive.read("Lang/" + name) == (ROOT / "src/main/resources" / name).read_bytes(),
                        f"legacy translation differs from Paper: {name}")
        require(("gp3d-crucible.marker" in names) == bridge, "wrong machine guard mode")
        require(("plugin.yml" in names) == (platform == "Poseidon"), "unexpected Bukkit metadata")
        require(("fabric.mod.json" in names) == (platform in MAPPINGS), "unexpected Fabric metadata")
        if platform in MAPPINGS:
            meta = json.loads(archive.read("fabric.mod.json"))
            expected = "1.0.0-beta." + game[3:] if game.startswith("b1.") else game
            games = meta["depends"]["minecraft"]
            if platform == "LegacyFabric":
                require(games == [f"1.7.{n}" for n in range(6, 11)],
                        "unexpected Legacy Fabric range")
            else:
                require(games == expected, "wrong game")
            require(meta["environment"] == "server", "wrong environment")
            require(version is None or meta["version"] == version, "wrong mod version")
            mixin = json.loads(archive.read("gp3d.historical.mixins.json"))
            required = {"MiningMixin", "LightningMixin", "ProjectileMixin", "EggMixin", "LavaMixin",
                        "MachineReferencesMixin", "ChestStorageMixin", "DispenserStorageMixin", "FurnaceStorageMixin"}
            release = {"FireballMixin", "FireballIgnitionMixin", "PotionMixin", "RemoteChannelMixin", "ConnectionMixin",
                       "BrewingStandStorageMixin", "HopperStorageMixin", "MinecartStorageMixin"}
            enabled = set(mixin["server"])
            require(mixin["required"] and required <= enabled, "missing required mixins")
            require((enabled & release) == (set() if game.startswith("b") else release), "wrong release mixins")
            for name in mixin["server"]:
                entry = (mixin["package"] + "." + name).replace(".", "/") + ".class"
                require(entry in names, f"missing server mixin {entry}")
            target = ("Lnet/minecraft/" + MAPPINGS[platform] + ";").encode()
            require(target in archive.read(GP + "historical/mixin/MiningMixin.class"), "wrong mapping namespace")
        elif platform == "Poseidon":
            plugin = archive.read("plugin.yml").decode()
            require(f'version: "{version}"' in plugin and GP + "poseidon/PoseidonPlugin.class" in names,
                    "wrong Beta plugin")
        else:
            manifest = archive.read("META-INF/MANIFEST.MF").decode().replace("\r\n ", "")
            require("FMLCorePlugin: com.griefprevention.forge.bootstrap.ProtectionPlugin" in manifest
                    and "FMLCorePluginContainsFMLMod: true" in manifest, "missing coremod")
            runtime = GP + "forge/runtime/"
            require(all(runtime + name + ".class" in names for name in ("BlockGuards", "MachineHooks")),
                    "missing Forge event or tick protection")
            require((runtime + "ForgeProtection.class" in names) != bridge
                    and (runtime + "CrucibleBridge.class" in names) == bridge, "wrong Forge entrypoint")
            require(version.encode() in archive.read(runtime + "Version.class"), "wrong Forge version")


def report(version):
    artifacts = []
    for platform, game, tag, label in TARGETS:
        if platform in MAPPINGS:
            module = "historical-fabric"
        elif platform in ("Thermos", "Poseidon"):
            module = platform.lower()
        else:
            module = "forge-1.7.10"
        suffix = "-" + version if module in ("forge-1.7.10", "thermos") else ""
        path = ROOT / "platforms" / module / "build/libs" / f"GriefPrevention3D-{platform}-{game}{suffix}.jar"
        verify(path, platform, game, version)
        games = [game]
        if platform == "LegacyFabric":
            with ZipFile(path) as jar:
                games = json.loads(jar.read("fabric.mod.json"))["depends"]["minecraft"]
        artifacts.append({
            "path": str(path.relative_to(ROOT)), "bytes": path.stat().st_size,
            "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
            "github": {"name": path.name, "label": f"Experimental Minecraft {game} • {label}"},
            "modrinth": {"game_versions": games, "loaders": [tag], "version_type": "alpha"} if tag else None,
        })
        print(f"Checked {path.name} ({path.stat().st_size} bytes)")
    return {"version": version, "publish": False, "artifacts": artifacts}


if __name__ == "__main__":
    output = ROOT / "build/reports/legacy/artifacts.json"
    output.parent.mkdir(parents=True, exist_ok=True)
    output.unlink(missing_ok=True)
    output.write_text(json.dumps(report(sys.argv[1]), indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
