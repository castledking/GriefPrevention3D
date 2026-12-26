"""Test vanilla Forge 1614 and hybrid FML logins on a disposable server."""

import argparse
import shutil

from smoke import HybridClient, check_status, loopback, server_process
from protocol5 import join_fml_pair


def check(java, server, libraries, eula, parallel, sync_registry, rounds, interrupt, compat, minecraft):
    with loopback(server, eula, libraries) as (root, port):
        if minecraft:
            shutil.copyfile(minecraft, root / "minecraft_server.1.7.10.jar")
        if compat:
            (root / "mods").mkdir()
            shutil.copy(compat, root / "mods")
        marker = "[GP3D] FML login compatibility active for " if compat else None
        with server_process(java, root, marker) as (console, clients):
            check_status(port)
            for number in range(rounds):
                join_fml_pair(port, clients, HybridClient, ("ClaimOwner", "GuestTester"),
                              parallel=parallel, sync_registry=sync_registry, interrupt=interrupt)
                console("list", "There are 2/", timeout=5)
                listed = console(None, "ClaimOwner", timeout=5)
                if "GuestTester" not in listed:
                    raise AssertionError(f"Missing player in server list: {listed}")
                for player in clients:
                    console(f"kick {player.name} FixtureEnd")
                    player.expect_disconnect("FixtureEnd")
                    console(None, player.name + " left the game", timeout=5)
                    player.close()
                clients.clear()
                console("list", "There are 0/", timeout=5)
                print(f"Verified two positions, player list and departure in round {number + 1}", flush=True)
    print(f"PASS {rounds} FML pair(s) including disconnects")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("java")
    parser.add_argument("server")
    parser.add_argument("libraries")
    parser.add_argument("eula")
    parser.add_argument("--parallel", action="store_true", help="Start both connections together")
    parser.add_argument("--sync-registry", action="store_true", help="Also align the registry acknowledgements")
    parser.add_argument("--interrupt", action="store_true", help="Drop one login before registry ack, then rejoin")
    parser.add_argument("--rounds", type=int, default=1)
    parser.add_argument("--compat", help="Optional experimental FML login companion")
    parser.add_argument("--minecraft", help="Vanilla 1.7.10 server JAR required by native Forge")
    args = parser.parse_args()
    if args.rounds < 1:
        parser.error("--rounds must be positive")
    if args.interrupt:
        args.sync_registry = True
    if args.sync_registry:
        args.parallel = True
    check(**vars(args))
