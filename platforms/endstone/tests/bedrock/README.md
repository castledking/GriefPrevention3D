# Endstone dedicated server test

This optional test uses two Gophertunnel clients and a disposable Endstone 0.11.18 server. The installed Bedrock Dedicated Server must be 1.26.71.1 (protocol 2259). Gophertunnel 1.64.1 speaks that protocol. No client mod or Microsoft account is involved.

Use Linux with user and network namespaces, `unshare`, `ip`, dummy network interface support, Go 1.25 or later, a Java 17+ runtime and a Python environment with Endstone and pip installed. Start with a clean, already installed server distribution. The directory must contain `version.txt`, `bedrock_server` and the stock game resources. The script copies those resources, creates new settings, and leaves the original server, plugins and worlds alone.

Build the wheel as described in the [Endstone guide](../../README.md). Run from the repository root, replacing the three absolute paths with local installations.

```bash
export PYTHON=/absolute/path/to/venv/bin/python
export GP3D_JAVA=/absolute/path/to/java
bash platforms/endstone/tests/bedrock/run.sh /absolute/path/to/stock/bedrock_server \
  platforms/endstone/build/dist/endstone_griefprevention3d-20.0.0-py3-none-any.whl
```

The Go build can fetch pinned dependencies. The server and clients then run in a fresh network namespace with only loopback and a dummy interface. Bedrock's NetherNet transport needs a local ICE candidate on that interface. The script disables online authentication only for the disposable world and sets `GP3D_ENDSTONE_OFFLINE_TEST` inside the namespace. Keep these test settings and name-based player data isolated from authenticated servers.

The command prints a temporary evidence directory containing `test.log`, `checksums.txt` and the server copy. Never start that copy outside the isolated network. Remove the temporary directory when finished.

## What it checks

- Both survival clients connect. The owner claims 100 blocks with `/claim`. Denied chest use and block placement return the owner's name in red.
- The guest receives container trust and takes three diamonds. Revoking access with the chest open disconnects that viewer. On reconnect the guest retains three diamonds and the chest retains five. Closing the menu before revocation leaves the guest connected.
- The guest cannot break a torch or place stone without trust. The owner can break the torch. Granting build trust permits placement and consumes one block.
- A melee attack with PvP disabled leaves the guest unharmed. After the owner enables PvP the same attack causes a hurt event and lowers health from 20 to 19.
- A piston trying to push wool into the claim stops at the boundary. A water channel stays dry across the boundary. Summoned TNT leaves claimed wool intact. Matching wilderness controls permit each effect.
- On restart the owner sees a saved claim and trust row, a 12-point particle outline and a cooldown for the previous kit. The trusted guest can break a block until trust is revoked.
- A chest touching a matching chest across a subdivision boundary stays closed. Removing the neighbor allows the guest to open the chest within the 3D subdivision. A chest above its ceiling stays protected.
- After the owner abandons the subdivision and parent, the guest can break the torch in wilderness. The owner then uses the kit shovel for a new 10×10 claim and recovers all 100 blocks on abandonment.

These checks exercise server behavior and packet contents. They do not establish client rendering, Xbox identity, public connectivity, or full protection coverage.
