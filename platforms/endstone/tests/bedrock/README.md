# Endstone dedicated server test

This optional test uses three Gophertunnel clients and a disposable Endstone 0.11.18 server. The installed Bedrock Dedicated Server must be 1.26.71.1 (protocol 2259). Gophertunnel 1.64.1 speaks that protocol. No client mod or Microsoft account is involved.

Use Linux with user and network namespaces, `unshare`, `ip`, dummy network interface support, Go 1.25 or later, a Java 17+ runtime and a Python environment with Endstone and pip installed. Start with a clean, already installed server distribution. The directory must contain `version.txt`, `bedrock_server` and the stock game resources. The script copies those resources, creates new settings, and leaves the original server, plugins and worlds alone.

Build the wheel as described in the [Endstone guide](../../README.md). Run from the repository root. This example uses the local test server and runs the minecart checks. Replace the server directory with your stock installation if it lives elsewhere. Omit `--carts` for the general gameplay checks.

```bash
bash platforms/endstone/tests/bedrock/run.sh build/legacy-lab/endstone/host \
  platforms/endstone/build/dist/endstone_griefprevention3d-20.0.0-py3-none-any.whl --carts
```

The runner prints the Python executable it selects. If `PYTHON` is set, the runner checks only that interpreter. Otherwise it tries `platforms/endstone/build/venv/bin/python`, `build/legacy-lab/endstone/venv/bin/python` and then `python3` on your PATH. The interpreter must import both Endstone and pip before the runner creates a server copy. To use a different environment, set `PYTHON` to its Python executable. Set `GP3D_JAVA` to the absolute path of a Java 17+ executable if the default `java` is unsuitable.

The Go build can fetch pinned dependencies. The server and clients then run in a fresh network namespace with only loopback and a dummy interface. Bedrock's NetherNet transport needs a local ICE candidate on that interface. The script disables online authentication only for the disposable world and sets `GP3D_ENDSTONE_OFFLINE_TEST` inside the namespace. Keep these test settings and name-based player data isolated from authenticated servers.

## Player-owned 3D claims

Pass `--player-3d` to the same runner for [the stacked claims test](volumes.py). It starts the disposable world three times with two non-operator clients. The first start checks the default-off setting and a 5×20 rectangular claim. The second enables player 3D claims and checks aliases, minimum dimensions, stacked claims made by command and shovel, chest access and footprint costs. The third disables creation again and verifies saved permissions, revocation and independent refunds.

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
- The owner faces west and uses `/sr`. A hotbar change from slot 0 to 8 previews the next column. The console installs a hopper between two parent chests along that wall. The first confirmation must fail because the top chest would be above the new ceiling. The guest must still be denied. Removing the hopper and retrying the same preview grants access to the lower chest only. A second preview via `/claim scrollresize` and a change from slot 0 to 1 shrinks the outline. A left-click cancels that preview and leaves the clicked torch intact. The ceiling stays at Y=201.
- After a second restart the guest still has container access at Y=200 in all three subdivisions and at Y=202 only in the full-height one. The owner's 10,700 total and 10,600 remaining blocks confirm the subdivisions cost no extra blocks.

These checks exercise server behavior and packet contents. They do not establish client rendering, Xbox identity, public connectivity, or full protection coverage.

## Minecart inventories

Run the separate [minecart fixture](carts.py) with the environment above.

```bash
bash platforms/endstone/tests/bedrock/run.sh /absolute/path/to/stock/bedrock_server \
  platforms/endstone/build/dist/endstone_griefprevention3d-20.0.0-py3-none-any.whl --carts
```

The fixture exercises a chest cart and a hopper cart with two server starts and eight offline client connections, including rejoins. Each open must match the unique ID and block position of the expected cart. Denials wait for the actual permission message, since a chat command can overtake a queued interaction.

- Open in wilderness. Create a claim. Require denials without trust and with access trust alone.
- With container trust, take three of eight diamonds. Revoke trust with the window open. Verify the guest reconnects with three diamonds and the owner sees five in the cart. Repeat with a closed menu and require the guest to stay online.
- After restart confirm both saved stacks and denials. Open each cart outside at X=7 and use powered rails to carry it into the claim at X=5. Confirm an untrusted guest loses access and the owner finds all five diamonds inside the claim. Return the cart to X=7, grant container trust and repeat. The guest must receive all five diamonds through the original open window.

## Hopper and piston tests

Run the [automation fixture](automation.py) with the same environment and a fresh copy of the server.

```bash
bash platforms/endstone/tests/bedrock/run.sh /absolute/path/to/stock/bedrock_server \
  platforms/endstone/build/dist/endstone_griefprevention3d-20.0.0-py3-none-any.whl --automation
```

- Staff grants 1,000 bonus blocks to the owner and loses operator status. A hopper pointing at a barrel at Y=243 must stop `/claim 6`. Reverse the hopper and put a dispenser at Y=275 just outside the proposed 13×13 plot with its outlet pointing at air inside. The claim must still fail. Reversing that outlet must allow creation and abandonment.
- Place a chest at Y=202 over a rail at Y=201. A two-block-high subdivision must fail. Remove the rail and grant the guest build trust in the new room. The denied track placement must leave both rails in the guest's inventory. After enlarging the room to include the chest, place the track and verify that shrinking the room fails. Power a hopper cart down the track and take all three diamonds from it inside the enlarged room.
- With the player at Y=200, put a hopper facing a barrel at Y=14 across the proposed wall. A full-height `/claim sub 1` must fail. Reverse the outlet and repeat. The subdivision must succeed, then allow abandonment.
- Before the 3D subdivision exists, install a hopper at Y=202 under a parent chest at Y=203. On the previous build the guest could take three diamonds through this hopper after the owner created a room ending at Y=202 and granted local build trust. The new fixture requires `/claim sub 1 3` at Y=200 to fail. Install a dropper facing a barrel through the proposed wall. Even a taller room must fail until the dropper faces away.
- Create the four-block-high room and trust the guest. Shrinking it through the hopper link must fail. Verify the guest can still open the top chest and retrieve three diamonds through the hopper. Remove the hopper and retry `/claim resize 1 3`. Afterward the guest must lose access to the chest.
- The guest has build trust in the smaller 3D subdivision. On the earlier wheel the guest could not open the parent chest but could place a hopper underneath and take all three diamonds. The guest must now keep the unplaced hopper. The owner must see all three diamonds in the chest. One block lower, the same setup must deliver three diamonds to the guest.
- A new chest on the receiving end of a hopper or dropper across a boundary must be denied. The same placements must work when the outlets face away.
- Pushing or pulling a hopper beneath a protected chest must fail. Matching movements inside a room must work. A sticky piston outside the claim must leave claimed wool in place and pull the wilderness control.
- The owner and guest reconnect after restart. The fixture verifies the protected count, denied access and saved room permissions.

## Fire and liquid contact

Run the separate two-client [fire fixture](fire.py) with the same environment variables. It uses another disposable server.

```bash
bash platforms/endstone/tests/bedrock/run.sh /absolute/path/to/stock/bedrock_server \
  platforms/endstone/build/dist/endstone_griefprevention3d-20.0.0-py3-none-any.whl --fire
```

- A dispenser facing into the proposed claim must prevent creation until turned away. A guest trying to place one facing into the saved claim must keep the item. Power a matching dispenser in wilderness with flint and steel and verify it creates fire. A piston must move a dispenser only when its outlet stays outside the claim.
- A guest clicks netherrack with flint and steel inside the claim, one and two blocks outside and three blocks into wilderness. Only the last lights. After the owner grants build trust, the edge lights too. Following revocation, fire charges and a lava bucket work in wilderness and fail both one and two blocks outside the claim.
- The console places water beside lava and blue ice beside lava on soul soil. The protected lava must survive when the neighboring block is outside. Same-claim and wilderness pairs must produce obsidian and basalt respectively.
- The console lights fires just outside a row of ten claimed wool blocks and repeats the setup in wilderness. With stock fire ticks, **both rows must lose wool**. This reproduces Endstone's missing natural fire protection. The test enables `GriefPrevention.Endstone.DisableFireTick` only in its isolated copy, restarts, verifies the saved claim and gamerule, and checks that the owner can still light a fire. Both rows must remain intact under the same seven-second exposure. The console counts survivors using `fill ... replace` with a separate counting block.
