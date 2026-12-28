"""Shared BuildCraft 7.1.27 assertions and a disposable Forge/Bukkit hybrid server runner."""
import argparse
import hashlib
from pathlib import Path
import shutil
import sys


def check_buildcraft(path):
    expected = "7a0b4c6b394c5caf7adf72fe93493d63e7bc6851ccc432381f8e5319034f0bd0"
    if hashlib.sha256(Path(path).read_bytes()).hexdigest() != expected:
        raise ValueError("Expected the official BuildCraft 7.1.27 combined JAR")


def check_transfers(console, restart, *, edit=False):
    if not restart:
        console("gp3dprobe buildcraft prepare", "GP3D probe passed buildcraft prepare")
        console("gp3dprobe pipes prepare", "GP3D probe passed pipes prepare")
        for _ in range(3):
            console(None, "GP3D BuildCraft settled")
        console("gp3dprobe pipes power", "GP3D probe passed pipes power")
        if edit:
            console(None, "GP3D pipes traveling")
            console("gp3dprobe pipes divide", "GP3D probe passed pipes divide")
    else:
        console("gp3dprobe pipes resume", "GP3D probe passed pipes resume")
    console(None, "GP3D pipe ticks complete")
    phase = "restart" if restart else "live"
    console("gp3dprobe buildcraft " + phase, "GP3D probe passed buildcraft " + phase)
    console("gp3dprobe pipes " + phase, "GP3D probe passed pipes " + phase)


def hybrid(args):
    sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "bukkit-1.7.10"))
    from smoke import loopback, server_process

    check_buildcraft(args.buildcraft)
    with loopback(args.server, args.eula, args.libraries) as (root, _):
        # The dedicated test has no connected players. Both hybrids otherwise skip tile ticks.
        (root / "tileentities.yml").write_text("settings:\n  skip-tileentity-ticks: false\n")
        data = root / "plugins/GriefPreventionData"
        claims = data / "ClaimData"
        claims.mkdir(parents=True)
        (data / "_schemaVersion").write_text("14\n")
        (claims / "_nextClaimID").write_text("2\n")
        (claims / "1.yml").write_text(
            "Lesser Boundary Corner: world;-2;4;-2\nGreater Boundary Corner: world;2;8;2\n"
            "Owner: 2046e8f1-4af6-4117-bc88-d278dbde241d\nBuilders: []\nContainers: []\n"
            "Accessors: []\nManagers: []\nIs3D: true\n")
        (root / "plugins/bStats").mkdir()
        (root / "plugins/bStats/config.yml").write_text("enabled: false\n")
        (root / "mods").mkdir()
        for jar in (args.fixture, args.bridge, args.buildcraft):
            shutil.copy(jar, root / "mods")
        shutil.copyfile(args.plugin, root / "plugins/GriefPrevention3D.jar")
        for restart in (False, True):
            with server_process(args.java, root) as (console, _):
                check_transfers(console, restart)
    print("PASS hybrid BuildCraft 7.1.27 tanks, pipe transfers and restart")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("java", "server", "libraries", "plugin", "bridge", "fixture", "buildcraft", "eula"):
        parser.add_argument(arg)
    hybrid(parser.parse_args())
