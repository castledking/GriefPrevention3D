"""Check dedicated historical servers with real vanilla clients. No client-side mods or APIs."""

import argparse
import contextlib
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import time
from urllib.request import urlopen
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"
sys.path.insert(0, str(ROOT.parent / "legacy-tests"))
from protocol5 import Client
from artifacts import verify

MATRIX = [
    ("fabric", "Ornithe", "b1.7.3"),
    ("fabric", "OrnitheGen1", "b1.7.3"),
    ("quilt", "OrnitheGen1", "b1.7.3"),
    ("fabric", "Babric", "b1.7.3"),
    ("fabric", "Ornithe", "1.7.10"),
    ("quilt", "Ornithe", "1.7.10"),
    ("fabric", "OrnitheGen1", "1.7.10"),
    ("quilt", "OrnitheGen1", "1.7.10"),
    ("fabric", "LegacyFabric", "1.7.10"),
]


def check_mod_list(contents, requested, log):
    # Fabric prints a dependency tree. Quilt prints an indexed table. A path
    # or a warning mentioning an ID is insufficient evidence of a loaded mod.
    loaded = set(re.findall(
        r"(?m)^[ \t]*(?:[|\\]?-+\s+|\|\s*\d+\s*\|[^|\n]+\|\s*)([\w.-]+)\s+(?:\|\s*)?([^\s|]+)", contents))
    required = set(requested)
    if "osl" in required:
        # On Beta the wrong Gen1 distribution still loads the parent and Core.
        required.update(("osl-core", "osl-entrypoints", "osl-lifecycle-events", "osl-networking"))
    missing = required - {name for name, _ in loaded}
    if missing:
        raise AssertionError(f"Missing optional modules {sorted(missing)}, see {log}")
    # A nested module with the same ID may have been selected over a supplied update.
    for name, version in requested.items():
        if (name, version) not in loaded:
            raise AssertionError(f"Expected {name} {version} in the loaded mod list, see {log}")


def pinned(scopes, offline):
    folder = BUILD / "server-libraries"
    folder.mkdir(exist_ok=True)
    for line in (ROOT / "server-libraries.lock").read_text().splitlines():
        scope, digest, url = line.split()
        if scope not in scopes:
            continue
        path = folder / url.rsplit("/", 1)[1]
        if not path.exists() and not offline:
            with urlopen(url, timeout=45) as response:
                data = response.read()
            if hashlib.sha256(data).hexdigest() != digest:
                raise ValueError(f"Unexpected download from {url}")
            path.write_bytes(data)
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise ValueError(f"Unexpected digest for {path}")
        yield path


def libraries(loader, target, offline):
    return map(str, pinned(("common", loader, target), offline))


def release_clients(port, restart):
    with contextlib.closing(Client("ClaimOwner", port)) as owner, contextlib.closing(Client("GuestTester", port)) as guest:
        def command(player, action, expected):
            time.sleep(.4)  # Respect vanilla chat spam limits while exercising multiple edits.
            before = len(player.chats)
            player.chat("/gp3d " + action)
            player.wait_chat(expected, since=before)

        def fixture(player, action):
            time.sleep(.35)
            before = len(player.chats)
            player.chat("/fixture " + action)
            player.wait_chat("verified " + action, since=before)

        def perimeter():
            result = {}
            for x in range(5, 12):
                for z in range(105, 112):
                    if x in (5, 11) or z in (105, 111):
                        y = {(7, 105): 102, (9, 111): 104}.get((x, z), 103)
                        result[x, y, z] = {(5, 107): (9, 0), (11, 110): (35, 4)}.get((x, z), (1, 0))
            return result

        def markers(expected, stick=False):
            before, other = len(owner.blocks), len(guest.blocks)
            if stick:
                owner.click(8, 104, 109, item=280)
            else:
                command(owner, "show", "Claim #")
            command(owner, "blocks", "Remaining claim blocks")
            fixture(owner, "endUpdates")
            fixture(guest, "endUpdates")
            if any(data[0] == 41 for _, data in guest.blocks[other:]):
                raise AssertionError("Private markers reached the guest")
            shown = [pos for pos, data in owner.blocks[before:] if data[0] == 41]
            if len(shown) != len(expected) or set(shown) != set(expected):
                raise AssertionError(f"Expected {len(expected)} boundary markers, got {shown}")
            if isinstance(expected, dict):
                restored = dict(owner.blocks[before:])
                for pos, state in expected.items():
                    if restored.get(pos) != bytes(state):
                        raise AssertionError(f"Marker restoration at {pos}, got {restored.get(pos)}")

        def chest(allowed, hold=False):
            before = len(guest.opened)
            guest.click(8, 104, 109)
            # The reply establishes that the server finished processing the click.
            command(guest, "blocks", "Remaining claim blocks")
            if len(guest.opened) != before + int(allowed):
                raise AssertionError(f"Unexpected chest access, expected {allowed}")
            if allowed and not hold:
                guest.send(0x0D, guest.opened[-1][:1])

        fixture(owner, "prepare")
        fixture(guest, "prepare")
        if not restart:
            command(owner, "claim 4", "Created claim #")
            command(owner, "resize 3", "Updated claim #")
            fixture(owner, "stick")
            markers(perimeter(), stick=True)
            fixture(guest, "environment")
            fixture(guest, "machine")
            fixture(guest, "denied")
            chest(False)
            command(owner, "trust GuestTester container", "Updated claim #")
            chest(True)
            fixture(guest, "denied")
            command(owner, "trust GuestTester build", "Updated claim #")
            fixture(guest, "allowed")
            command(owner, "pvp", "Updated claim #")
            fixture(guest, "safe")
            command(owner, "pvp", "Updated claim #")
            fixture(guest, "pvp")
        else:
            markers(perimeter())
            fixture(guest, "deferred")
            chest(True)
            fixture(guest, "allowed")
            fixture(guest, "stock")
            chest(True, hold=True)
            window = guest.opened[-1][:1]
            # Left-click the first stack onto the cursor. Reuse the original
            # window ID after revocation and verify both inventories directly.
            guest.send(0x0E, window + struct.pack(">hbhbhbhh", 0, 0, 1, 0, 57, 3, 0, -1))
            fixture(guest, "carried")
            command(owner, "untrust GuestTester", "Updated claim #")
            guest.send(0x0E, window + struct.pack(">hbhbhbhh", 1, 0, 2, 0, 57, 5, 0, -1))
            fixture(guest, "retained")
            fixture(guest, "cart")
            window = guest.opened[-1][:1]
            guest.send(0x0E, window + struct.pack(">hbhbhbhh", 0, 0, 1, 0, 57, 3, 0, -1))
            fixture(guest, "moveCart")
            guest.send(0x0E, window + struct.pack(">hbhbhbhh", 1, 0, 2, 0, 57, 5, 0, -1))
            fixture(guest, "movedCart")
            fixture(guest, "denied")
            chest(False)
            command(owner, "delete", "Updated claim #")
            chest(True)
            command(owner, "3d 2 4", "Created claim #")
            markers({(x, y, z) for x in range(6, 11) for y in range(104, 108) for z in range(106, 111)
                     if sum((x in (6, 10), y in (104, 107), z in (106, 110))) >= 2})
            fixture(guest, "volume")
            chest(False)
            command(owner, "sub 1 2", "Created claim #")
            command(owner, "delete", "Updated claim #")
            command(owner, "delete", "Updated claim #")
            fixture(owner, "prepare")
            command(owner, "shape 6,106 11,106 11,109 9,109 9,111 6,111", "Created claim #")
            outline = {(x, 106) for x in range(6, 12)} | {(6, z) for z in range(106, 112)}
            outline |= {(11, z) for z in range(106, 110)} | {(x, 109) for x in range(9, 12)}
            outline |= {(9, z) for z in range(109, 112)} | {(x, 111) for x in range(6, 10)}
            markers({(x, 104 if (x, z) == (9, 111) else 103, z) for x, z in outline})
            fixture(guest, "shape")
            chest(False)
            command(owner, "delete", "Updated claim #")
            command(owner, "show", "No claim here.")


def check(args, loader, platform, game):
    target = f"{platform}-{game}"
    beta = game == "b1.7.3"
    folder = Path(tempfile.mkdtemp(dir=BUILD, prefix=f"{loader}-{target}-"))
    print(f"Testing {loader} {target} in {folder}", flush=True)
    (folder / "mods").mkdir()
    artifact = BUILD / "libs" / f"GriefPrevention3D-{target}.jar"
    verify(artifact, platform, game)
    shutil.copy(artifact, folder / "mods")
    shutil.copy(BUILD / "fixtures" / f"fixture-{target}.jar", folder / "mods")
    mod_ids = {}
    for mod in args.mod:
        with ZipFile(mod) as archive:
            metadata = json.loads(archive.read("fabric.mod.json"))
            if metadata["id"] in mod_ids:
                raise ValueError(f"Duplicate mod ID in {mod}")
            mod_ids[metadata["id"]] = metadata["version"]
        if (folder / "mods" / mod.name).exists():
            raise ValueError(f"Duplicate mod filename {mod.name}")
        shutil.copy(mod, folder / "mods")
    paths = [str(path.resolve(strict=True)) for path in args.library]
    server = BUILD / "minecraft" / ("BetaServer.jar" if beta else "ReleaseServer.jar")
    quilt = loader == "quilt"
    if args.profile and not quilt:
        # Fabric discovers logging libraries in an unordered set. Give it the
        # original logging resources separately, or it can pick up Minecraft's
        # embedded Log4j API alongside the profile's newer Log4j Core.
        resources = folder / "logging"
        resources.mkdir()
        with ZipFile(server) as archive:
            (resources / "log4j2.xml").write_bytes(archive.read("log4j2.xml"))
        paths.append(str(resources))
        paths.extend(map(str, pinned({"fabric-logging"}, args.offline)))
    paths.extend(libraries(loader, target, args.offline))
    paths.append(str(server))
    main = ("org.quiltmc" if quilt else "net.fabricmc") + ".loader.impl.launch.knot.KnotServer"
    flags = ["-Dgp3d.integrationTest=true"]
    if beta and mod_ids:
        # Beta lacks the default logging configuration shipped with later servers.
        # Capture the loader's mod list when a library adds Log4j to the classpath.
        config = folder / "log4j2-test.xml"
        config.write_text('<Configuration><Appenders><Console name="stdout"><PatternLayout/></Console>'
                          '</Appenders><Loggers><Root level="info"><AppenderRef ref="stdout"/></Root>'
                          '</Loggers></Configuration>')
        flags.append(f"-Dlog4j.configurationFile={config}")
    if platform.startswith("Ornithe"):
        prefix = "loader" if quilt else "fabric"
        flags.append(f"-D{prefix}.gameVersion={game}")
        if platform == "Ornithe":
            flags.append(f"-D{prefix}.fixPackageAccess=true")
    if not beta:
        shutil.copyfile(args.eula, folder / "eula.txt")
    for attempt in (0, 1):
        with socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            port = listener.getsockname()[1]
        (folder / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nallow-nether=false\n"
            "level-type=flat\nlevel-seed=12345\nspawn-animals=false\nspawn-monsters=false\n"
            "generate-structures=false\nspawn-protection=0\nview-distance=3\n")
        station = beta and "stationapi" in mod_ids
        probe = [f"-Dgp3d.stationPort={port}", f"-Dgp3d.stationAttempt={attempt}"] if station else []
        log = folder / f"server-{attempt}.log"
        with log.open("w") as output:
            process = subprocess.Popen([args.java, "-Xmx640m", "-XX:ActiveProcessorCount=2", "-Djava.awt.headless=true",
                                        *flags, *probe, "-cp", os.pathsep.join(paths), main, "nogui"],
                                       cwd=folder, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT, text=True)

        def console(line):
            process.stdin.write(line + "\n")
            process.stdin.flush()

        try:
            deadline = time.monotonic() + 100
            while "Done (" not in log.read_text(errors="replace"):
                if process.poll() is not None or time.monotonic() > deadline:
                    raise AssertionError(f"Server failed to start, see {log}")
                time.sleep(.15)
            contents = log.read_text(errors="replace")
            if "[GP3D] Historical server ready" not in contents:
                raise AssertionError(f"GP3D did not initialize, see {log}")
            if mod_ids:
                check_mod_list(contents, mod_ids, log)
            if station:
                deadline = time.monotonic() + 40
                while True:
                    contents = log.read_text(errors="replace")
                    if "[GP3D test] Station clients passed" in contents:
                        break
                    if (process.poll() is not None or time.monotonic() > deadline
                            or "[GP3D test] Station clients failed" in contents):
                        raise AssertionError(f"StationAPI clients failed, see {log}")
                    time.sleep(.15)
            elif beta:
                client = os.pathsep.join(map(str, (BUILD / "classes/java/betaClient", BUILD / "minecraft/BetaNamed.jar")))
                # OSL 0.16.3-server on Gen1 uses the normal protocol 14 client.
                extended = platform == "Ornithe" and "osl" in mod_ids
                client_flags = ["-Dgp3d.oslClient=true"] if extended else []
                subprocess.run([args.java, *client_flags, "-cp", client, "com.griefprevention.fixture.BetaClient", str(port), str(attempt)],
                               cwd=folder, check=True, timeout=40)
            else:
                release_clients(port, attempt)
        finally:
            if process.poll() is None:
                try:
                    console("stop")
                    process.wait(timeout=30)
                finally:
                    if process.poll() is None:
                        process.kill()
                        process.wait()
            process.stdin.close()
        contents = log.read_text(errors="replace")
        # Log4j prefixes uncaught exceptions with "Uncaught exception in thread".
        # A throwing shutdown hook can leave the process exit code at zero.
        for line in contents.splitlines():
            if ("exception in thread" in line.lower() or "Exception stopping the server" in line
                    or any(s in line for s in ("NoClassDefFoundError", "NoSuchFieldError",
                                               "NoSuchMethodError", "MixinApplyError"))):
                raise AssertionError(f"Server error: {line.strip()}, see {log}")
        if process.returncode:
            raise AssertionError(f"Server exited with {process.returncode}, see {log}")
    print(f"PASS {loader} {target} including restart", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("java")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--target", help="Only run platforms whose name or Minecraft version contains this string")
    parser.add_argument("--eula", type=Path, help="Path to an existing accepted eula.txt for 1.7.10")
    parser.add_argument("--mod", type=Path, action="append", default=[], help="Extra local mod JAR for a single target")
    parser.add_argument("--library", type=Path, action="append", default=[], help="Extra server classpath JAR for a single target")
    parser.add_argument("--profile", choices=("osl-0.18.0", "osl-0.18.0-legacy-api"),
                        help="Ornithe Gen2 1.7.10 with OSL Lifecycle Events 0.6.1 and optionally Legacy Fabric API 1.17.1")
    options = parser.parse_args()
    selected = [row for row in MATRIX if not options.target or options.target in "-".join(row)]
    if not selected:
        parser.error("No matching server")
    if (options.mod or options.library) and len(selected) != 1:
        parser.error("Choose a single --target for optional mods")
    if any(game == "1.7.10" for _, _, game in selected):
        if not options.eula or not options.eula.is_file() or "eula=true" not in options.eula.read_text().splitlines():
            parser.error("1.7.10 requires --eula /path/to/accepted/eula.txt")
    if options.profile:
        if len(selected) != 1 or selected[0][1:] != ("Ornithe", "1.7.10"):
            parser.error("Select --target fabric-Ornithe-1.7.10 or quilt-Ornithe-1.7.10 for an OSL profile")
        mods = {"osl018-mod"}
        if options.profile == "osl-0.18.0-legacy-api":
            mods.add("legacy117-mod")
        options.mod.extend(pinned(mods, options.offline))
        options.library.extend(pinned({"osl018-lib"}, options.offline))
    for case in selected:
        check(options, *case)
