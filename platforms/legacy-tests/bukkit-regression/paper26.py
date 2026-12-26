"""Run an opt-in, two-client Paper 26.4.1 regression in a disposable server."""
import argparse
import hashlib
from pathlib import Path
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "modern"))
from client26 import VERSIONS, connect, glow

VERSION = "26.4.1"
PLUGIN = "plugins/GriefPrevention3D.jar"
ERROR = re.compile(r"\b(?:ERROR|SEVERE|FATAL)\b|\w+Error:|Exception in thread|Could not pass event")


def kit_checks(guest, console, config):
    # Leave exactly one free slot. A partial grant would give the shovel or drop a stick.
    console("give LegacyGuest cobblestone 2240", "Gave 2240")
    guest.command("claimkit", b"make room in your inventory")
    console("execute unless entity @e[type=item]", "Test passed")
    console("clear LegacyGuest", "Removed 2240 item")

    # Only edit the generated configuration in our disposable world.
    original = config.read_text()
    pattern = r"(?m)^( +)ClaimKit:\n(?: +- .+\n)+"
    for entries, message in [("[STICK 3, INVALID_KIT_ITEM]", b"configured incorrectly"),
                             ("[]", b"claim kits are disabled"), ("[STICK 3]", b"received your claim kit")]:
        edited, count = re.subn(pattern, rf"\1ClaimKit: {entries}\n", original)
        if count != 1:
            raise RuntimeError("Expected one default ClaimKit list in config.yml")
        config.write_text(edited)
        console("gpreload", "Configuration updated")
        guest.command("claim kit", message)
    console("clear LegacyGuest stick", "Removed 3 item")
    guest.command("claimkit", b"you can claim another kit in")
    if edited.count("ClaimKitDelay: 86400") != 1:
        raise RuntimeError("Expected the default one-day kit delay")
    config.write_text(edited.replace("ClaimKitDelay: 86400", "ClaimKitDelay: 0"))
    console("gpreload", "Configuration updated")
    for command in ("claimkit", "claim kit"):
        guest.command(command, b"received your claim kit")
    console("clear LegacyGuest stick", "Removed 6 item")


def exercise(port, console, restart, root):
    wire = VERSIONS[VERSION]
    with connect(wire, port) as owner, connect(wire, port, "LegacyGuest") as guest:
        for player, z in ((owner, 100.5), (guest, 101.5)):
            console(f"tp {player.name} 100.5 -60 {z}")
            player.wait("position", (100.5, -60, z))
        if not restart:
            owner.command("claimkit", b"received your claim kit")
            owner.command("claim kit", b"you can claim another kit in")
            console("clear LegacyQA stick", "Removed 1 item")
            console("execute if items entity LegacyQA weapon.mainhand minecraft:golden_shovel", "Test passed")
            guest.command("claim kit LegacyQA", b"don't have permission")
            console("claimkit LegacyQA", "Gave a claim kit to LegacyQA.")
            owner.command("claimkit", b"you can claim another kit in")
            console("clear LegacyQA stick", "Removed 1 item")
            console("clear LegacyQA golden_shovel", "Removed 2 item")
            console("claimkit NotHere", "Could not find player NotHere.")
            console("op LegacyGuest", "Made LegacyGuest a server operator")
            guest.command("claim kit LegacyQA", b"gave a claim kit to legacyqa")
            console("deop LegacyGuest", "Made LegacyGuest no longer a server operator")
            guest.command("claimkit LegacyQA", b"don't have permission")
            console("clear LegacyQA stick", "Removed 1 item")
            console("execute if items entity LegacyQA weapon.mainhand minecraft:golden_shovel", "Test passed")
            console("setblock 102 -60 100 chest", "Changed the block at 102, -60, 100")
            guest.chest(True)
            console("adjustbonusclaimblocks LegacyQA 500", "Adjusted LegacyQA's bonus blocks by 500")
            owner.command("claim create 5", b"claim created!")
            guest.chest(False, claims_total=100)
            owner.command("containertrust LegacyGuest", b"permission to access containers")
            guest.chest(True)
        else:
            guest.chest(True)
            owner.command("untrust LegacyGuest", b"revoked")
            guest.chest(False, claims_total=100)
            owner.command("claimkit", b"you can claim another kit in")
            owner.command("extendclaim 2", b"457 available claim blocks")
            owner.command("abandonclaim", b"600 available claim blocks")
            guest.chest(True)
            kit_checks(guest, console, root / "plugins/GriefPreventionData/config.yml")


def boot(root, java, port, restart, *, test_glow=False):
    phase = "restart" if restart else "initial"
    log = root / f"{phase}.log"
    command = [java, "-Xmx1536m", "-XX:ActiveProcessorCount=3", "-Dterminal.jline=false",
               "-Dterminal.ansi=false", "-Dpaper.disableStartupVersionCheck=true", "-jar", "server.jar", "nogui"]
    with log.open("w") as output:
        server = subprocess.Popen(command, cwd=root, stdin=subprocess.PIPE, stdout=output,
                                  stderr=subprocess.STDOUT, text=True)

    def read():
        return log.read_text(errors="replace")

    def wait_for(expected, timeout=18, start=0):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            text = read()
            if server.poll() is not None or ERROR.search(text):
                raise RuntimeError(f"Server failed while waiting for {expected}")
            if expected in text[start:]:
                return text
            time.sleep(.1)
        raise TimeoutError(f"Missing server response: {expected}")

    def console(cmd, expected=None):
        start = len(read())
        server.stdin.write(cmd + "\n")
        server.stdin.flush()
        if expected:
            wait_for(expected, start=start)

    try:
        try:
            startup = wait_for("Done (", 180)
            enabled = re.search(r"\[GriefPrevention3D\] Enabling GriefPrevention3D v(\S+)", startup)
            if not enabled or f"running Paper version {VERSION}-" not in startup or "Disabling GriefPrevention3D" in startup:
                raise RuntimeError(f"Expected enabled GP3D on Paper {VERSION}")
            console("version GriefPrevention3D", f"GriefPrevention3D version {enabled[1]}")
            console("claimkit", "This command can only be used by players")
            if test_glow:
                glow(VERSIONS[VERSION], port, "restart" if restart else "create", console, paper=True)
            else:
                exercise(port, console, restart, root)
        finally:
            if server.poll() is None:
                try:
                    console("stop")
                    server.wait(timeout=45)
                finally:
                    if server.poll() is None:
                        server.kill()
                        server.wait()
            server.stdin.close()
        text = read()
        if server.returncode or ERROR.search(text) or "Disabling GriefPrevention3D" not in text:
            raise RuntimeError(f"Unclean {phase} run (exit {server.returncode})")
    finally:
        for line in read().splitlines():
            if "JAVA_TOOL_OPTIONS" not in line:
                print(line)
    print(f"PASS Paper {VERSION} GP3D {enabled[1]} {phase}", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--server-dir", type=Path, required=True, help="Trusted Paper server with accepted EULA")
    parser.add_argument("--java", type=Path, required=True, help="Path to Java 25")
    parser.add_argument("--glow", action="store_true", help="Test live boundary glow changes and restart")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="GP3D Paper ") as folder:
        root = Path(folder)
        # Never copy server settings, worlds, players, other plugins or existing GP3D data.
        for name in ("eula.txt", "server.jar", f"cache/mojang_{VERSION}.jar", PLUGIN):
            (root / name).parent.mkdir(exist_ok=True)
            shutil.copyfile(args.server_dir / name, root / name)
        lines = (root / "eula.txt").read_text().splitlines()
        if [s.strip() for s in lines if s.strip() and not s.lstrip().startswith("#")] != ["eula=true"]:
            parser.error("Supply an existing accepted eula.txt in --server-dir")
        print("GP3D SHA-256", hashlib.sha256((root / PLUGIN).read_bytes()).hexdigest(), flush=True)
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        (root / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nenforce-secure-profile=false\n"
            "level-type=flat\nview-distance=3\nsimulation-distance=3\nspawn-protection=0\n"
            "white-list=false\nallow-flight=true\ngenerate-structures=false\n"
            'generator-settings={"layers":[{"block":"minecraft:stone","height":4}],"biome":"minecraft:plains"}\n')
        if args.glow:
            config = root / "plugins/GriefPreventionData/config.yml"
            config.parent.mkdir()
            config.write_text("GriefPrevention:\n  Claims:\n    InitialBlocks: 1000\n")
        for restart in (False, True):
            boot(root, args.java.resolve(strict=True), port, restart, test_glow=args.glow)


if __name__ == "__main__":
    main()
