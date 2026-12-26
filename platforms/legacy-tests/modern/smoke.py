"""Exercise real claims on the installed Fabric, Quilt or NeoForge dedicated server."""
import argparse
import hashlib
import os
from pathlib import Path
import queue
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import urllib.request

from client26 import VERSIONS, protection

INSTALLER = "https://maven.quiltmc.org/repository/release/org/quiltmc/quilt-installer/0.15.1/quilt-installer-0.15.1.jar"
SHA256 = "0a229138caa1b87fd8f5622038410696f98bb85871a279640e7002404c4d0dc2"
CLIENT = Path(__file__).resolve().with_name("client.cjs")


def run(args, directory, port, phase, launch):
    process = subprocess.Popen([args.java, "-XX:ActiveProcessorCount=3", "-Xmx1536m",
                                "-Dgriefprevention3d.verifyMixins=true", *launch, "nogui"],
                               cwd=directory, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True)
    output = queue.Queue()
    errors = []

    def read():
        for line in process.stdout:
            print(line.rstrip(), flush=True)
            # Netty's optional BSD native transport is probed by the NeoForge log appender on Linux.
            if "io.netty.channel.kqueue" not in line and any(word in line for word in ("Mixin apply failed", "VerifyError", "NoSuchMethodError",
                                             "NoClassDefFoundError", "NoSuchFieldError", "InvalidInjectionException")):
                errors.append(line)
            output.put(line)
        output.put(None)

    thread = threading.Thread(target=read, daemon=True)
    thread.start()

    def console(command, expected=None):
        process.stdin.write(command + "\n")
        process.stdin.flush()
        if expected:
            deadline = time.monotonic() + 15
            while True:
                try:
                    line = output.get(timeout=max(0, deadline - time.monotonic()))
                except queue.Empty as timeout:
                    raise TimeoutError(f"No {expected!r} after {command}") from timeout
                if line is None or errors:
                    raise RuntimeError(f"Server failed during {command}")
                if "Test failed" in line:
                    raise RuntimeError(f"World state mismatch for {command}")
                if expected in line:
                    return

    try:
        deadline = time.monotonic() + 180
        while True:
            line = output.get(timeout=max(0, deadline - time.monotonic()))
            if line is None or errors:
                raise RuntimeError(f"Server startup failed: {errors}")
            if "Done (" in line:
                break
        console("gpstatus")
        # Newer servers can still be preparing the first tick when they print "Done".
        if args.boot_only or args.minecraft in VERSIONS:
            count = 0 if phase == "create" else 1
            while True:
                line = output.get(timeout=max(0, deadline - time.monotonic()))
                if line is None or errors:
                    raise RuntimeError("Missing GP3D status")
                if "GriefPrevention3D" in line and "claims:" in line and "loaded from" in line:
                    if f"claims: {count} loaded from" not in line:
                        raise RuntimeError(f"Unexpected GP3D status: {line.rstrip()}")
                    break
        if args.protection:
            protection(VERSIONS[args.minecraft], port, phase, console)
        elif not args.boot_only:
            player_session(args, port, phase)
    finally:
        if process.poll() is None:
            try:
                process.stdin.write("stop\n")
                process.stdin.flush()
                process.wait(timeout=60)
            finally:
                if process.poll() is None:
                    process.kill()
                    process.wait()
        thread.join(5)
    if process.returncode or errors:
        raise RuntimeError(f"Server failed ({process.returncode}): {errors}")


def player_session(args, port, phase):
    client = [sys.executable, CLIENT.with_name("client26.py")] if args.minecraft in VERSIONS else ["node", CLIENT]
    session = subprocess.run([*client, args.minecraft, str(port), phase], text=True,
                             stdout=subprocess.PIPE, timeout=45)
    print(session.stdout)
    if session.returncode or "Verified " + phase not in session.stdout:
        raise RuntimeError("Unverified client session")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("minecraft")
    parser.add_argument("jar", type=Path)
    parser.add_argument("--java", default="java")
    parser.add_argument("--installer-java", help="Java 17+ for the Quilt installer when the server needs an older JVM")
    parser.add_argument("--loader", default="0.30.2")
    parser.add_argument("--gradle-home", type=Path, default=Path(os.getenv("GRADLE_USER_HOME", Path.home() / ".gradle")))
    parser.add_argument("--platform", choices=("fabric", "quilt", "neoforge"), default="quilt")
    parser.add_argument("--server-dir", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--boot-only", action="store_true")
    mode.add_argument("--protection", action="store_true", help="Check two players, chest access and block breaking on 26.2–26.4.1")
    args = parser.parse_args()
    if args.protection and args.minecraft not in VERSIONS:
        parser.error("--protection requires a supported client26.py version")
    cache = args.gradle_home / "caches/griefprevention3d"
    family = "neoforge" if args.platform == "neoforge" else "fabric"
    base = cache / (family + "-servers")
    if args.server_dir:
        base = args.server_dir.resolve()
    else:
        matches = sorted(base.glob(f"{args.minecraft}-*"))
        if len(matches) != 1:
            parser.error(f"Specify --server-dir for {args.minecraft}. Found {matches}")
        base = matches[0]
    if "eula=true" not in (base / "eula.txt").read_text().splitlines():
        raise RuntimeError("Requires the corresponding test server's eula.txt")
    build = Path("build/modern-client-test").resolve()
    build.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=build) as temp:
        server = Path(temp) / "server"
        if args.platform == "quilt":
            installer = build / "installer.jar"
            if not installer.exists():
                with urllib.request.urlopen(INSTALLER, timeout=30) as response:
                    installer.write_bytes(response.read())
            if hashlib.sha256(installer.read_bytes()).hexdigest() != SHA256:
                raise RuntimeError("Unexpected Quilt installer")
            subprocess.run([args.installer_java or args.java, "-jar", installer, "install", "server", args.minecraft, args.loader],
                           cwd=temp, check=True, timeout=180)
            if not (server / "quilt-server-launch.jar").is_file():
                raise RuntimeError(f"Quilt installer did not create a server for {args.minecraft} and {args.loader}")
            shutil.copyfile(base / f".fabric/server/{args.minecraft}-server.jar", server / "server.jar")
            launch = ["-jar", "quilt-server-launch.jar"]
        else:
            server.mkdir()
            shutil.copytree(base / "libraries", server / "libraries")
            if args.platform == "fabric":
                shutil.copytree(base / ".fabric/server", server / ".fabric/server")
                shutil.copyfile(base / "fabric-server-launch.jar", server / "fabric-server-launch.jar")
                launch = ["-jar", "fabric-server-launch.jar"]
            else:
                argfile, = server.glob("libraries/net/neoforged/neoforge/*/unix_args.txt")
                launch = ["@" + str(argfile.relative_to(server))]
        shutil.copyfile(base / "eula.txt", server / "eula.txt")
        (server / "mods").mkdir(exist_ok=True)
        for jar in (base / "mods").glob("fabric*.jar"):
            shutil.copy(jar, server / "mods")
        shutil.copy(args.jar, server / "mods")
        config = server / "plugins/GriefPreventionData/config.yml"
        config.parent.mkdir(parents=True)
        config.write_text("GriefPrevention:\n  Claims:\n    InitialBlocks: 1000\n")
        metrics = server / "config/faststats/config.properties"
        metrics.parent.mkdir(parents=True)
        metrics.write_text("enabled=false\n")
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        (server / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nlevel-type=flat\nview-distance=3\n"
            "generate-structures=false\nspawn-protection=0\nonline-mode=false\nallow-flight=true\n"
            + ('network-compression-threshold=-1\nwhite-list=false\n'
               'generator-settings={"layers":[{"block":"minecraft:stone","height":4}],"biome":"minecraft:plains"}\n'
               if args.minecraft in VERSIONS and not args.boot_only else ""))
        run(args, server, port, "create", launch)
        if not args.boot_only:
            run(args, server, port, "restart", launch)
        check = "boot" if args.boot_only else "protection and restart" if args.protection else "client and restart"
        print(f"PASS {check} {args.platform}, Minecraft {args.minecraft}, cache {base.name}")


if __name__ == "__main__":
    main()
