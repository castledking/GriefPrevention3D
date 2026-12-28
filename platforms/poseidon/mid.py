"""Run two-owner CraftBukkit physics (1.3.1–1.6.4) or entity (1.1-R6–1.6.4) checks on loopback."""
from argparse import ArgumentParser
from contextlib import ExitStack, contextmanager
from hashlib import sha256
from pathlib import Path
import re
import shutil
from socket import socket
from subprocess import PIPE, STDOUT, Popen, TimeoutExpired, run
from tempfile import mkdtemp
import time
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
ERROR = re.compile(r"Could not pass event|NoClassDefFoundError|NoSuch(Method|Field)Error|"
                   r"AssertionError|Error occurred while|Exception in thread|\[SEVERE\]|MID ENTITIES FAIL")


@contextmanager
def process(folder, java, name, args, *, expect_refusal=False):
    """Log separately so the two client views and the server can be checked independently."""
    log = folder / f"{name}-console.log"  # CraftBukkit already writes server.log.
    with log.open("w") as stream:
        proc = Popen([*java, *args], cwd=folder, stdin=PIPE, stdout=stream, stderr=STDOUT, text=True)

    def failed(text):
        if expect_refusal:
            text = text.replace("[SEVERE] [GP3D] Claim protection unavailable, refusing logins", "", 1)
        return ERROR.search(text)

    def wait(marker, timeout=30):
        until = time.monotonic() + timeout
        while True:
            text = log.read_text(errors="replace")
            if failed(text) or proc.poll() is not None or time.monotonic() >= until:
                raise AssertionError(f"Failed waiting for {marker}, see {log}")
            if marker in text:
                return text
            time.sleep(.1)

    def send(command):
        proc.stdin.write(command + "\n")
        proc.stdin.flush()

    try:
        yield send, wait
    finally:
        if proc.poll() is None:
            try:
                send("stop" if name == "server" else "STOP")
                proc.wait(timeout=25)
            except (BrokenPipeError, TimeoutExpired):
                proc.kill()
                proc.wait()
        proc.stdin.close()
    if proc.returncode or failed(log.read_text(errors="replace")):
        raise AssertionError(f"Unexpected exit, see {log}")


def check_physics(text):
    # Events prove an attempt happened. World contents prove the final effect.
    lines = {line.split(" MID ", 1)[1] for line in text.splitlines() if " MID " in line}

    def expect(event, x, protected):
        observed = {line.split()[-1] for line in lines if line.startswith(f"{event} {x} ")}
        if observed != {"blocked" if protected else "allowed"}:
            raise AssertionError(f"{event} at x={x} protected={protected}, saw {observed}")

    def require(pattern):
        if not any(re.fullmatch(pattern, line) for line in lines):
            raise AssertionError(f"Missing {pattern} in {sorted(lines)}")

    # 57 diamond block, 34 piston head, 325 empty bucket, 326 water bucket, 8/9 water, 10/11 lava.
    for x, protected in ((1019, True), (1024, False), (1029, True), (1041, False)):
        for event in ("piston", "sticky", "dispenser", "water", "lava"):
            expect(event, x, protected)
        if protected:
            require(f"lane {x} piston=57/0 bucket=326/0 water=0 lava=0 sticky=34/57")
        else:
            require(f"lane {x} piston=34/57 bucket=325/[89] water=[89] lava=1[01] sticky=57/0")
    for event in ("burn", "TNT"):
        expect(event, 1019, True)
        expect(event, 1041, False)
    require("hazard 1019 wool=10 blast=35")
    require("hazard 1041 wool=[0-9] blast=0")
    for line in sorted(lines):
        print(line)


def check(jdk, server, plugin, protocol, output, entities, refusal=False):
    early = protocol < 39
    if early and not entities:
        raise ValueError("Use --entities on 1.1–1.2 and early.py for their block physics")
    client_source = ROOT / ("src/early/EarlyClient.java" if early else "src/mid/MidClient.java")
    output.mkdir(exist_ok=True, parents=True)
    folder = Path(mkdtemp(dir=output, prefix=f"mid-{protocol}-"))
    print(f"Testing in {folder}", flush=True)
    classes = folder / "classes"
    classes.mkdir()
    (folder / "plugins").mkdir()
    for source, target in ((server, "server.jar"), (plugin, "plugins/GriefPrevention3D.jar")):
        shutil.copyfile(source, folder / target)
        print(f"{source.name} SHA-256 {sha256((folder / target).read_bytes()).hexdigest()}")
    with ZipFile(folder / "server.jar") as jar:
        handshake, = [path for path in jar.namelist() if path.endswith("/Packet2Handshake.class")]
        namespace = handshake.rsplit("/", 1)[0].replace("/", ".")

    plugins = {} if refusal else {"MidFixture": ROOT / "src/mid"}
    if entities:
        plugins["ClassicEntities"] = ROOT / "src/entity"
    sources = [directory / f"{name}.java" for name, directory in plugins.items()]
    run([jdk / "bin/javac", "-J-XX:ActiveProcessorCount=2", "-encoding", "UTF-8", "-proc:none",
         "-cp", "server.jar", "-d", classes, client_source, *sources], cwd=folder, check=True)
    for name, directory in plugins.items():
        with ZipFile(folder / "plugins" / f"{name}.jar", "w") as fixture:
            for entry in classes.glob(f"{name}*.class"):
                fixture.write(entry, entry.name)
            fixture.write(directory / "plugin.yml", "plugin.yml")

    with socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    spawn = str(entities).lower()
    (folder / "server.properties").write_text(
        f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nlevel-type=FLAT\nlevel-seed=712303\n"
        f"spawn-animals={spawn}\nspawn-monsters={spawn}\nallow-nether=false\nspawn-protection=0\n"
        "generate-structures=false\nview-distance=3\nenable-query=false\nenable-rcon=false\n")
    java = [jdk / "bin/java", "-XX:ActiveProcessorCount=2", "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8"]
    with ExitStack() as stack:
        send, wait = stack.enter_context(process(folder, java, "server",
                                                ["-Xmx624m", "-jar", "server.jar", "--nojline", "nogui"],
                                                expect_refusal=refusal))
        if refusal:
            wait("Claim protection unavailable, refusing logins", 120)
            wait("Hoppers require InventoryMoveItemEvent")
            wait("Done (")
            # Keep stdin open until the server sends the expected disconnect.
            log = folder / "DeniedGuest-console.log"
            args = [*java, "-Xmx192m", "-cp", "classes:server.jar", client_source.stem,
                    namespace, str(port), str(protocol), "DeniedGuest"]
            with log.open("w") as output_log, Popen(args, stdin=PIPE, stdout=output_log,
                                                   stderr=STDOUT, cwd=folder) as client:
                try:
                    code = client.wait(timeout=20)
                except TimeoutExpired:
                    client.kill()
                    raise
            reply = log.read_text(errors="replace")
            if code != 11 or "KICK Claim protection unavailable" not in reply or " LOGIN" in reply:
                raise AssertionError(f"Expected a protection refusal, got {reply}")
            if "logged in with entity id" in wait("Disconnecting DeniedGuest"):
                raise AssertionError("An unprotected player joined")
            print("PASS refused login without hopper transfer events", flush=True)
            return
        wait("Classic Bukkit protection active", 120)
        wait("Done (")
        clients = []
        for name, x in (("ClaimOwner", 1023), ("GuestTester", 1033)):
            if early and clients:
                time.sleep(5.2)  # CraftBukkit's per-address connection throttle.
            client, view = stack.enter_context(process(folder, java, name, [
                "-Xmx192m", "-cp", "classes:server.jar", client_source.stem, namespace, str(port), str(protocol), name]))
            view(" LOGIN")
            view(" POSITION ")
            clients.append((client, view, x))
        send("midtest")
        wait("MID READY")
        for client, view, x in clients:
            view(f"POSITION {x}.5 64.0 1024.5")
            client("/claim")
            view("Claim created!")
        if entities:
            send("midentities")
            wait("MID ENTITIES PASS", 18)
        else:
            send("midtest start")
            check_physics(wait("MID DONE", 60))
    print(f"PASS protocol {protocol} {'entities' if entities else 'physics'}", flush=True)


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("jdk", type=Path, help="JDK 8 directory")
    parser.add_argument("server", type=Path, help="CraftBukkit JAR")
    parser.add_argument("plugin", type=Path, help="GP3D JAR")
    parser.add_argument("protocol", type=int, choices=(23, 28, 29, 39, 47, 49, 51, 60, 61, 74, 78))
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--entities", action="store_true", help="Run the separate entity fixture instead of physics")
    mode.add_argument("--hopper-refusal", action="store_true", help="Check the 1.5.0 b2649 negative control")
    parser.add_argument("--output", type=Path, default=ROOT / "build/mid")
    args = parser.parse_args()
    if args.hopper_refusal and args.protocol != 60:
        parser.error("--hopper-refusal requires protocol 60")
    check(args.jdk.resolve(), args.server, args.plugin, args.protocol, args.output.resolve(),
          args.entities, args.hopper_refusal)
