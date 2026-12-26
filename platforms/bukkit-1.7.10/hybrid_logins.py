"""Compare two FML logins on a clean hybrid without GP3D or a test plugin."""

import argparse
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier

from smoke import HybridClient, check_status, loopback, server_process


def check(java, server, libraries, eula, parallel):
    names = ("ClaimOwner", "GuestTester")
    gate = Barrier(len(names)) if parallel else None
    with loopback(server, eula, libraries) as (root, port):
        with server_process(java, root) as (console, clients):
            check_status(port)

            def connect(name):
                if gate:
                    gate.wait(timeout=5)
                return HybridClient(name, port, timeout=15)

            # Collect every successful connection for cleanup even if its peer failed.
            with ThreadPoolExecutor(max_workers=len(names) if parallel else 1) as pool:
                attempts = [pool.submit(connect, name) for name in names]
            clients.extend(f.result() for f in attempts if f.exception() is None)
            for attempt in attempts:
                attempt.result()
            console("list", "There are 2/")
            listed = console(None, "ClaimOwner", timeout=5)
            if not all(name in listed for name in names):
                raise AssertionError(f"Missing player in server list: {listed}")
    print("PASS both FML clients received positions and appeared together in the server list")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("java")
    parser.add_argument("server")
    parser.add_argument("libraries")
    parser.add_argument("eula")
    parser.add_argument("--parallel", action="store_true", help="Start both connections together")
    check(**vars(parser.parse_args()))
