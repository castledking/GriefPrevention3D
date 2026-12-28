# Endstone dedicated server test

This optional test uses three Gophertunnel clients and a disposable Endstone 0.11.18 server. The installed Bedrock Dedicated Server must be 1.26.71.1 (protocol 2259). Gophertunnel 1.64.1 speaks that protocol. No client mod or Microsoft account is involved.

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

The staff client has no Xbox ID in this isolated world. Bedrock logs `Missing id, won't persist permissions on disk.` when the console grants and removes operator status. The runner allows that exact diagnostic once during each change. It verifies the live permission changes and rejects other server errors.

## What it checks

- All eight joins across three server starts check the native Bedrock command list for the tested aliases. The owner claims 100 blocks with `/claim`. Denied chest use and block placement return the owner's name in red.
- The guest receives container trust and takes three diamonds. Revoking access with the chest open disconnects that viewer. On reconnect the guest retains three diamonds and the chest retains five. Closing the menu before revocation leaves the guest connected.
- The guest cannot break a torch or place stone without trust. The owner can break the torch. Granting build trust permits placement and consumes one block.
- A melee attack with PvP disabled leaves the guest unharmed. After the owner enables PvP the same attack causes a hurt event and lowers health from 20 to 19.
- A piston trying to push wool into the claim stops at the boundary. A water channel stays dry across the boundary. Summoned TNT leaves claimed wool intact. Matching wilderness controls permit each effect.
- On restart the owner sees a saved claim and trust row, a 12-point particle outline and a cooldown for the previous kit. The trusted guest can break a block until trust is revoked.
- A chest touching a matching chest across a subdivision boundary stays closed. Removing the neighbor allows the guest to open the chest within the 3D subdivision. A chest above its ceiling stays protected.
- After the owner abandons the subdivision and parent, the guest can break the torch in wilderness. The owner then uses the kit shovel for a new 10×10 claim and recovers all 100 blocks on abandonment.
- `/claim help` and `/aclaim help` show player and staff shortcuts. An operator runs `/acb TestOwner 10000` and `/scb TestOwner 700`. The guest cannot run either command. Removing operator status immediately prevents the staff client from changing the bonus again.
- The owner creates a new claim and selects opposite corners with the shovel in `/subdivideclaim` and `/3dsc` modes, returning to basic mode with `/bc`. The guest tries chests inside both subdivisions, above the 3D ceiling and just outside each footprint. The test exercises `/at`, `/ct`, `/ut` and `/tr` with chest interactions and torch breaking. It checks the grant and revocation messages for `/mt`.
- With `/3dssc` the owner closes an L-shaped outline at Y=199, then clicks a height reference in the notch at Y=201. The guest can open a chest inside the volume. Chests in the notch and above the ceiling stay protected.
- The owner faces west and uses `/sr`. A hotbar change from slot 0 to 8 previews the next column. The guest gains access only after the owner confirms with a right-click. A second preview via `/claim scrollresize` and a change from slot 0 to 1 shrinks the outline. A left-click cancels that preview and leaves the clicked torch intact. The ceiling stays at Y=201.
- After a second restart the guest still has container access at Y=200 in all three subdivisions and at Y=202 only in the full-height one. The owner's 10,700 total and 10,600 remaining blocks confirm the subdivisions cost no extra blocks.

These checks exercise server behavior and packet contents. They do not establish client rendering, Xbox identity, public connectivity, or full protection coverage.

## Hopper and piston tests

Run the [automation fixture](automation.py) with the same environment and a fresh copy of the server.

```bash
bash platforms/endstone/tests/bedrock/run.sh /absolute/path/to/stock/bedrock_server \
  platforms/endstone/build/dist/endstone_griefprevention3d-20.0.0-py3-none-any.whl --automation
```

- The guest has build trust in a 3D subdivision. On the earlier wheel the guest could not open the parent chest but could place a hopper underneath and take all three diamonds. The guest must now keep the unplaced hopper. The owner must see all three diamonds in the chest. One block lower, the same setup must deliver three diamonds to the guest.
- A new chest on the receiving end of a hopper or dropper across a boundary must be denied. The same placements must work when the outlets face away.
- Pushing or pulling a hopper beneath a protected chest must fail. Matching movements inside a room must work. A sticky piston outside the claim must leave claimed wool in place and pull the wilderness control.
- The owner and guest reconnect after restart. The fixture verifies the protected count, denied access and saved room permissions.

## Fire and liquid contact

Run the separate two-client [fire fixture](fire.py) with the same environment variables. It uses another disposable server.

```bash
bash platforms/endstone/tests/bedrock/run.sh /absolute/path/to/stock/bedrock_server \
  platforms/endstone/build/dist/endstone_griefprevention3d-20.0.0-py3-none-any.whl --fire
```

- A guest clicks netherrack with flint and steel inside the claim, one and two blocks outside and three blocks into wilderness. Only the last lights. After the owner grants build trust, the edge lights too. Following revocation, fire charges and a lava bucket work in wilderness and fail both one and two blocks outside the claim.
- The console places water beside lava and blue ice beside lava on soul soil. The protected lava must survive when the neighboring block is outside. Same-claim and wilderness pairs must produce obsidian and basalt respectively.
- The console lights fires just outside a row of ten claimed wool blocks and repeats the setup in wilderness. With stock fire ticks, **both rows must lose wool**. This reproduces Endstone's missing natural fire protection. The test enables `GriefPrevention.Endstone.DisableFireTick` only in its isolated copy, restarts, verifies the saved claim and gamerule, and checks that the owner can still light a fire. Both rows must remain intact under the same seven-second exposure. The console counts survivors using `fill ... replace` with a separate counting block.
