"""Run the early Bukkit protocol test twice on one new local server."""
from argparse import ArgumentParser
import hashlib
from pathlib import Path
from socket import socket
from subprocess import PIPE, STDOUT, Popen, TimeoutExpired, run
from tempfile import mkdtemp
import shutil
import time
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent


def check(jdk, server, plugin, protocol, output):
    output.mkdir(exist_ok=True, parents=True)
    folder = Path(mkdtemp(dir=output, prefix=f"protocol-{protocol}-"))
    print(f"Testing in {folder}", flush=True)
    (folder / "classes").mkdir()
    (folder / "plugins").mkdir()
    for source, destination in ((server, "server.jar"), (plugin, "plugins/GriefPrevention3D.jar")):
        print(f"{source.name} SHA-256 {hashlib.sha256(source.read_bytes()).hexdigest()}", flush=True)
        shutil.copyfile(source, folder / destination)
    probe = ROOT / "src/early"
    run([jdk / "bin/javac", "-J-XX:ActiveProcessorCount=2", "-encoding", "UTF-8", "-proc:none",
         "-cp", "server.jar", "-d", "classes",
         probe / "EarlyFixture.java", probe / "EarlyClient.java"], cwd=folder, check=True)
    with ZipFile(folder / "plugins/fixture.jar", "w") as fixture:
        fixture.write(folder / "classes/EarlyFixture.class", "EarlyFixture.class")
        fixture.write(probe / "plugin.yml", "plugin.yml")
    java = [jdk / "bin/java", "-XX:ActiveProcessorCount=2", "-Djava.awt.headless=true"]
    for attempt in (0, 1):
        with socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        (folder / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nlevel-type=FLAT\nlevel-seed=12345\n"
            "spawn-animals=false\nspawn-monsters=false\nallow-nether=false\nview-distance=3\nspawn-protection=0\n"
            "allow-flight=true\nmax-players=4\ngenerate-structures=false\nsnooper-enabled=false\n")
        log = folder / f"server-{attempt}.log"
        with log.open("w") as stream:
            server_process = Popen([*java, "-Xmx724m", "-jar", "server.jar", "--nojline", "nogui"], cwd=folder,
                                   stdin=PIPE, stdout=stream, stderr=STDOUT, text=True)
        try:
            deadline = time.monotonic() + 70
            while "Done (" not in log.read_text(errors="replace"):
                if server_process.poll() is not None or time.monotonic() > deadline:
                    raise AssertionError(f"Server did not finish startup, see {log}")
                time.sleep(.1)
            started = log.read_text(errors="replace")
            if not any(marker in started for marker in (
                    "[GP3D] Beta protection active", "[GP3D] Classic Bukkit protection active")):
                raise AssertionError(f"Missing activation, see {log}")
            run([*java, "-Xmx280m", "-cp", "classes:server.jar", "EarlyClient", str(port), str(protocol), str(attempt)],
                cwd=folder, check=True, timeout=50)
        finally:
            if server_process.poll() is None:
                server_process.stdin.write("stop\n")
                server_process.stdin.flush()
                try:
                    server_process.wait(timeout=18)
                except TimeoutExpired:
                    server_process.kill()
                    server_process.wait()
            server_process.stdin.close()
        text = log.read_text(errors="replace")
        if (server_process.returncode or "Saving chunks" not in text or any(marker in text for marker in
                ("Could not pass event", "NoClassDefFoundError", "NoSuchMethodError", "NoSuchFieldError",
                 "AssertionError", "Error occurred while", "Exception in thread", "[SEVERE]",
                 "Could not return the cursor stack"))):
            raise AssertionError(f"Unexpected server result, see {log}")
    print(f"PASS protocol {protocol} including restart", flush=True)


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("jdk", type=Path, help="JDK 8 directory")
    parser.add_argument("server", type=Path, help="CraftBukkit JAR")
    parser.add_argument("plugin", type=Path, help="GP3D JAR")
    parser.add_argument("protocol", type=int, choices=(14, 17, 22, 23, 28, 29))
    parser.add_argument("--output", type=Path, default=ROOT / "build/early")
    args = parser.parse_args()
    check(args.jdk.resolve(), args.server, args.plugin, args.protocol, args.output)
