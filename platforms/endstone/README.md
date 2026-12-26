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
2. Copy `platforms/endstone/build/dist/endstone_griefprevention3d-20.0.0-py3-none-any.whl` into the server's `plugins/` directory. Keep only one GP3D wheel. Endstone loads the [Python plugin entry point](https://github.com/EndstoneMC/python-example-plugin) on startup.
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
| Check the balance | Use `/claimslist` and `/claim blocks`. The default minimum is 100 blocks with at least five blocks on each side. A 5×20 rectangle is valid. |
| Delegate | Use `/trust`, `/accesstrust`, `/containertrust`, `/managetrust` or `/untrust` with an exact online name. Quote names containing spaces. Inspect grants with `/trustlist`. |
| Edit geometry | Use `/claim sub <radius> [height]`, `/claim 3d <radius> <height>`, `/claim shape <x,z> ...`, `/claim subshape <x,z> ...`, `/claim resize`, `/extendclaim` or `/mergeclaims`. Use `/claim help` for syntax. |
| Manage the claim | Use `/restrictsubclaim`, `/claimpvp` or `/abandonclaim`. Staff commands such as `/aclaim`, `/adminclaims`, `/deleteclaim` and `/ignoreclaims` require operator status. |

On a standard rectangle the private preview uses four flame particles and eight crit particles. It never edits world blocks. The server sends particles at the inspection height or on the 3D frame. The shovel and stick use direct block interactions. Distant air clicks, persistent block previews and Paper's entire shortcut set remain open work.

Edit `config.yml` under the data directory and restart. The common settings cover `GriefPrevention.Locale`, claiming costs, accrual, subdivision and shape options, `Claims.ClaimKit` and `Claims.ClaimKitDelay` under `GriefPrevention`. The default cooldown is 86,400 seconds. Kits use available empty main inventory slots and Bedrock item names. The standard kit contains one golden shovel and one stick. `griefprevention.claimkit` defaults to everyone. The `.others` and `.bypass` permissions default to operators. Individual translations can be overridden in `messages.yml`.

## Protection evidence and limits

The [dedicated test](tests/bedrock/README.md) exercised two server boots and five offline client connections. It verified real block and item counts, trust across restart, 3D chest access, denied and allowed melee, a powered piston, a water channel, TNT, shovel creation, refunds and private marker packets. A separate online-mode server reached plugin enable and clean shutdown using Java 17. No authenticated Xbox client participated. The [wheel tests](tests/test_wheel.py) also check synthetic XUIDs, shape edges, negative Y, duplicate identity rejection, storage isolation and engine failure.

**Open inventories.** In the control, a guest took three diamonds with permission and five more after revocation. The adapter tracks server-confirmed open and close packets for the tested Bedrock protocol. If an open viewer loses access, the server disconnects that viewer. Endstone 0.11 lacks a server-side close-inventory method. The retest left three diamonds with the guest and five in the chest. Revoking access after normal closure left the player connected. Check packet behavior again before changing Bedrock versions.

**Outstanding checks.** Test authenticated joins and name changes, other platforms and versions, fire spread, hopper and add-on inventory automation, container vehicles, indirect attacks, custom dimensions, sustained load and client rendering. The piston event omits its full moved-block list, so slime and honey use a conservative boundary check that can block safe movements near a claim. These tests establish functional coverage only for the cases above. Keep this build off production servers.
