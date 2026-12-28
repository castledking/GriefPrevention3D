"""Pinned historical loader libraries and the dedicated Ornithe Gen2 Beta Quilt classpath."""

import argparse
import hashlib
import os
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.request import urlopen
from zipfile import ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"
QUILT_LOADERS = ("0.31.0-beta.9", "0.30.2")
ORNITHE_BETA = ("b1.7", "b1.7.2", "b1.7.3")
ORNITHE_GAMES = ORNITHE_BETA + ("1.7.6", "1.7.7", "1.7.8", "1.7.9", "1.7.10")
BETA_SERVER = BUILD / "minecraft/BetaServer.jar"
BETA_MAPPINGS = BUILD / "quilt-beta/calamus-gen2-server-b1.7.3.jar"


def ornithe_versions():
    """Fabric Loader normalizes the Beta launcher IDs to semantic versions."""
    return ["1.0.0-beta." + game[3:] if game.startswith("b1.") else game for game in ORNITHE_GAMES]


def pins(scopes):
    for line in (ROOT / "server-libraries.lock").read_text().splitlines():
        scope, digest, url = line.split()
        if scope in scopes:
            yield digest, url


def pinned(scopes, offline, *, directory=None):
    folder = BUILD / "server-libraries"
    if directory:
        # Each release server URL ends in server.jar. Keep the verified inputs distinct.
        folder /= directory
    folder.mkdir(parents=True, exist_ok=True)
    for digest, url in pins(scopes):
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


def game_server(game, offline):
    if game == "b1.7.3":
        return BETA_SERVER
    if game == "1.7.10":
        return BUILD / "minecraft/ReleaseServer.jar"
    server, = pinned({"server-" + game}, offline, directory=game)
    return server


def beta_mappings_path(game):
    return BETA_MAPPINGS.with_name(f"calamus-gen2-server-{game}.jar")


def quilt_beta_mappings(calamus, server_path=None, game="b1.7.3"):
    # Quilt's game remapper starts from "official". Project the pinned Tiny v1
    # resource to its server side, keeping every descriptor in intermediary.
    resource = "mappings/mappings.tiny"
    with ZipFile(calamus) as archive:
        manifest = archive.read("META-INF/MANIFEST.MF")
        lines = archive.read(resource).decode("utf-8").splitlines()
    if lines[0] != "v1\tintermediary\tclientOfficial\tserverOfficial":
        raise ValueError(f"Expected Gen2 Beta Calamus namespaces in {calamus}")
    rows = ["v1\tintermediary\tofficial"]
    server_classes = set()
    for line in lines[1:]:
        fields = line.split("\t")
        if not fields[-1]:  # Client only
            continue
        if fields[0] == "CLASS":
            server_classes.add(fields[-1] + ".class")
        rows.append("\t".join(fields[:-2] + fields[-1:]))
    with ZipFile(server_path or BETA_SERVER) as server:
        if server_classes != {path for path in server.namelist() if path.endswith(".class")}:
            raise ValueError("Calamus server classes do not match the Beta server")

    # Do not mutate the mapping cache shared by Fabric. Stable timestamps keep
    # this local resource reproducible. It contains no game or mod classes.
    output = beta_mappings_path(game)
    output.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=output.parent) as staging:
        staged = Path(staging) / output.name
        with ZipFile(staged, "w") as jar:
            jar.writestr(ZipInfo("META-INF/MANIFEST.MF"), manifest)
            jar.writestr(ZipInfo(resource), ("\n".join(rows) + "\n").encode())
        if not output.exists() or staged.read_bytes() != output.read_bytes():
            staged.replace(output)
    return output


def quilt_beta_overlay(server, calamus, game="b1.7.3"):
    # Check installed files without downloading anything or requiring a Gradle cache.
    (server_digest, _), = pins({"server-" + game})
    (calamus_digest, _), = pins({"Ornithe-" + game})
    for path, digest in ((server, server_digest), (calamus, calamus_digest)):
        if path.resolve() == beta_mappings_path(game).resolve():
            raise ValueError(f"Input aliases generated mapping resource: {path}")
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise ValueError(f"Unexpected digest for {path}")
    if os.pathsep in str(BUILD):
        raise ValueError(f"JVM path separator in {BUILD}")
    # Both Quilt loaders choose the first Tiny resource containing intermediary.
    # Give the two-entry mapping JAR priority over the original Calamus library.
    return "-Xbootclasspath/a:" + str(quilt_beta_mappings(calamus, server, game))


def libraries(loader, target, offline, quilt_version=QUILT_LOADERS[0], *, keep_calamus=False):
    scopes = {"common", loader}
    if loader == "quilt":
        scopes.add(f"quilt-{quilt_version}")
    if loader == "quilt" and target.startswith("Ornithe-b1.") and not keep_calamus:
        game = target.split("-", 1)[1]
        calamus, = pinned({target}, offline)
        yield quilt_beta_mappings(calamus, game_server(game, offline), game)
    else:
        scopes.add(target)
    yield from pinned(scopes, offline)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Print the dedicated Quilt Gen2 Beta server classpath")
    parser.add_argument("--game", choices=ORNITHE_BETA, default="b1.7.3")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--quilt-beta-loader", choices=QUILT_LOADERS, default=QUILT_LOADERS[0])
    mode.add_argument("--quilt-beta-overlay", nargs=2, type=Path, metavar=("SERVER", "CALAMUS"),
                      help="Print one Java 8 JVM argument for an installed Gen2 Quilt Beta profile (offline)")
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    if args.quilt_beta_overlay:
        try:
            print(quilt_beta_overlay(*args.quilt_beta_overlay, args.game))
        except (OSError, ValueError) as error:
            parser.error(str(error))
        parser.exit()
    paths = libraries("quilt", "Ornithe-" + args.game, args.offline, args.quilt_beta_loader)
    print(os.pathsep.join(str(path) for path in [*paths, game_server(args.game, args.offline)]))
