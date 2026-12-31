# Forge 1.7.10 and the Crucible and Thermos companion

**Experimental, dedicated server only.** Use a disposable copy of the world. These builds cover selected Forge operations. A successful startup or one machine test cannot establish compatibility with a modpack.

Slow TCP activation and simultaneous FML handshakes can each cause a login failure on an unmodified server. The [login experiment](../forge-1.7.10-compat/README.md) documents a separate opt-in test component and the remaining limits.

| Host | Installation | Claim authority |
| --- | --- | --- |
| [Forge 10.13.4.1614](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.7.10.html) | Put `GriefPrevention3D-Forge-1.7.10-<version>.jar` in `mods/` | Shared file store in `plugins/GriefPreventionData/`, [legacy commands](../LEGACY-PLATFORMS.md#commands-and-data) |
| [Crucible 5.4](https://github.com/CrucibleMC/Crucible/releases/tag/v5.4) | Put the normal Bukkit or Universal JAR in `plugins/` and `GriefPrevention3D-Crucible-1.7.10-<version>.jar` in `mods/` | The running Bukkit plugin, including its normal configuration and commands |
| [Thermos 57 and 58 alpha](../bukkit-1.7.10/README.md#stock-thermos) | Put the Thermos plugin in `plugins/` and the same Crucible companion in `mods/` | The running Bukkit plugin, using the same datastore |

Use **one** of these installations. Never run the native Forge protection mod alongside the Bukkit plugin or the Crucible companion. The companion needs the hybrid’s Bukkit world lookup. It has no commands, second copy of the core or separate player data. Restart for plugin changes. Hot reload is unverified.

## Build and reproduce

Use JDK 21 to run Gradle, a Java 8 server toolchain and Python 3. Run from the repository root. The verification task requires the path to an existing accepted EULA file.

```sh
./gradlew -Pjitpack=true -PlegacyPlatforms=true :forge-1.7.10:jar :forge-1.7.10:crucibleJar
./gradlew -Pjitpack=true -PlegacyPlatforms=true :forge-1.7.10:checkForgeServer :forge-1.7.10:checkForgeTools \
  -PlegacyEula=/path/to/accepted/eula.txt
```

The build pins the server, Forge, MCP SRG, SpecialSource, LaunchWrapper and ASM inputs and checks their SHA-256 values. Gradle maps only the compilation classpath into the SRG names FML loads. This avoids running ForgeGradle 1.2 in the modern Gradle process. The integration runner checks its additional runtime libraries against [libraries.sha256](libraries.sha256) and uses a fresh loopback-only server. After populating the cache the tasks can run with `--offline`.

## BuildCraft tank tests

Use the [combined BuildCraft 7.1.27 JAR](https://www.mod-buildcraft.com/releases/BuildCraft/7.1.27/buildcraft-7.1.27.jar) in a disposable environment. Both runners check SHA-256 `7a0b4c6b394c5caf7adf72fe93493d63e7bc6851ccc432381f8e5319034f0bd0`. GP3D does not bundle BuildCraft.

```sh
./gradlew -PlegacyPlatforms=true :forge-1.7.10:checkForgeBuildCraft :forge-1.7.10:crucibleJar \
  -PlegacyEula=/path/to/accepted/eula.txt -PbuildCraftJar=/path/to/buildcraft-7.1.27.jar
```

For each hybrid, pass the Java 8 executable, server JAR, server libraries directory, matching Bukkit or Thermos plugin, Crucible companion, fixture, BuildCraft and accepted EULA file in that order.

```sh
python3 -B platforms/legacy-tests/buildcraft_tanks.py "$java8" "$server" "$libraries" \
  "$plugin" "$bridge" platforms/forge-1.7.10/build/probes/ForgeFixture.jar "$buildcraft" "$eula"
```

The native runner uses a non-operator FML client to create a 3D claim before installing BuildCraft. The [hybrid runner](../legacy-tests/buildcraft_tanks.py) seeds the equivalent claim at X/Z −2 through 2, Y 4 through 8, and enables tile ticks without players in its temporary world. The [tank fixture](src/fixture/java/com/griefprevention/fixture/BuildCraftProbe.java) runs with no players connected. It primes the mod's neighbor cache, waits 25 ticks before powering the pipes, then checks each physical tank and pipe after the transfers and again after restart.

Before the fix, filling or draining an upper tank could affect the protected tank below it. Overflow traveled in the other direction. Gravity alone also crossed the ceiling on native Forge. The guards now check each vertical BuildCraft link, even outside a machine tick, and check Forge `IFluidHandler` fills and both drain overloads during machine access. Simulated and committed transfers follow the same rule.

On December 27, Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha produced the following results both live and after restart. Pairs show lower and upper tank contents in mB.

| Operation | Across the 3D ceiling | Same claim and wilderness controls |
| --- | ---: | ---: |
| Gravity | 0 / 2,000 | 2,000 / 0 |
| Fill from above | 0 / 3,000 | 3,000 / 0 |
| Drain from above | 4,000 / 0 | 3,000 / 0 |
| Overflow from below | 16,000 / 0 | 16,000 / 2,000 |
| Cached handler on one tank | 1,000 | 1,250 |

A separate [two-player test](src/machineProbe/java/com/griefprevention/fixture/RetainedInventories.java) uses a Forge fluid handler without BuildCraft. It retains a reference before a claim changes, then tries to drain 300 mB and add 100 mB. The old native build left 500 mB in a protected tank. All four updated hosts kept 700 mB when denied and 500 mB when allowed through the resize and restart checks.

### Powered transport pipes

The same commands run the [pipe fixture](src/fixture/java/com/griefprevention/fixture/BuildCraftPipes.java). Each line connects a source chest or tank to a wooden extraction pipe, a stone transport pipe and a receiving chest or tank. The fixture supplies power through BuildCraft's energy interface. A temporary Forge chunk ticket keeps four test chunks active without players. After 420 machine ticks the fixture counts both endpoints, the contents of each pipe and loose diamonds in the world. It repeats the counts after 380 machine ticks on the second boot.

On December 28 the previous JARs allowed a blocked pipe to eject diamonds into the world. A drop could land outside the claim even though the destination chest stayed empty. On native Forge, creating a claim after the pipes connected or while the diamonds were moving let all three diamonds reach the other chest. The guards now check cached neighbors and both stages of item routing. A blocked route can use BuildCraft's own return path. Water output checks also run before filling a side section, since BuildCraft resets disconnected sections on reload.

Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha passed the following checks live and after restart. All three diamonds and all 100 mB of water in each line were accounted for.

| Boundary location | Diamond line | Water line |
| --- | --- | --- |
| Same claim or all wilderness | Three reached destination | All reached destination |
| Source to wooden pipe | Three stayed at source | All stayed at source |
| Between the two pipes | Three returned to source | All remained in wooden pipe |
| Stone pipe to destination | Three returned to source | All stayed in the two pipes on the source side |

After BuildCraft cached its neighbors, the fixture created an additional 3D claim through the native Forge claim service or the Bukkit plugin's `DataStore.createClaim` on each hybrid. This put a boundary at the intake of one line and between the pipes of another, with a third line entirely inside. Both the diamond and water lines matched the corresponding rows above on all four hosts.

### Changing a claim during transport

On December 28, all 33 pipe lines passed live and after restart on Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha. The fixture created a claim while the first 10 mB of water was in the wooden pipe's output section, then placed a neighboring block to refresh BuildCraft's connections. Earlier builds lost those 10 mB when the connection disappeared. The pipe now clears the blocked route and recovers the liquid into its center. All 100 mB remained in the first pipe live and after restart. A second line entirely inside the new claim delivered all 100 mB.

Three separate lines had three diamonds each in their wooden pipes when a new boundary cut all three routes. One source chest still had space, one was filled with stone and the third had been removed. Earlier builds dropped both rejected stacks into the world. The current build returned three diamonds to the available chest and kept the other six in their original pipes. After restart the fixture kept both return paths blocked for 120 ticks and verified the stacks were still in the pipes. It then freed one slot and replaced the missing chest. Both stacks returned within another 260 ticks. The destination chests stayed empty and no loose diamonds appeared.

The [claim fixture](src/fixture/java/com/griefprevention/fixture/BuildCraftClaims.java) shrank two existing 9×9×5 claims to 5×5×5 while eight lines carried water or diamonds. Both sides of each new boundary were checked every tick for 120 ticks, with and without a neighboring block update. Four lines entirely inside the smaller claims continued to deliver. Deleting one claim reopened its four blocked routes while the other four stayed protected.

On all four hosts the previous build left 100 mB stuck after deletion if a block update had disconnected the pipe. GP3D now remembers which faces were blocked when BuildCraft refreshed its connections. When one reopens, GP3D asks BuildCraft to recalculate its routes. The updated builds delivered all 100 mB without another block change, new power or a restart.

BuildCraft warns about Cauldron-derived servers on the hybrids. These BuildCraft tests have no logged-in players. The two-player tests use a separate fixture. Modded clients, sustained high-volume traffic, other pipe types, other BuildCraft versions and complete modpacks still need testing.

## Data and messages

The native server reads `plugins/GriefPreventionData/` even when no Bukkit plugins are installed. Before upgrading, stop the server and back up the existing store. On the first startup, GP3D checks the identity mode and moves the old `config/GriefPrevention3D/` directory as a unit. Both paths must be on the same filesystem. Two populated stores, a missing identity marker on existing claims, incompatible identity modes or symbolic links require offline review.

Set `GriefPrevention.Locale` in `config.yml` to a language code such as `es` or `pt_BR`. The server installs the 15 Paper language files in `Lang/` and preserves existing files. After a restart, individual entries in [messages.yml](../legacy-common/src/main/resources/legacy-messages.yml) override the configured language, then English supplies missing keys. The `Messages` section accepts direct text or a nested `Text` key. Use `&` or `$` for legacy formatting. Existing explicit command translations in `messages.properties` keep priority.

```yaml
Messages:
  BlockClaimed: '&bThis block belongs to {0}.'
  ClaimKitReceived: '&aYour claiming tools are ready.'
```

## Native Forge commands

Use a matching Forge client for the standard installation. A Java 8 client with Forge 10.13.4.1614 and no client mods completed login, received both kit items and saw the cooldown on the second request. Stock Forge 1614 can leave vanilla clients waiting for FML negotiation indefinitely in practice. The [optional vanilla login experiment](../forge-1.7.10-compat/README.md#vanilla-clients-on-native-forge-1614) covers a native server with GP3D as its only gameplay mod. GP3D stays on the server.

Operators can give a kit with `/claimkit ForgeMember` or `/claim kit ForgeMember` without changing that player’s cooldown. Name completion uses connected players. The same command without a name is available to everyone.

The native mod registers the shared [legacy commands](../legacy-common/src/main/java/com/griefprevention/legacy/LegacyCommands.java) for connected players. If another mod already owns a label, Forge keeps the existing command and logs a warning. The hybrid companion leaves player commands to Bukkit.

| Action | Commands |
| --- | --- |
| Get claim tools | `/claimkit` or `/claim kit` |
| Create or inspect | `/claim [radius]`, `/claim create [radius]`, `/claim create <width> <length> [height]`, `/claim show`, `/claim blocks`, `/claimslist`, `/claim help` |
| Create other shapes | `/claim 3d <radius> <height>`, `/claim shape <x,z> ...`, `/claim sub <radius> [height]`, `/claim subshape <x,z> ...` |
| Resize or merge | `/claim resize <radius> [height]`, `/claim extend <direction> <amount>`, `/extendclaim <amount>` in the direction you face, `/claim merge <x> <z>` with the adjacent claim’s coordinates from `/claimslist` |
| Grant or revoke trust | `/claim trust <name> [type]`, `/claim untrust <name>`, `/trustlist`. Shortcuts include `/trust`, `/accesstrust`, `/containertrust`, `/managetrust` and `/untrust`, each followed by the player name. |
| Change settings | `/claim pvp` or `/claimpvp`, `/claim restrictsubclaim` or `/restrictsubclaim` |
| Remove a claim | `/claim abandon` or `/abandonclaim` |
| Create an administrative claim | `/aclaim create [radius]` requires operator permissions. |

The kit gives one golden shovel and one stick per player every 24 hours. Edit `GriefPrevention.Claims.ClaimKit` and `ClaimKitDelay` in `plugins/GriefPreventionData/config.yml`. Both commands share one saved cooldown. A full inventory or invalid entry leaves the whole kit unclaimed. The [optional kit alias example](../poseidon/README.md#claim-kit) also works in `plugins/GriefPreventionData/alias.yml`.

The [staff command reference](../LEGACY-PLATFORMS.md#staff-commands) covers native server operators. Use `/aclaim help` in game. `/ignoreclaims` is temporary. It grants direct block and container access and leaves ownership, trust management, automated actors and PvP rules unchanged.

## Shovel and investigation tools

On native Forge, use `/claimkit` and right-click opposite corners with the golden shovel. To resize a rectangle, select a corner and then its replacement. Use the stick to inspect a block or sneak and right-click to see nearby claims. Both tools can target distant blocks in loaded terrain. Only the player using the tool sees the markers.

| Mode | Command | Selection |
| --- | --- | --- |
| Basic | `/bc` | Two corners |
| Player-owned 3D claim | `/3dc`, `/3dclaims`, `/3dbasicclaims`, `/basicclaims3d` or `/claim mode basic3d` | Two opposite corners including the floor and ceiling |
| Subdivision | `/sc` or `/3dsc` | Two corners inside a claim. For 3D, use the intended floor and ceiling. |
| Shaped claim or subdivision | `/shapedclaim` or `/ssc` | Click each turn, then return to the first column. |
| 3D shaped subdivision | `/3dssc`, `/3dshapedsubdivideclaims` or `/claim mode 3dshaped` | Close the flat outline, then click above or below the first corner to set the other height. |
| 3D administrative claim | `/3dac` | An operator selects opposite corners at different heights. |

Player-owned 3D claims are off by default. Set `GriefPrevention.Claims.Allow3DClaims` to `true` in `plugins/GriefPreventionData/config.yml` and restart. On native Forge this applies to all players. The default `Minimum3DClaimSize` of 5 applies to each axis. `/claim create 5 5 5` costs 25 claim blocks by default and starts at your feet. A different player can claim the floor immediately above. Set `Use2DClaimBlockCostFor3DClaims: false` under `GriefPrevention.Claims` to charge 125 for all five layers. Existing claims use the new price on restart. `/claim create 5 20` reserves the whole column for 100 claim blocks either way.

To require 3D player claims, set `AllowBasicClaims: false` under `GriefPrevention.Claims`. This enables 3D claims even with `Allow3DClaims: false`. The shovel starts in 3D mode. When a player omits the height, `/claim`, `/claim <radius>` and `/claim create <width> <length>` use `Minimum3DClaimSize` layers from the player's feet upward, shifting down near the build limit. Set `Maximum3DClaimHeight: 64` to allow up to 64 layers, counting the floor and ceiling. The default `0` is unlimited. Existing claims stay protected. Admin claims and subdivisions keep their existing rules.

For **shaped subdivisions**, hold the shovel and use `/sr` or `/claim sr` while standing inside or aiming at the subdivision. Aim at the side to move and scroll one slot at a time. Look straight up or down from inside a 3D outline to move the ceiling or floor. Right-click to apply. Left-click a block, press Q or use `/sr cancel` to discard the preview. Other players retain their existing permissions until confirmation.

In `config.yml`, the defaults under `GriefPrevention.Claims` are `ModificationTool: GOLDEN_SHOVEL`, `InvestigationTool: STICK`, `InvestigationDistance: 100` and `NearbyRadius: 150`. Match `ClaimKit` to any tool changes. `GriefPrevention.VisualizationTicks` defaults to 200.

The [tools test](smoke.py) uses two protocol clients with FML negotiation and no client GP3D. It rejected an 81-block claim, created a 100-block claim and resized it to 121 blocks using distant clicks. It also caught a cancelled block click replacing the first glowstone corner with real terrain. The server now resends affected markers after Forge sends its correction. The guest checked the notch, ceiling and cancelled previews before the owner applied a change. After restart the test verified revocation, switched to an iron shovel and compass, then drew a second room downward with separate trust and a protected gap. Facing the same corner from the north and west moved different walls. The guest’s chest window stayed open during the preview and closed immediately when the confirmed edit excluded its column.

## What runs on Forge

FML binds connected server players to authenticated UUIDs in online mode or exact names offline. Synthetic actors and unbound players have no trust inside claims. The integration suite uses offline mode. Never depend on unverified usernames on a public server. A stick or `/claim show` sends temporary block changes only to the viewer. A 2D preview places glowstone at each corner and a gold block one step along each adjoining edge. Short edges share a gold marker where the two positions coincide. These markers follow nearby solid or liquid surfaces, skipping tall grass. A 3D preview keeps its glowstone frame around the floor and ceiling and up each corner. Each preview uses at most 512 markers in loaded chunks within 128 blocks on each horizontal axis. Drawing a new preview or waiting 160 server ticks restores the current blocks, even when the viewer is idle.

Forge events cover single and multi-block placement, breaking, use, buckets, direct tile inventory slots, damage, player combat, and explosion lists. Unknown modded blocks require build trust. A small loading plugin runs after the FML deobfuscator. It checks the number and signatures of required hooks and guards pistons, dispenser ticks, flowing liquids, burning, lava ignition, tile updates and both scheduled and random custom block updates. A blocked flow stops the entire update at that source. Piston checks can also reject harmless actions near a boundary.

Stationary lava can ignite several blocks in one tick. The native guard checks each attempted fire placement. A nearby claim no longer prevents ignition on wilderness blocks. Small fireballs also place fire directly. GP3D checks the actual air block they would ignite, including the block above a 3D ceiling. Direct small and large fireball hits on nonliving entities use the target’s position. Only the connected shooter can supply build trust. Forge still handles living targets through its damage events. These hooks are disabled in the machine companion for hybrids.

Native Forge checks each effect of a vanilla splash potion at each recipient’s position. Harming a claimed animal requires build trust. This includes jump boost, which can let animals escape fences. Helpful effects such as speed still apply. Instant health and damage switch roles for undead. A player attacking another player must have PvP enabled at both positions. Self hits and ordinary witch attacks on players still work. Dispensers, missing throwers and fake players receive no build trust. The hybrid companion leaves potion handling to the host.

On native Forge, GP3D cancels `EntityStruckByLightningEvent` for a pig inside a claim to prevent its conversion into a zombie pigman. Lightning also places fire directly, independently of the entity event. The loading plugin checks the destination of each fire placement at impact, at nearby random positions and on later flashes. A bolt on either side of a claim edge can still ignite wilderness. The hybrid companion skips these lightning hooks.

The native build and Crucible companion share the machine hooks. Each tile tick records its source world and coordinates at entry. A nested tick restores the previous source on exit, even if a callback throws. The guards check vanilla World and Chunk block and metadata mutations, lookup, insertion and removal of tile entities. The chunk checks translate local offsets to absolute coordinates. The source and destination must be in the same claim or both unclaimed in the same world. Cross-world operations into claimed land are denied. The companion compares real Bukkit claim objects at both coordinates, including height and subdivisions. Shared [event checks](src/main/java/com/griefprevention/forge/runtime/BlockGuards.java) cover breaking, all snapshots of multi-block placement, bucket endpoints, bonemeal and hoe use. On the hybrids a Forge fake player receives no ownership through a copied profile. Connected players continue through Bukkit’s normal trust checks.

When a machine schedules an update for a custom block, the server checks the requested location against the active source before queuing it. The update can run several ticks later, after the tile tick has ended. The server then uses the scheduled block's own location as the source for block changes and inventory checks. This also covers custom blocks without a tile entity. The dispatch hook covers the normal `WorldServer` block tick queue, its immediate path and the independent random ticks selected while updating active chunks. It treats classes outside `net.minecraft.` as custom, leaving vanilla physics under its existing rules.

During a synchronous machine tick, [inventory guards](src/main/java/com/griefprevention/forge/runtime/MachineHooks.java) recheck reads, extraction, closing-slot removal and writes on vanilla chests, hoppers, droppers, dispensers, furnaces, brewing stands, beacons and inventory carts. The guards use the cart's current block and both backing inventories of a cached `InventoryLargeChest`. A protected half blocks the entire combined operation. Both builds guard the static hopper insertion helper before it consumes an input stack.

A modded tile can retain an `ItemStack` from a successful read or deposit and edit it later without another slot call. GP3D keeps weak references to these items in the vanilla inventories above. Before that same tile ticks again, GP3D checks its access at each inventory's current location. If access has ended, GP3D copies only the shared stacks still in that inventory so later edits cannot affect the stored items. Extraction does not register a new shared item.

For mod classes the [transformer](src/main/java/com/griefprevention/forge/bootstrap/ProtectionTransformer.java) scans declarations for the four public SRG slot methods. It can guard individual overrides without resolving the mod's inheritance tree during loading. At runtime the check requires an `IInventory` with a known location, such as a tile or entity. It cannot infer a location for a private storage object or arbitrary wrapper. Direct access to a mod's own fields or unrelated methods is outside this check.

On native Forge, [hopper checks](src/main/java/com/griefprevention/forge/runtime/HopperHooks.java) also run during direct updates and hopper minecart transfers outside the tile tick. They check the source, the block being queried, both halves of a joined chest and the actual location of a returned chest cart. Loose items are filtered by position before vanilla selects its first drop. Hybrid transfers use different code. The companion leaves the native scans and pickup checks to the hybrid's Bukkit setup.

## Evidence and limits

**Restoring saved block ticks.** A machine could call the public queue method used by the chunk loader (`WorldServer.func_147446_b`) to schedule a custom block inside a different claim. Forge 1614, Crucible 5.4 and Thermos 57 and 58 all reproduced it. The [queue test](src/machineProbe/java/com/griefprevention/fixture/QueuedProbe.java) now verifies that the local update succeeds and the foreign one is blocked. Only the matching world, position and block being restored by the loader can skip the machine check, once. The native restart test also verifies that a saved timer next to a distant chest survives a machine loading the chunk.

**Saved chests at chunk boundaries.** A vanilla chest ticking at a chunk edge can load an adjacent chunk. Forge restores saved tiles before the new chunk is visible to world lookups. Checking the saved tile as a machine write used to request the same chunk again and cause a `StackOverflowError` immediately after `Done`. The [machine hooks](src/main/java/com/griefprevention/forge/runtime/MachineHooks.java) now recognize the exact chunk and tile being restored by the Anvil loader. The exception applies once, before tile callbacks. The initiating machine retains its usual restrictions throughout.

A copied Forge 1614 world reproduced the crash on the previous build and passed three starts, saves and clean shutdowns with all six chest inventories unchanged after the fix. The [automated regression](smoke.py) saves a distant chest and loads it from a machine tick after restart. It checks that all 13 diamonds survived and that the same machine still cannot access a protected chest during that tick. The shared hooks also passed the existing machine and restart suites on Crucible 5.4 and Thermos 57 and 58.

On native Forge 1614 an already open double chest used to allow another shift-click after a trust change. The server now checks each half when a player edits claims or trust and during the normal open-container check. It closes a disallowed window before accepting the next click. The FML client test reuses the old window ID after revocation and again after claiming just one half of a wilderness chest. The first pair of clicks leaves 3 diamonds on the player and 12 in the chest. The second leaves 8 on the player and 7 in the chest. Both allowed and denied transfers are checked against server inventory counts. Remote menus with undocumented inventory wrappers and other mods handling cursor overflow are unverified.

* A separate operator and member verified `/claimslist`, admin claims, bonus and accrued blocks, and the saved balance after restart. With ignore mode off, ordinary digging remained denied even for the operator. Reconnecting and respawning both cleared the override. A fake player with the same profile had no override.
* Before the operator-removal hook, de-opping a viewer and processing a click in the same tick moved the last five diamonds out of a protected chest. The native Forge transformer now rechecks the menu when the server removes the operator. Both a network click after `/deop` and a direct same-tick click left five diamonds in the chest and the three previously withdrawn diamonds with the player. The hybrid companion skips this hook.
* Two protocol-5 clients completed the FML handshake without GP3D installed, created and resized a claim, reconnected after restart, revoked trust and deleted the claim. They checked help, claim and trust listings, rejected a non-operator’s administrative claim and restricted a 3D subdivision. A client facing east used `/extendclaim 1` and verified that only the east edge moved. The owner granted access, build and container trust with the standalone commands. The visitor could open a chest with build or container trust, and could not open it with access trust alone or after revocation.
* For a 9×9 claim the command and stick each sent exactly four glowstone corners and eight gold blocks to the owner. The rest of each edge stayed clear. The fixture checked raised stone, a water source, grass under tall grass, unchanged world blocks, no marker packets on the other connection, restoration before replacement and timed restoration on an idle client. After restart the visitor requested previews and received 36 glowstone blocks on a 5×3×5 claim, then six glowstone corners and ten distinct gold blocks on an L-shaped claim with two short edges.
* The [fixture mod](src/fixture/java/com/griefprevention/fixture/ForgeFixture.java) registered a custom machine block and ran a real tile update. The machine could write a block and locate a chest in wilderness. Both operations failed across the claim border. The [shared machine fixture](src/machineProbe/java/com/griefprevention/fixture/MachineProbe.java) initially reproduced unauthorized direct chunk and cached inventory operations on Forge. It now verifies both outcomes at negative coordinates. A separate server command checks the blocks and slots outside the machine tick and after restart. Forge events covered fake players with the owner's profile, custom block use, multi-placement, a boat, PvP toggling, 3D floors and ceilings and the notch of a concave claim.
* An actual scheduled block update initially replaced stone and extracted an item across a claim edge on Forge 1614 and Crucible 5.4. After the fix the shared probe on Forge, Crucible and both Thermos builds changed stone to gold and extracted the item only in wilderness. The adjacent claim kept its stone and one item. A machine could queue a local marker but could not start a marker inside the claim. An independently scheduled marker inside the same claim still ran. The tests inspect block and inventory contents outside the callbacks before and after restart.
* On Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha, [two machines](src/machineProbe/java/com/griefprevention/fixture/QueuedProbe.java) at X = 34 and 38 queued custom block ticks targeting separate chests and stone blocks at X = 36. The claim shrank while both ticks were pending. Only the wilderness machine could then replace stone with gold and take one of two diamonds. A second pair of ticks stayed in the chunk queue through expansion and ownership transfer. On restart both callbacks ran from the saved queue and only the machine inside the transferred claim could act. Console checks verified local markers, blocks and exact item counts for both pairs.
* The [random tick probe](src/machineProbe/java/com/griefprevention/fixture/RandomProbe.java) fills a patch in one active chunk after the claim shrinks. The game selects the source blocks on either side of the edge. The probe schedules no updates. Each source tries to replace two stones and take one diamond from each of two cached chest inventories. On Forge 1614, Crucible 5.4, Thermos 57 and Thermos 58 alpha, the previous builds permitted both cross-boundary writes and extractions. The updated builds allowed local writes and extractions only. Each remote target kept its stone and two diamonds. Each local target had a gold block and one diamond. The fixture checks the actual world outside the callback and again after transfer and restart.
* The hybrids used the Bukkit datastore to resize and transfer the claim, then verified the new owner after restart. Native Forge used player commands, including transfer confirmation. After losing operator status the former owner could no longer resize the transferred claim. The new owner had 56 claim blocks left after restart and recovered all 81 blocks on abandonment.
* On Forge 1614, the shared fixture initially failed all three denial checks for a retained combined chest, a chest subclass overriding the four slot methods with separate storage and a retained chest cart. The corrected build passed both allowed and denied operations. The fixture reads the local half with the protected partner in either position, inspects the custom backing slots and checks the identity and count of returned hopper inputs. These are synthetic objects acquired before the actual machine tick.
* A machine that read a live vanilla chest stack before a claim shrank could change its count afterward on Forge 1614, Crucible 5.4 and Thermos 57. The [inventory fixture](src/machineProbe/java/com/griefprevention/fixture/RetainedInventories.java) reproduced the same problem on eight more inventories on Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha. These were hoppers, droppers, dispensers, furnaces, brewing stands, beacons and parked chest and hopper minecarts.
* With the fix, all four hosts preserved the item names in the eight inaccessible inventories. Each local control accepted the new name. In the seven inventories with a second slot the protected stack stayed at five diamonds while the local stack fell to four. After restart the test read those seven inventories back from the world for both a shrinking and an expanding claim. The beacon payment slot exists only during the live test.
* The [resize fixture](src/machineProbe/java/com/griefprevention/fixture/QueuedProbe.java) passed on Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha, both live and after restart. The first machine lost access when the claim shrank. The second lost access when the claim expanded over a wilderness chest and changed owner. Both machines edited their retained references before shutdown. Each inaccessible chest kept four diamonds and a separately inserted seven-diamond stack with its original custom name. The local stack fell from four to three and the extracted pair fell to one in local storage. Its old slot stayed empty. This covers the same modded tile and vanilla chest across separate synchronous ticks. Arbitrary inventory subclasses, shared caches across machines and other callbacks remain outside this check.
* The [native hopper fixture](src/fixture/java/com/griefprevention/fixture/HopperProbe.java) reproduced a direct push into a claimed chest, a hopper cart pulling through a 3D floor and a rejected cached chest insertion consuming its input. On Forge 1614 the corrected build preserved the contents of the blocked hopper and both test chests across restart. Once the claim was deleted, the same hopper resumed transferring. Same-claim and wilderness transfers succeeded. Additional checks covered a double chest with only its far half claimed, a chest cart overlapping the search box, stationary and minecart pulls, and permitted and protected drops spawned in either order. Direct pickup calls also succeeded for local drops and left protected drops intact. A separate retained-handle test used two real double chests returned by Minecraft. After restart the split chest remained empty and the permitted chest contained both deposited items. The same chest cart moved from X = −4.5 to −3.5 and back. Its stack was inaccessible inside the claim, unchanged on return and could then merge with a permitted deposit.
* The [moving hopper cart fixture](src/machineProbe/java/com/griefprevention/fixture/RailProbe.java) runs six carts on straight rails in normal server ticks. A cart leaves a claim just before its first pickup, with a three-diamond drop still within reach on the protected side. A separate cart rolls under a chest on a 3D floor at Y 6. Each scenario also runs inside one claim and in wilderness. On Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha the carts rolled about 1.36 blocks beyond the test edge and stopped on unpowered brakes. The denied carts stayed empty, leaving three diamonds on the ground and one in the chest. The four controls per host collected their full stacks. All six carts, positions and item counts per host matched after restart. The Forge floor is a separate player's 3D claim. The hybrids use a 3D subdivision.
* Direct game updates compared a powered piston, bucket dispenser, flowing water, deterministic fire spread and a real explosion against wilderness controls. Those tests exercise specific updates, not every timing or redstone combination.
* The [splash probe](src/fixture/java/com/griefprevention/fixture/SplashProbe.java) reproduced an ownerless potion poisoning, boosting and damaging a claimed pig when it hit a wilderness pig. With the fix, both pigs received speed and only the wilderness pig received the other three effects. The probe also checked the owner, an untrusted visitor, a copied owner profile, build and container trust, and reversed healing on undead. Two connected players tested poison, actual health loss and self hits with PvP enabled and disabled, including moving either player outside the claim. Additional checks covered a witch as the source, a 3D ceiling and a concave notch. The seven scenarios ran on Forge 1614 across two boots. Mods that replace vanilla potion delivery remain unverified.
* The [ignition probe](src/fixture/java/com/griefprevention/fixture/IgnitionProbe.java) runs both stationary lava ignition paths, small fireball collisions against blocks, and small and large fireball hits on boats. The old JAR failed 12 of the first 24 checks. Three wilderness lava destinations stayed dark, three unauthorized shots started fires, and six shots destroyed protected boats. The fixed JAR passed all 48 checks over two boots. These include both sides of a rectangle, a 3D floor and ceiling, a concave notch and a tick that tries to ignite both sides of one boundary. The rectangle tests also compare the owner, a guest, a copied owner profile, build trust, container trust and shots without a player. The fixture controls the random choices for lava and ticks the actual projectiles. It does not exercise a modded projectile or every nonliving entity.
* The native [lightning probe](src/fixture/java/com/griefprevention/fixture/LightningProbe.java) added two bolts to the server's weather queue, one at the last claimed block and one just outside. On the original build each bolt converted both pigs and lit claimed blocks. With protection, each claimed pig survived and each wilderness pig became a zombie pigman. The probe checked the Forge events and counted the replacement entities. It briefly used normal difficulty and seeded the bolts to attempt fire one block east and west. Only wilderness caught fire. After clearing those flames, the probe verified that a later flash reignited only the wilderness impact site. This covers controlled strikes on a 2D boundary. Natural storms and modded lightning remain unverified.
* Crucible 5.4 and Thermos 57 and 58 alpha each passed the shared fixture's allowed and denied wrapper, overridden inventory and cart checks with the companion enabled. The [hybrid fixture](../bukkit-1.7.10/probe/CrucibleMachine.java) also checked actual chest contents and read the resulting block back through Bukkit. See [hybrid evidence](../bukkit-1.7.10/README.md#crucible-machine-test).

Unverified paths include raw chunk or inventory storage, retained mutable stacks in custom inventories or shared between machines, custom inventory APIs outside the tested methods, private task queues, asynchronous machines, entity automation beyond the tested cart paths, long-range item actions, opaque wrappers, mod-specific fluid and energy networks, and coremods that replace these methods. Test each machine and both allowed and denied paths with the intended server configuration. The synthetic fixtures belong only in disposable tests. No modpack is marked supported.
