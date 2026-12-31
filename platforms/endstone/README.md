# GP3D for Endstone

**Experimental server plugin for Bedrock Dedicated Server.** The tested combination is [Endstone](https://github.com/EndstoneMC/endstone) 0.11.18, BDS 1.26.71.1 (Minecraft 26.71, protocol 2259), Linux x86-64 and Python 3.11. Install one Python wheel on the server. Players need no GP3D client software. The wheel stays outside the Java Edition downloads and publication workflow.

## Build and install

Build from the repository root with JDK 21 and Python 3.11. The Python environment needs pip, the [Endstone Python API](https://endstone.dev/latest/reference/python/event/) and the wheel build tools. The Gradle task runs tests directly against the packaged files.

```bash
python3.11 -m venv platforms/endstone/build/venv
export PYTHON="$PWD/platforms/endstone/build/venv/bin/python"
"$PYTHON" -m pip install -r platforms/endstone/requirements-dev.txt
./gradlew -Pjitpack=true -Pendstone=true -PendstonePython="$PYTHON" :endstone:check
```

1. Start with a disposable copy of a matching Endstone server. Stop it before installing or upgrading. Back up the level and the complete GP3D data directory together.
2. Copy the newly built `endstone_griefprevention3d-<version>-py3-none-any.whl` from `platforms/endstone/build/dist/` into the server's `plugins/` directory. Keep only one GP3D wheel. Endstone loads the [Python plugin entry point](https://github.com/EndstoneMC/python-example-plugin) on startup.
3. Make Java 17 or newer available as `java` on the server's PATH, or set `GP3D_JAVA` to the absolute path of its executable. The service account must be able to start a child process and write under `plugins/`.
4. Keep `online-mode=true` and start the server normally. Look for `[GP3D] Experimental Bedrock protection enabled`. Verify that this appears before inviting players. A wheel installation or import error can prevent the plugin from loading at all.

## Data and identity

The wheel bundles a private Java process running [LegacyClaims](../legacy-common/src/main/java/com/griefprevention/legacy/LegacyClaims.java) and [gp3d-core](../../gp3d-core). It owns the claim index, geometry, trust, account balances, cooldowns, translations and flat-file storage. The Python adapter translates Endstone events and native commands. It exchanges ordered requests with the child over local pipes. No extra network port is opened. Decisions are synchronous, so measure tick performance on a copy of your world before evaluating larger installations.

GP3D uses `plugins/GriefPreventionData/`. Back up the whole directory including `identity.mode`, `ClaimData/`, `PlayerData/` and `ClaimKitData/`. Online ownership is derived from each player's Xbox user ID (XUID) in a Bedrock-specific namespace. An absent, invalid or duplicate XUID is rejected. A display name alone grants no ownership on an online server. The storage key includes the level name and dimension. Keep level names stable. The adapter recognizes the Overworld, Nether and End.

A new directory gets an identity marker. Existing unmarked stores, mismatched identity modes and simultaneous writers are refused. Java Edition data uses a different identity scheme. Do not point the two servers at the same store. No Java-to-Bedrock identity migration has been verified. If an enabled adapter loses the engine or a decision times out, it cancels the affected action and requests a server shutdown to avoid unprotected play.

Only the isolated [gameplay fixture](tests/bedrock/README.md) opts into offline name-based identities with `GP3D_ENDSTONE_OFFLINE_TEST=1`. Use a separate empty server directory. Never expose this fixture to other networks.

## Playing

| Action | How to do it |
| --- | --- |
| Start claiming | Use `/claimkit` or `/claim kit`. Right-click two ground corners with the golden shovel, or use `/claim` for a 10×10 plot at the default settings. |
| Resize and inspect | Click the old corner and its replacement for an ordinary rectangle. Use a stick or `/claim show` to inspect. Sneak with the stick to see nearby claims. |
| Create a rectangle | Use `/claim create 5 20` for a centered 5×20 full-height claim. The default 2D minimum is 100 blocks with at least five blocks on each side. |
| Stack claims | Once enabled, use `/claim create 5 5 5` for a 5×5 main claim reaching from your feet through four blocks above you. Use `/claim mode basic3d` or `/3dc` to mark opposite corners with a golden shovel. Both endpoints count. Click an existing corner and its replacement to resize. |
| Check the balance | Use `/claimslist` and `/claim blocks`. A 5×5×5 claim uses 25 claim blocks by default or 125 with volume pricing. |
| Subdivide | Inside your claim use `/subdivideclaim` (`/sc`) for a full-height subdivision or `/3dsc` for a height-limited one. Click two opposite corners with the golden shovel. For 3D, click the lowest and highest blocks to include, in either order. Use `/bc` to return to basic mode. |
| Draw a shape | Use `/shapedclaim` for a new claim or `/ssc` for a subdivision. Each corner must line up with the previous corner on X or Z. Click the first column again to close the outline. Changing slots cancels the unfinished outline. |
| Draw a 3D shaped subdivision | Use `/3dssc`, `/3dshapedsubdivideclaims` or `/claim mode 3dshaped`. The first corner sets Y. Close the outline by tapping the first column. Tap a block at the opposite height, above or below, anywhere in the same dimension. Both layers count. Choosing the same height gives a single layer. |
| Resize a shaped subdivision | Hold the golden shovel, stand in or aim at the subdivision and use `/sr` or `/scrollresize`. Face a side or its corner and scroll up to push it away, down to pull it closer. Look up or down through a filled column to change the ceiling or floor. Right-click a block or run `/sr apply` to save. Left-click a block, drop the shovel or run `/sr cancel` to cancel. |
| Delegate | Use `/trust` (`/tr`), `/accesstrust` (`/at`), `/containertrust` (`/ct`), `/managetrust` (`/mt`) or `/untrust` (`/ut`) with an exact online name. Quote names containing spaces. Inspect grants with `/trustlist`. |
| Edit geometry | Use `/claim sub <radius> [height]`, `/claim 3d <radius> <height>`, `/claim shape <x,z> ...`, `/claim subshape <x,z> ...`, `/claim resize`, `/extendclaim` or `/mergeclaims`. Use `/claim help` for syntax. |
| Manage the claim | Use `/restrictsubclaim` (`/rsc`), `/claimpvp` or `/abandonclaim`. |
| Adjust balances as an operator | `/acb <player> <amount>` adds a signed amount to the bonus balance. `/scb <player> <amount>` replaces the accrued balance with a nonnegative total. Use an online name, including your own. For example, `/acb "Test Owner" 10000` adds 10,000 bonus blocks. Verify with `/claimslist "Test Owner"`. |
| Administer claims as an operator | Use `/ac` or `/3dac` for administrative shovel modes. Use `/adminclaimslist`, `/makeadmin`, `/makebasic`, `/transferclaim`, `/deleteclaim` and `/ic` for listing, conversion, transfer, deletion and temporary access. See `/aclaim help`. |

On a standard rectangle the private preview uses four flame particles and eight crit particles. It never edits world blocks. The server sends particles at the inspection height or on the 3D frame. The shovel and stick use direct block interactions. Distant air clicks, persistent block previews and scroll resizing outside shaped subdivisions and bulk balance changes remain open work.

### Player-owned 3D claims

Player-owned main claims with a floor and ceiling are disabled by default. To enable them, set these keys within the existing `plugins/GriefPreventionData/config.yml` and restart Endstone.

```yaml
GriefPrevention:
  Claims:
    AllowBasicClaims: true
    Allow3DClaims: true
    Minimum3DClaimSize: 5
    Maximum3DClaimHeight: 0
    Use2DClaimBlockCostFor3DClaims: true
```

The minimum applies to each axis. A shop can sit directly above a tunnel owned by another player. Leave each owner's floors and ceilings on separate blocks. A regular 2D claim still reserves its whole column. Disabling creation also stops resizing these 3D claims and leaves their existing protections and trust in place.

Set `AllowBasicClaims: false` to require 3D player main claims even with `Allow3DClaims: false`. The shovel starts in 3D mode. `/claim`, `/claim <radius>` and `/claim create <width> <length>` use `Minimum3DClaimSize` layers from the player's feet upward, shifting down near each dimension's ceiling. Set `Maximum3DClaimHeight: 64` to cap claims at 64 layers including floor and ceiling. The default `0` is unlimited. Existing claims stay protected. Admin claims and subdivisions keep their existing rules.

By default players pay for width × length. Set `Use2DClaimBlockCostFor3DClaims` to `false` to include height for new and existing player-owned 3D main claims on restart. Subdivisions remain free.

The native Bedrock command `/basicclaims3d` also accepts `/3dc`, `/3dbasicclaims` and `/3dclaims`. The `griefprevention.3dclaims` permission defaults to true under `griefprevention.claims`. The older `/claim 3d <radius> <height>` shortcut uses the same setting, permission and size limits. Use `/bc` for normal claiming or `/claim mode 3d` for subdivisions.

Edit `config.yml` under the data directory and restart. The common settings cover `GriefPrevention.Locale`, claiming costs, accrual, subdivision and shape options, `Claims.ClaimKit` and `Claims.ClaimKitDelay` under `GriefPrevention`. The default cooldown is 86,400 seconds. Kits use available empty main inventory slots and Bedrock item names. The standard kit contains one golden shovel and one stick. `griefprevention.claimkit` defaults to everyone. The `.others` and `.bypass` permissions default to operators. Individual translations can be overridden in `messages.yml`.

## Fire and fluid protection

GP3D checks build trust where a player aims flint and steel, a fire charge or a lava bucket. From the ignition point the check extends two blocks in each horizontal direction, two down and five up, including the endpoints. It checks claim permissions without loading terrain. This conservative 5 × 5 × 8 region may reject a harmless fire near another player's claim or a restricted subdivision. A live Bedrock test burned wool across a one-block air gap and five levels above the source. The former immediate-neighbor check allowed a guest to ignite the source across that gap.

A dispenser placed outside a claim could light a fire directly inside it. GP3D now checks the outlet even when it faces air. A player placing the device must be able to build at the outlet. A piston cannot move it into a position that fires across the boundary. The geometry check also rejects a new wall, floor or ceiling across an existing outlet. Turn the dispenser away or move the boundary and retry. This guards the adjacent block only. It cannot intercept every effect triggered later by redstone.

**Fire can still spread into claims by default.** [Endstone 0.11.18 has no working block burn event](https://github.com/EndstoneMC/endstone/blob/v0.11.18/src/endstone/runtime/bedrock_hooks/fire_block.cpp). The plugin warns at startup and leaves the level's existing fire rule unchanged. A chain of burning blocks, lightning or automatic ignition can bypass the player interaction check.

To stop natural fire spread and burning **across the whole server**, including wilderness, add the following `Endstone` section under the existing `GriefPrevention` key in `plugins/GriefPreventionData/config.yml` and restart.

```yaml
GriefPrevention:
  Endstone:
    DisableFireTick: true
```

GP3D issues `gamerule dofiretick false` on each startup when enabled. If the server rejects the command, GP3D requests shutdown. The gamerule persists in the level. Removing this option or setting it to `false` leaves the current rule alone. To restore natural spread, disable the option and run `gamerule dofiretick true` in the server console. Turning fire ticks off still lets players use authorized ignition tools.

For lava contact with water or blue ice, GP3D checks the same boundaries as normal fluid flow. [Endstone's formation event](https://github.com/EndstoneMC/endstone/blob/v0.11.18/src/endstone/runtime/bedrock_hooks/liquid_block.cpp) reports where lava turns solid and omits which neighbor caused it. GP3D checks visible sources beside or above that block. If none are visible, it checks every possible side conservatively. Waterlogged sources and simultaneous changes still need dedicated gameplay tests.

## Minecart inventories

Chest and hopper minecarts use `/containertrust`. Access trust alone cannot open them. GP3D checks the cart's current position, including when a cart rolls across a claim boundary while the inventory stays open. The plugin tracks only a server-confirmed window and the cart ID. Closing the window before revocation keeps the player connected. Loss of access while viewing a cart uses the same disconnect as an open block inventory.

The [powered rail test](tests/bedrock/README.md#minecart-inventories) reproduced a guest taking three diamonds with permission and five after revocation in both cart types on the previous build. The corrected build kept the five protected diamonds through restart. A cart opened in wilderness then crossed into the claim. The untrusted guest lost access, while a guest with container trust could continue using the open cart.

A rail directly below an inventory can put a hopper cart within reach of its contents. A hopper below a rail can also drain a cart. Endstone does not expose a general item transfer event, so GP3D conservatively checks those connections during placement, piston movement and boundary changes even when the rail is empty. Keep the rail and the connected inventory in the same room. This can block track intended for passenger service. Existing uninspected tracks and automated collection from loose items still need separate checks.

## Hopper and piston protection

A player with build trust in a 3D subdivision could place a hopper below an inaccessible chest in the parent claim and take its contents. GP3D now checks hopper intake and directional hopper and dropper outputs when either inventory is placed or moved by a piston. It includes matching chest halves. When the host omits the direction, GP3D conservatively checks every adjacent inventory. On sticky piston retraction, Endstone reports the direction of movement. The guard checks the head and the block being pulled in front of the piston.

**Existing connections.** On an earlier wheel a guest who could not open a parent chest still received its three diamonds if the owner had installed a hopper before creating the subdivision. The [shared claim engine](../legacy-common/src/main/java/com/griefprevention/legacy/LegacyClaims.java) now passes the final 2D or 3D boundary to Endstone after checking placement, ownership and claim cost, before saving. This covers commands, shovel selections and confirmed scroll changes, including shaped cutouts. The Bedrock server checks walls and any exposed floor or ceiling for connected inventories and automated double chests. A conflict leaves the previous boundaries and trust intact. Disconnect the link or move the boundary to keep both ends together. A rejected shovel selection or scroll preview can be retried.

The inspection reads loaded terrain only. Load the surrounding chunks and retry if they are missing. Full-height walls run from the world floor through the [highest non-air block](https://github.com/EndstoneMC/endstone/blob/v0.11.18/src/endstone/core/level/dimension.cpp#L63-L68) on either side of each wall column. Looking at both sides catches an outside dispenser pointing into an empty column. Height-limited rooms also check the exposed floor and ceiling.

**Check existing machines manually whenever the large-boundary warning appears.** The server skips the inspection for edits over 8,192 occupied columns, a 32,768-column bounding rectangle or 16,384 surface positions. The last limit depends on terrain and height. Endstone 0.11.18 has no general item transfer event. The check does not rescan saved claims at startup or cover direct changes by other plugins, console commands, minecarts or custom machines.

On December 28 we timed eight full-height 10×10 claim and abandonment cycles per wheel with two local clients. The median response time for `/claim` was 61 ms before the dispenser changes and 63 ms afterward. The median complete cycle was 100 ms for each. These timings include server ticks, disk writes and network transit. Sustained load remains unverified.

The [automation test](tests/bedrock/README.md#hopper-and-piston-tests) passed fifteen checks across two starts and five offline connections. A proposed ceiling and a guest placing rail under a protected chest were both rejected. Raising the ceiling let the cart deliver three diamonds within one room. The old scan skipped a 13×13 plot on the test terrain. The new scan detected a hopper at Y=243 and an outside dispenser at Y=275. Turning each outlet away allowed creation. A buried hopper at Y=14 blocked a player at Y=200 from placing a full-height subdivision wall across its outlet. Turning the outlet away allowed the edit. An existing hopper blocked both a new room ceiling and a later shrink. An inward-facing dropper blocked a wall while reversing the outlet allowed it. The protected chest kept all three diamonds through restart, and a hopper entirely inside the guest's own subdivision delivered three diamonds.

## Protection evidence and limits

The [player-owned 3D claim test](tests/bedrock/volumes.py) passed on Endstone 0.11.18 and Bedrock 26.71 with two offline clients across three server starts. Each player paid 25 blocks for a 5×5×5 claim. One used `/claim create` and the other marked the floor directly above with a shovel. Each was denied access to the other owner's chest until granted trust. Both claims and container trust survived a restart with new 3D claims disabled. The test then verified revocation and independent refunds.

The [dedicated test](tests/bedrock/README.md) exercised three server starts and eight offline client connections on 2026-12-28. It verified the advertised shortcuts, operator balance changes, immediate denial after de-op, shovel creation, 2D and 3D subdivisions, persisted chest access, private marker packets and refunds. It also checked item counts after trust revocation, melee, a powered piston, a water channel and TNT. The 24 gameplay checks included an L-shaped 3D subdivision, denied access in its notch and above its ceiling, a confirmed wall expansion from 16 to 20 columns, cancellation and trust after restart. A hopper installed after preview prevented the first confirmation. Removing it let the same preview succeed. The tested wheel had SHA-256 `70c26155d77009d52410e057ac302da5d0d83c006936cf6afaa3029568c6da98`.

The [fire test](tests/bedrock/fire.py) added two starts and four offline connections. Its thirteen checks covered dispenser placement, claim edits and piston movement, all three ignition tools, granted and revoked trust, and obsidian and basalt formation. The guest kept the denied dispenser and a second powered device lit fire in wilderness. After seven seconds of fire beside ten wool blocks, five claimed blocks and one wilderness block survived with fire ticks enabled. The exact count varies. With the opt-in rule, all ten survived in each location and the owner could still light a fire in the saved claim.

The [packaged tests](tests/test_wheel.py) include player volume limits in all three dimensions, permission changes between corners, nested and shaped boundaries, inspection failures and retries, unloaded chunks, automated chest halves, large volumes, fire settings, ignition above and below restricted subdivisions, disabled modes, negative Y, staff transfer during selection, synthetic XUIDs, duplicate identities, storage isolation and engine failure. HotSpot warnings go to stderr so they cannot corrupt the JSON greeting. A separate Xbox-authenticated client joined an earlier build, used the kit and created a claim. The updated server preserved the claim files, allowlist and operator record on restart. The automated interaction results above use isolated test identities.

**Open inventories.** In the control, a guest took three diamonds with permission and five more after revocation. The adapter tracks server-confirmed open and close packets for the tested Bedrock protocol. If an open viewer loses access, the server disconnects that viewer. Endstone 0.11 lacks a server-side close-inventory method. The retest left three diamonds with the guest and five in the chest. Revoking access after normal closure left the player connected. Check packet behavior again before changing Bedrock versions.

**Outstanding checks.** Repeat the multi-player tests with Xbox accounts and name changes. Test other platforms and versions, indirect ignition, large or previously saved hopper networks and add-on inventory automation, chest boats, indirect attacks, custom dimensions, sustained load with many loaded actors and open carts, and client rendering. The piston event omits its full moved-block list, so slime and honey use a conservative boundary check that can block safe movements near a claim. These tests establish functional coverage only for the cases above. Keep this build off production servers.
