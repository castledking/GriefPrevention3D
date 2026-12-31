# Legacy Minecraft compatibility

20.0.0 release candidates · 2026-12-28

The original test matrix was built on the 19.3.9 development checkout. Published 19.3.9 files do not include these changes. The new targets remain **experimental**. No new platform has full protection coverage or production approval. See [20.0.0 packaging](#packaging-and-release-policy) for the exact candidate set.

## How to read the matrix

* **Compiled** means the server adapter was built and its package checked.
* **Booted** adds a dedicated-server start and a check that GP3D initialized.
* **Functional** adds headless player connections and the listed assertions, including restart where indicated. A protocol client verifies packets and game state, not rendering.
* **Full protection** requires the mechanic matrix below on the exact host, including its modpack and permitted controls. **Production-ready** also requires verified account authentication, data import and recovery, performance under load and a deployment review.
* **Blocked** records a reproducible failure. **Untested** means there is insufficient evidence for that combination.

### Historical targets

Use exactly the server profile shown. The JAR column omits the common `GriefPrevention3D-` prefix and, where present, the project version. All new binaries target Java 8. Servers may require a newer JVM. No tests installed GP3D on a client.

| Minecraft | Host and JVM | JAR | Highest evidence |
| --- | --- | --- | --- |
| Beta 1.7.3 | CraftBukkit 26bd45c2 / Bukkit 79ac053e and archived CraftBukkit b1092, Java 8 | Bukkit | Functional, two clients and restart |
| Beta 1.7.3 | Project Poseidon 1.1.12-261108-0541-6943873, Java 8 | Bukkit | Functional, two clients and restart |
| Beta 1.7.3 | Poseidon V2 2.0.0-rc-5, Java 25 | Bukkit | Functional, two clients and restart |
| Beta 1.7.3 | UberBukkit 2.0.2-241217-1442-3a5552b, Java 8 | Bukkit | Functional, two clients and restart |
| Beta 1.8.1, 1.0–1.2.5 | [Selected CraftBukkit builds](poseidon/README.md#early-craftbukkit-player-and-inventory-tests), Java 8 | Bukkit | Functional, two clients, held items on trust revocation and restart |
| 1.3.2–1.7.9 | [Selected CraftBukkit builds](#combined-bukkit-download), Java 8 | Bukkit | Functional, two clients, trust, chest access and restart |
| Beta 1.7, 1.7.2, 1.7.3 and release 1.7.6–1.7.10 | Ornithe Gen1 and Gen2, Fabric 0.19.3 and Quilt 0.31.0-beta.9, Java 8 | Ornithe | [Fresh installs and extended protection with restart on all 32 profiles](historical-fabric/README.md#ranged-ornithe-verification) |
| 1.7.6–1.7.10 | Legacy Fabric, Fabric 0.19.3, Java 8 | LegacyFabric | Functional, extended protection and fresh installs with restart |
| Beta 1.7.3 | Ornithe Gen2, Fabric 0.19.3, Java 8 | Ornithe-b1.7.3 | Functional, three clients and restart |
| Beta 1.7.3 | Ornithe Gen2 with [dedicated server mappings](historical-fabric/README.md#ornithe-gen2-beta-on-quilt), Quilt 0.30.2 and 0.31.0-beta.9, Java 8 | Ornithe-b1.7.3 | Functional with a dedicated classpath or an [extra Java 8 option](historical-fabric/README.md#existing-gen2-quilt-installation-on-java-8), three clients and restart. Stock mappings alone fail before mod loading |
| Beta 1.7.3 | Ornithe Gen1 server, Fabric 0.19.3 and Quilt 0.31.0-beta.9, Java 8 | OrnitheGen1-b1.7.3 | Functional on each, three clients and restart |
| Beta 1.7.3 | Babric upstream intermediary, Fabric 0.19.3, Java 8 | Babric-b1.7.3 | Functional, three clients and restart |
| 1.7.10 | CraftBukkit b3108jnks and Spigot 1649, Java 8 | Universal or Bukkit | Functional on each, two clients and restart |
| 1.7.10 | PaperSpigot ab9e48b, Java 8 | Bukkit | Functional, two clients, moving inventory and restart |
| 1.7.10 | Ornithe Gen2, Fabric 0.19.3 and Quilt 0.31.0-beta.9, Java 8 | Ornithe-1.7.10 | Functional on each, three clients and restart |
| 1.7.10 | Ornithe Gen1, Fabric 0.19.3 and Quilt 0.31.0-beta.9, Java 8 | OrnitheGen1-1.7.10 | Functional on each, three clients and restart |
| 1.7.10 | Legacy Fabric, Fabric 0.19.3, Java 8 | LegacyFabric-1.7.10 | Functional, three clients and restart |
| 1.7.10 | Forge 10.13.4.1614, Java 8 | Forge-1.7.10 | Functional, FML clients, custom machine and restart. [Experimental login component](forge-1.7.10-compat/README.md) for timing failures. [Opt-in vanilla and ViaFabricPlus logins](forge-1.7.10-compat/README.md#vanilla-clients-on-native-forge-1614) tested offline on a GP3D-only server |
| 1.7.10 | Crucible 5.4, Java 8 | Universal alone | Functional Bukkit tests, **failed** cross-claim machine isolation |
| 1.7.10 | Crucible 5.4, Java 8 | Universal or Bukkit, plus Crucible-1.7.10 | Functional, FML clients, custom machine and restart. Login timing failures reproduced without the [experimental login component](forge-1.7.10-compat/README.md) |
| 1.7.10 | Thermos 57 and 58 alpha, Java 8 | Universal | **Blocked** in stock SpecialSource before plugin enable |
| 1.7.10 | Thermos 57 and 58 alpha, Forge 1614, Java 8 | Thermos-1.7.10 plus Crucible-1.7.10 | Functional on each stock server with FML clients, machine guards and restart. Login timing failures reproduced without the [experimental login component](forge-1.7.10-compat/README.md) |
| 1.7.10 | Original Cauldron | No verified original distribution | Untested. A Cauldron banner on a fork is insufficient |

### Bedrock Edition

The experimental [Endstone wheel](endstone/README.md) uses a private Java claim engine. Endstone 0.11.18 with Bedrock Dedicated Server 1.26.71.1 passed [nine boots and twenty-five offline client connections](endstone/tests/bedrock/README.md) on Linux. The wheel passed 35 packaged tests. The server runs covered 24 gameplay checks, thirteen fire and fluid checks, fifteen automation checks and nine minecart checks. They included operator commands, subdivision tools, refunds, chest revocation, 3D boundaries, melee, pistons, TNT, private markers and kit cooldown. An authenticated player joined and created a claim on an earlier build. Authenticated multiplayer protection, add-on automation, waterlogged neighbors and sustained load remain unverified. Bedrock identities and release files stay separate from Java Edition.

**Bedrock automation.** A guest could place a hopper in a subdivision and take three diamonds from a protected parent chest. The [new checks](endstone/tests/bedrock/README.md#hopper-and-piston-tests) cover both placement orders, hopper and dropper orientation, piston movement and sticky piston retraction. The parent kept three diamonds through restart. A hopper entirely inside the room delivered three diamonds. The [boundary check](endstone/README.md#hopper-and-piston-protection) now also runs before saving new or changed 2D and 3D geometry. A hopper at Y=14 stopped a wall drawn by a player at Y=200. Turning the outlet away allowed the edit. A link added between preview and confirmation also stopped a scroll resize. The server checks loaded terrain up to 16,384 surface blocks, 8,192 occupied columns and 32,768 bounding columns. Larger edits can still split a connection and display a warning. For full-height plots each wall column now stops at the higher of the two terrain or machine tops across the boundary. On a 13×13 test plot this detected a hopper at Y=243 and an outside dispenser at Y=275 where the previous wheel skipped the edit check. Existing saves are not scanned on startup. There is no per-transfer event.

**Bedrock minecarts.** A guest who had lost trust took five more diamonds through an open cart. The [minecart test](endstone/tests/bedrock/README.md#minecart-inventories) now confirms container trust, revocation, closure and movement into a claim for both chest and hopper carts. Existing connections between a rail and the inventory above it or a hopper below it also receive a boundary check. A guest could place rail and retrieve three diamonds after the owner raised the ceiling to include the chest.

**Bedrock dispensers.** In the control, a guest placed a dispenser outside a claim and lit fire directly inside it. The new wheel checked the outlet during placement, piston movement and claim creation, even when it faced air. The guest kept the denied item and a second powered dispenser lit fire in wilderness. More distant effects and existing devices in uninspected areas remain unverified.

**Natural fire can still enter Bedrock claims by default.** The [ignition guard](endstone/README.md#fire-and-fluid-protection) checks build permission up to two blocks horizontally, two below and five above the target for flint and steel, fire charges and lava buckets. The former one-block check missed an ignition across an air gap. The tests also verified that cross-boundary water and blue ice could not convert protected lava into obsidian and basalt, with same-claim and wilderness controls. Endstone lacks a working burn event. A fire started farther away burned five of ten claimed wool blocks in the latest December 28 control run. Opting into `GriefPrevention.Endstone.DisableFireTick` stopped burning across the **entire server**, including wilderness. This option defaults to false. Two additional boots with cheats disabled confirmed the gamerule persists even after removing the option. To restore natural spread, disable the option and run `gamerule dofiretick true` in the console.

### 3D shaped subdivisions

Use `/3dssc`, `/3dshapedsubdivideclaims` or `/claim mode 3dshaped`. The first corner anchors a flat outline. Close it at the first column, then select a second height in the same world. A click below the anchor works in the same way as one above it. Both layers count. The footprint, including any cutouts, applies at each level. `/ssc` remains the ordinary 2D mode.

| Tested development builds | What the tests established |
| --- | --- |
| [Paper 26.4.1 build 91](legacy-tests/bukkit-regression/README.md#shaped-3d-subdivisions) | Two players verified an L-shaped volume, private markers, a ceiling change with `/sr`, access before and after restart, and separate permissions on a single layer directly above it. |
| [Fabric and Quilt 26.4.1, NeoForge 26.3.0.118](fabric-common/README.md#shaped-subdivisions) | Protocol clients checked the protected notch and both height limits, a scroll change to the ceiling and persisted container trust. [Nested subdivisions](legacy-tests/modern/README.md#nested-subdivisions) passed two-player tests with independent trust, sibling overlap checks, resizing, deletion and restart. |
| [Endstone 0.11.18 with BDS 1.26.71.1](endstone/tests/bedrock/README.md) | A scroll preview moved one wall. The guest gained access to the extra column only after confirmation. Cancellation, the notch, the original ceiling and saved trust were checked on the test server. |
| [Beta Bukkit](poseidon/README.md#shovel-modes) | Five builds checked downward closure on uneven terrain, the notch, height limits and saved edits. Losing scroll permission during preview cancelled the edit. A guest could build at the new ceiling only after the owner confirmed the scroll preview. On Beta, reselect the shovel after scrolling. |
| [Forge 1614](forge-1.7.10/README.md#shovel-and-investigation-tools) | Two FML clients checked outline closure, a ceiling preview, both cancel gestures, confirmation and revocation after restart. The owner then drew a second room downward and moved a wall. An open chest on the removed column closed only on confirmation. The guest could open the new room’s chest while the gap and notch stayed protected. |
| [Babric, Legacy Fabric and Ornithe](historical-fabric/README.md) | All ten profiles passed [shaped subdivision scroll resizing](historical-fabric/README.md#scroll-resize) across 20 boots. The guest checked the L-shaped notch and height limits after cancellation, confirmation and restart. |

On modern Fabric, Quilt and NeoForge, `GriefPrevention.Claims.AllowNestedSubClaims` controls **creation** and defaults to false. Turning it off preserves saved children and their protections. Six two-player runs recorded 111 chest checks across Fabric Loader 0.20.1 and standalone Quilt Loader 0.31.0-beta.9 on 26.4.1 and NeoForge 26.3.0.118. Each profile passed 16 first-level and 21 nested checks. Live runs reached two subdivision levels. Repository tests round-tripped 16 levels and rejected level 17.

Additional Babric, Legacy Fabric and StationAPI 2.0.0-alpha.6.5 runs checked private preview packets and restoration at Y 106 after cancelling. Beta clients must reselect the shovel after finishing an edit.

The tests used isolated protocol clients. They do not establish graphical rendering or release readiness. The earlier staged 20.0.0 JARs predate these changes.

### Protection checks

Each historical functional row includes creating, resizing, trusting, reopening after restart, revoking trust and deleting a claim. The host-specific suites use both positive and negative controls. The table distinguishes real network actions, direct game updates and injected events. See the linked test instructions for the exact checks.

| Suite | Geometry, use and visualization | Environmental and entity checks | Important remaining cases |
| --- | --- | --- | --- |
| [Beta Bukkit](poseidon/README.md) | Protocol 14, single and double chests, denied placement item counts, digging, distance and nearby inspections, private marker restoration, staff sessions, cross-world storage, powered ascent and descent, and redstone-switched junctions. Nested, shaped and 3D event checks | Powered piston and sticky pull, water, lava, buckets, blast, controlled rain, desert fire, snow and ice formation, thaw and meltwater, lightning, pig conversion, sword and bow hits, dispenser arrows and eggs, boat damage, Nether beds and offline UUID refusal | Natural storms and biome selection, authenticated logins, earlier Bukkit revisions |
| [Bukkit 1.7.10](bukkit-1.7.10/README.md) | Protocol 5, chest, extension, private marker packets, 3D and shaped subdivisions and nesting | Bukkit events for piston, fluid, explosion, fire, double chest, hopper, cow and PvP. Real melee, siege, pig conversion, lightning fire and stationary lava ignition | Full vanilla physics, other plugins, database migration |
| [Historical Fabric and Quilt](historical-fabric/README.md) | Protocol 14 or 5, chest, stick, 3D and shaped edges, real placement and mining, synthetic player checks | Twelve-block pushes, water, fire, lava ignition, lightning, pig conversion, blast, boats, arrows, eggs, snowballs, fireballs, PvP, 1.7.10 splash potions, dispensers, synchronous custom tile writes, retained stacks in chests, dispensers, furnaces and 1.7.10 hoppers, brewing stands and storage minecarts, mixed drops and 1.7.10 inventory helpers with double chests, carts and a custom tile | Custom effect implementations, private queues, items moved between inventories, raw storage edits and arbitrary mod inventories |
| [Native Forge](forge-1.7.10/README.md) | FML, chest and private marker, 3D and shaped events, custom machine, multi-place and fake-player events | Powered piston, bucket dispenser, water, deterministic fire spread, lava ignition, fireball impacts, lightning, pig conversion, blast, PvP, boats, direct hopper transfers, 3D floors, double chests, minecarts, retained chest items, cached fluid handlers, BuildCraft tanks and pipes, and mixed drops | Raw storage arrays, other retained items, off-thread actions, altered world methods |
| [Crucible and Thermos](bukkit-1.7.10/README.md#crucible-machine-test) | Bukkit suite plus fake players with generic and owner profiles, multi-placement and actual tile ticks | The companion guarded world and chunk writes, tile access, cached double inventories, retained chest items, overridden slots, carts, cached fluid handlers, and BuildCraft tanks and pipes. Bukkit blocked cross-claim pushes, pulls and loose-item pickup | Other inventories, private queues, automation networks and specific modpacks |

**Machine protection needs the right pair of files.** On [stock Thermos](bukkit-1.7.10/README.md#stock-thermos) the dedicated plugin adapts the normal Bukkit bytecode for its older remapper. Both Thermos and Crucible need the companion for the tested machines. Native Forge uses one standalone mod. A synthetic tile initially crossed the boundary through direct chunk methods and a cached chest. The shared guards now recheck those operations during the tick. Forge verified both inventories and both block states again after restart. No arbitrary modpack has been verified.

**BuildCraft 7.1.27.** The [tank fixture](forge-1.7.10/README.md#buildcraft-tank-tests) reproduced cross-boundary fills, drains and overflow on Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha. Native Forge also allowed gravity across the ceiling. All four updated hosts preserved physical tank contents and allowed local transfers before and after restart. These runs used the real mod without connected players. A separate two-player test with a synthetic Forge fluid handler verified that cached access followed claim changes. BuildCraft warns about Cauldron-derived servers. Modded client and full modpack tests remain open.

**Powered pipes.** The [BuildCraft 7.1.27 tests](forge-1.7.10/README.md#powered-transport-pipes) counted both endpoints, both pipes and any loose diamonds on native Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha. Each host passed 33 scenarios live and again after restart, for 264 observations. Permitted lines delivered their full contents. Blocked lines kept all items and fluid on the permitted side.

**Creating claims during transport.** On the previous builds, refreshing a newly blocked connection lost 10 of 100 mB of water. A full or missing source chest also caused two stacks of three diamonds to drop into the world. In the [retest](forge-1.7.10/README.md#changing-a-claim-during-transport) the wooden pipe kept all 100 mB. On all four hosts, both stacks stayed in the pipes for the first 120 ticks after restart. They returned to their source chests once the fixture freed a slot in one and replaced the other.

**Resizing or deleting claims during transport.** On all four hosts a neighboring block update left 100 mB stuck in a pipe after deleting the claim. GP3D now asks BuildCraft to refresh the affected connections after the boundary opens. On each host the fixture checked eight resized routes for 120 consecutive ticks. Deletion reopened four while the other four remained protected. The pipe fixtures ran without players. Testing with modded players and full modpacks remains open.

**Check existing hybrid configurations.** New 1.7.10 Forge/Bukkit configurations enable `GriefPrevention.Claims.HoppersRequireBuildTrust`. An explicit `false` survives upgrades and produces a warning. CraftBukkit and Spigot retain the old default of `false`. All six 1.7.10 Bukkit and hybrid servers passed the missing-key, persisted-value and explicit override checks. The hybrid fixtures caught an item crossing a 3D floor through loose-item pickup. The fix checks the block occupied by each item and collector. All three hybrids denied pickup through the floor and across a horizontal edge while allowing wilderness and same-claim controls. [Detailed checks](bukkit-1.7.10/README.md#hopper-configuration-and-coverage) distinguish world scans from direct transfers. Straight rails passed the separate moving cart checks below.

**Double chests across subdivisions.** On [Paper 26.4.1 build 91](legacy-tests/bukkit-regression/README.md#double-chests-across-a-subdivision), clicking the trusted side of a chest could reveal the other side. A hopper could also pull a diamond across that boundary with `HoppersRequireBuildTrust` enabled. The Bukkit build now checks both halves. The retest verified access, transfers and exact item counts before and after restart. Touching single chests kept their independent permissions.

**Cached inventories.** On 1.7.10, denying a slot write after a hopper consumed the incoming stack could lose the item. The historical loader and Forge paths now check both halves of a combined inventory before insertion. Native Forge and the companion also check retained cart and custom tile inventory methods. A fixture reproduced changes through cached stacks after a resize in hoppers, droppers, dispensers, furnaces, brewing stands, beacons and both storage minecart types. The fix preserved all eight live inventories on Forge 1614, Crucible 5.4 and Thermos 57 and 58. Seven persist on disk. The beacon payment slot was checked live only. The [Forge resize fixture](forge-1.7.10/README.md) also checks items read from and inserted into vanilla chests before a boundary change. The [historical loader fixtures](historical-fabric/README.md#machine-boundaries) reproduced two more edits through retained items on both Ornithe Fabric games. After a claim change a custom machine could reduce a stack of seven to five and recolor five white wool blocks. All 35 cases verified the original items stayed intact when access ended and that the authorized controls still changed. Raw storage, other inventory classes and references passed between machines need separate tests.

**Beta Bukkit.** Five builds completed the three-launch suite, including archived CraftBukkit b1092. Five incompatible builds returned the expected disconnect on protocols 14 and 17. See the [negative controls](poseidon/README.md#incompatible-craftbukkit-controls). A denied placement beside the claimed chest left the guest's item count intact. When a double chest straddled the boundary, the wilderness half opened a 54-slot window for the owner and a container-trusted guest. Revocation denied access again. Deletion restored access. The [open-window checks](poseidon/README.md) originally verified 32 forced closes and eight overflow pickups across four hosts. When the inventory was full, the three carried diamonds dropped. With one free space, one merged and two dropped. A second player picked up the exact overflow. UberBukkit logged its second-shutdown exception after saving, also seen without plugins. See the [Beta logs and limits](poseidon/README.md#reproduce-the-compatibility-tests).

**Lava, projectiles and piston reach.** On CraftBukkit and Crucible, six of twelve real stationary lava scenarios per host started unwanted fires. Lava ignition now follows the Bukkit fire spread settings. All 72 cases passed on the six 1.7.10 hosts. On [native Forge](forge-1.7.10/README.md#evidence-and-limits), the previous build suppressed wilderness ignition near a claim but allowed fireballs to light claimed blocks or destroy protected boats. All 48 new checks passed after switching to checks at the actual targets. The [historical loader fixture](historical-fabric/README.md#reproduce-the-checks) checks ignition at a rectangle, a 3D floor and ceiling, and a shaped notch. It checks paintings hit by eggs, snowballs and fireballs, the actual hatch location of thrown eggs, and a twelve-block piston push whose only claimed block is the empty destination.

**Native Forge splash potions.** An ownerless potion hitting a wilderness pig also poisoned, boosted and damaged a claimed pig across the boundary. The [Forge 1614 probe](forge-1.7.10/README.md) passed seven scenarios across two boots after checking each recipient and effect. Both pigs still received speed. The cases included real players, fake players, build and container trust, self hits, PvP at both positions, undead, a concave corner and a 3D ceiling. The hybrid companion delegates potions to its host. Mods that replace vanilla potion delivery remain unverified.

**Splash potions.** On 1.7.10 Ornithe Gen2 Fabric an ownerless splash affected a claimed pig and a wilderness pig with poison, jump boost and instant harm. The [1.7.10 handler](historical-fabric/src/release/java/com/griefprevention/historical/mixin/PotionMixin.java) now checks each recipient and effect. Across 44 boots, 264 checks exercised mixed effects, access changes, reversed healing for undead, self hits, PvP at both endpoints, a 3D ceiling and a shaped boundary. Custom potion implementations remain unverified.

**Lightning and rain.** A bolt can reach across the claim boundary. All five [Beta Bukkit hosts](poseidon/README.md) checked pig conversions, initial ignition, later flashes and fire under a roof in rain. Exposed fire went out and exposed netherrack could not spread fire in rain. Controlled tundra and desert checks exercised the host chunk tick. Snow and ice formed and thawed. Meltwater crossed the wilderness control and stopped at the claim boundary. [Native Forge](forge-1.7.10/README.md) checked direct and offset ignitions, later flashes and pig conversions with server-generated bolts. [Historical Fabric and Quilt](historical-fabric/README.md) checked the bolt constructor, sparks in both directions and later ticks across 28 configurations on both games. In every suite, unclaimed targets supplied positive controls. These checks do not cover randomly generated storms or custom weather mods.

On Bukkit 1.7.10 and the three hybrids, lightning directly above a pen or two blocks away used to convert a claimed pig on CraftBukkit and Crucible. Across the six hosts 12 protected pigs survived, 12 wilderness pigs converted, and 12 conversions succeeded with `ProtectCreatures` disabled. CraftBukkit and Crucible also allowed a spark from a wilderness bolt to ignite a claimed block. All six hosts now cancel that spark and preserve the wilderness ignition and later flash controls. The new listener loads only on 1.7.10.

**Revoking inherited trust.** A manager cannot use `/untrust` to demote another manager through a parent or a subdivision. The Bukkit implementation checks the affected claims before and after the permission event and keeps the public `Claim.isManager` query unchanged. Shared legacy and modern mod tests cover peer protection. On the modern mod adapters, an owner's local revocation persists when the parent or public would otherwise restore access. Two-player protection checks passed on Fabric 26.4.1 and NeoForge 26.3.

**Access changes while a menu is open.** On the Bukkit 1.7.10 control build, a guest took three diamonds with trust and another five after revocation. The same two-click sequence now leaves three with the guest and five in the chest on CraftBukkit, Spigot, Crucible and both Thermos builds. The Bukkit plugin rechecks clicks and drags when theft protection is enabled. Native Forge checks both backing inventories, closes a disallowed window and rejects the old window ID after revocation or a new claim. Historical loader tests held a stack on the cursor during revocation. All 28 historical loader configurations verified both inventories and an empty cursor after the forced close.

**Moving storage.** On Beta Bukkit a guest could take items after a storage cart moved into a claim. The movement event closes an unauthorized menu on a rail crossing. Each click now checks the cart’s world, reach and availability. Cross-world viewer teleports close storage menus. On Poseidon V1 and UberBukkit, the host closes the menu before the plugin receives the teleport event, even if another listener cancels the teleport. In the Nether transfer check the five diamonds on the cursor dropped at the departure point and another player could pick them up. On the other three Beta builds they returned to the viewer. On all five builds the powered slope and switched junction tests accounted for all 15 diamonds at each of 35 landings, including after trust revocation and stale clicks. All 28 historical loader configurations checked direct cart movement, a stale click and the cursor.

On [Bukkit 1.7.10](bukkit-1.7.10/README.md), an in-combat guest could take the final seven diamonds from a hopper cart on CraftBukkit and Crucible with theft protection off and PvP container access disabled. The plugin now applies the same combat and siege rules to chest and hopper carts. Two more cases on CraftBukkit and Crucible let a player keep using an open double chest after combat began and a wilderness chest after joining a siege. The fixes recheck the same restrictions on each transfer. Across CraftBukkit, Spigot, PaperSpigot, Crucible and both Thermos builds, six protected melee requests did no damage and 18 wilderness hits reduced health and tagged both players. Of 120 shift-clicks, 72 were denied and 48 succeeded. All six sieges ended with the attacker disconnecting, a victory announcement and restored access. Other siege outcomes and custom inventories need testing. [Forge and the three hybrids](forge-1.7.10/README.md) separately tested 24 moving hopper carts for automated pickups at horizontal edges and extraction across a 3D floor.

**Machine-triggered chunk loads.** The [historical restart tests](historical-fabric/README.md#reproduce-the-checks) reproduced lost chest contents on Babric, Babric with StationAPI and Legacy Fabric. All twelve profiles subsequently preserved the 13 diamond blocks across 24 starts. The 1.7.10 runs also checked the saved timer. [Native Forge](forge-1.7.10/README.md#what-runs-on-forge) restored the saved chest and timer while keeping the initiating machine subject to claim rules. A direct request to queue an update in another claim failed as intended on Forge 1614, Crucible 5.4 and both Thermos builds.

**Delayed machine updates.** A custom block scheduled by a machine previously ran after the original protection check ended. Its callback could change a protected block and extract an item. [Historical loaders](historical-fabric/README.md#machine-boundaries), [Forge](forge-1.7.10/README.md), Crucible and Thermos now check custom block scheduling and dispatch. All verified allowed and denied callbacks and the resulting state after restart.

Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha also tested two machines while the claim shrank, then expanded and changed owners. Both pending ticks survived shutdown. The callbacks used the new boundary after startup, reversing which machine could replace the stone and take one diamond. Native Forge used player commands. The hybrids used the Bukkit datastore. The [historical Fabric and Quilt tests](historical-fabric/README.md#machine-boundaries) also passed after boundary and owner changes, with 48 callbacks each running once across twelve configurations. Release 1.7.10 persisted pending ticks. The Beta fixture explicitly requeued them because the game does not save that queue. Private mod schedulers remain unverified.

**Random block updates.** A custom block could replace stone and take an item from a cached chest across a claim boundary when the game selected it for a random tick. Both operations now check the source of the update. The [historical loader matrix](historical-fabric/README.md#reproduce-the-checks) passed 16 configurations and a delayed-login repeat, totaling 34 boots, 119 offline logins, 68 random-tick outcomes and 68 queued callbacks. Minecraft 1.7.10 can independently replay a saved tick at a chunk edge. See the [tick persistence control](historical-fabric/README.md#reproduce-the-checks). [Forge 1614](forge-1.7.10/README.md) and the [Crucible and Thermos companion](bukkit-1.7.10/README.md#crucible-machine-test) also reproduced the issue. The new hooks denied cross-claim changes in both directions and allowed same-side controls on all four hosts. Five two-boot runs included Forge with and without the optional login companion. Stone and both diamonds remained across the boundary after ownership transfer and restart. The local machine replaced stone with gold and took one diamond. Separate wildlife lightning and minecart movement checks passed after unchanged retries and remain intermittent.

**1.7.10 login timing.** A tick could discard an incoming connection before Netty assigned its channel. [Ornithe and Legacy Fabric](historical-fabric/README.md#1710-connection-timing) now register it at the end of activation. Seven profiles passed 49 delayed player logins and 14 status queries across two boots each. [Crucible and Thermos](bukkit-1.7.10/README.md#hybrid-login-timing) reproduced the timeout without GP3D. Forge 1614 and all three hybrids still lost delayed connections with only the original FML handshake workaround. A separate per-server queue now hands active TCP connections to the server tick. The experimental component passed both forced timings around the pending-set copy on all three hybrids. The protection JARs do not install it.

**Historical inventory coverage.** Babric and Legacy Fabric also let a machine change previously acquired items in a dispenser or furnace after a claim changed. Hoppers and brewing stands were affected on 1.7.10. The [expanded machine tests](historical-fabric/README.md#machine-boundaries) include chest controls, both Ornithe generations on Fabric and Quilt and selected API combinations. After adding 1.7.10 chest and hopper minecarts, 228 protected inventories and 228 controls matched their expected counts and wool colors across 18 configurations, both live and after restart. Each pass included 80 parked carts affected by boundary edits and 80 carts on level rails. The [moving carts](historical-fabric/src/fixtureRelease/java/com/griefprevention/fixture/RailMachine.java) crossed the claim in both directions or stayed entirely inside a single area. An independent read of each save confirmed all 160 carts after both shutdowns. Slopes, portals and Beta carts remain open.

**Split chests on historical loaders.** Across 12 profiles and 24 boots, players could open a double chest spanning wilderness and a claim once the owner granted container trust. Claim creation and later revocation closed the open window. The test accounted for all eight items across two transfers of three and five. Automation still requires matching claims. Adjacent normal and trapped chests remained independent on 1.7.10.

**Bukkit 1.7.10 retest.** The 20.0.0 split (SHA-256 prefix `a3a3c068c863`) passed two-player interaction and restart on CraftBukkit b3108 and PaperSpigot ab9e48b. Both exercised fire across subdivision boundaries and moving inventories. During the combat denial the cart kept its seven diamonds and the player kept eight. The unprotected control transferred all seven.

**Beta Bukkit retest.** The [Poseidon plugin](poseidon/README.md) (`f44201c7029d` SHA-256 prefix) passed 15 isolated boots across CraftBukkit 26bd45c2, CraftBukkit b1092, Poseidon V1, Poseidon V2 and UberBukkit. All five hosts sent the owner 12 stick markers and sent none to the observer. The fire test preserved the protected shelf while the wilderness control burned. After restart, clients checked the 3D and L-shaped previews. The `/sr` checks covered restoring the held stack after a consumed click and dropping a cursor stack without losing items. Stock Beta clients still require the player to reselect the shovel slot. A third boot on each host rejected an incompatible identity configuration without replacing the saved name-mode marker.

**Native Forge 1614 retest.** The 20.0.0 development build passed the [two-player automation suite](forge-1.7.10/README.md) without the login companion. Saved outcomes survived both claim edits and restart. A separate [opt-in vanilla run](forge-1.7.10-compat/README.md#vanilla-clients-on-native-forge-1614) checked whitelist and player limits, then joined a vanilla client alongside a delayed FML client in 5.14 and 5.17 seconds across two boots. The server preserved trust and kit cooldown, applied revocation and refused a vanilla join after the extra test mod was installed. FML could still join. These were local protocol clients. ViaFabricPlus and authenticated modpacks need independent verification.

**Overlapping Forge handshakes.** Two simultaneous registry acknowledgements caused an FML decoder failure on clean Forge 1614, Crucible 5.4 and Thermos 57 and 58 alpha. On each host, a [separate experimental login companion](forge-1.7.10-compat/README.md) passed ten synchronized pairs, five parallel starts and three interrupted pairs with reconnection while delaying every activation by 150 ms. The gameplay and restart suites passed with and without it. These tests used minimal protocol clients. Full Forge clients and modpacks remain unverified.

**Optional APIs change the result.** Legacy Fabric API 1.13.5 and OSL 0.28.0 passed the respective 1.7.10 Fabric suites. On Gen1, OSL 0.16.3 for 1.7.10 and OSL 0.16.3-server for Beta passed on Fabric and Quilt. The runner checks individual OSL modules because the wrong distribution could initialize only the parent and Core. Gen1 Beta used strict protocol 14. Gen2 Beta OSL 0.28.0 on Fabric needed a client that reads packet 250. OSL 0.18.0 worked with strict protocol 14 on Fabric. On Quilt, first-login class loading can fail with OSL 0.18.0. With [Quilt’s local networking JAR option](historical-fabric/README.md#beta-quilt-and-osl-networking) both loaders passed delayed and ordinary logins, gameplay and restart. StationAPI 2.0.0-alpha.6.5 passed both loopback clients and restart using the server fixture’s packet registry. The standalone vanilla protocol decoder still fails on packet 254. On Ornithe 1.7.10 Fabric, Legacy Fabric API 1.18.3 passed alongside OSL 0.28.0 or 0.19.3. Permissions module warnings remain. Gen2 OSL 0.28.0 failed on Quilt and in combination with API 1.19.0 or 1.25.0 on Fabric, including without GP3D. On Gen2 1.7.10 the original OSL 0.18.0 bundle threw during Quilt shutdown. Supplying Lifecycle Events 0.6.1 separately fixed this case on Fabric and Quilt, with and without Legacy Fabric API 1.17.1. The runner checks the loaded module version and rejects shutdown errors even with exit code zero. The stock Gen2 Beta profile still fails mapping lookup without GP3D on Quilt 0.30.2 and 0.31.0-beta.9. [Exact API combinations and reproduction steps](historical-fabric/README.md#optional-api-probes).

**Legacy Fabric permission checks.** Four command and sign warnings occurred with Legacy Fabric API 1.13.5 alone. The [player permission tests](historical-fabric/README.md#legacy-fabric-player-permissions) verified operator and ordinary player decisions through restart and immediate revocation after de-op. The absent handlers and third-party permission providers remain unverified.

**Shovel and protection checks.** Ten base profiles plus Babric with StationAPI 2.0.0-alpha.6.5 and Legacy Fabric with API 1.13.5 completed 24 boots and 84 offline client logins. Each of the six 1.7.10 configurations checked styled chat packets, non-owner denial and container access inside, beside and above subdivisions. The matrix uses one-block minimums in its fixtures. Separate [fresh-install checks](historical-fabric/README.md#shovel-modes-and-size-limits) covered default sizes and saved 2D and 3D subdivisions on Babric and Legacy Fabric. These results do not establish full protection for a modpack.

**Earlier historical loader checks.** All 28 gameplay profiles, seven delayed activation cases and four [Gen2 Quilt mapping option](historical-fabric/README.md#existing-gen2-quilt-installation-on-java-8) cases passed gameplay and restart. The 78 boots used matching fixture and mod hashes. The 1.7.10 fixture moved its requested disconnect to the end of the network tick after an OSL run logged a closed channel during staff logout. All 154 player sessions then recorded a disconnect reason and departure. Abrupt shutdown and modpack behavior remain open.

## Modern regressions and Quilt

The public Bukkit, Spigot, Paper, Purpur, Folia, Fabric and NeoForge ranges are unchanged. [The universal build](fabric-universal.gradle.kts) lists every release, loader, API version, JDK and adapter. The local run passed **50 Fabric and 22 NeoForge** dedicated-server boot and runtime linkage checks, spanning Fabric 1.14–26.4.1 and NeoForge 1.20.2–1.21.11 plus 26.1.2–26.4.1. The tests verify the selected adapter, Mixin targets, classes and a GP3D status response. The linkage suite checks member references that startup alone may never execute.

The [86 recorded client runs](legacy-tests/modern/results.csv) include all 50 Fabric and 22 NeoForge versions plus twelve Quilt combinations using Universal and two using the dedicated adapter. Each connected to a dedicated server, created a claim, restarted and verified the balance. The runs used incremental builds on this branch. Early Universal JARs differ in Bukkit compatibility code and source line numbers. Quilt has no separate static linkage pass. As an additional negative check, NeoForge 26.1 and 26.1.1 betas rejected the JAR at dependency resolution, as required by the existing range.

[Spigot 1.8.8 and Paper 1.21.11 build 133](legacy-tests/bukkit-regression/README.md), [Purpur 1.21.11 build 2568](https://api.purpurmc.org/v2/purpur/1.21.11/2568) and [Folia 1.21.11 build 14](https://fill.papermc.io/v3/projects/folia/versions/1.21.11/builds/14) passed two-client checks for chest and precise armor stand interactions, trust tiers, persisted equipment, revocation, resizing, stick inspection and abandonment. [Folia region checks](legacy-tests/bukkit-regression/README.md#folia-region-changes) confirmed nine paired observations in separate regions and nine in the same region, including trust changes, reconnection and a restart. [Concurrent Folia checks](legacy-tests/bukkit-regression/README.md#concurrent-folia-claims) also verified separate-thread creation, trust changes, deletion and a race over one shared block column. The same winner retained exclusive chest access after restart. [Concurrent trust changes on one claim](legacy-tests/bukkit-regression/README.md#concurrent-trust-changes-on-one-claim) exposed a race where a revoked manager could finish granting themselves container trust. The fix rechecks authority after addon events before saving. Two independent grants succeeded, the revoked manager's pending grant failed and the chest stayed protected after restart. The four standard runs also verified stack counts after a shift-click in a chest left open through revocation. The Folia region and concurrency suites also passed on the rebuilt Bukkit candidate. Paper 26.4.1 build 91 also passed the shaped volume test. Those runs used the earlier split Bukkit build (`85f16d6aae38` SHA-256 prefix). The December 27 build (`a3a3c068c863`) passed the two-player restart checks on PaperSpigot 1.7.10 and the four standard hosts above, plus the Paper 26.4.1 volume and double chest tests.

[Concurrent resizes on Folia](legacy-tests/bukkit-regression/README.md#concurrent-resizes-on-one-claim) reproduced a second race. A staff resize could overwrite an owner's successful extension. With the fix, the outdated proposal failed and the guest could open only the control chest at X 2151. The chest at X 2149 stayed protected through restart and became accessible after abandonment. Concurrent polygon edits on a running server and changes to external addon permissions during a command remain unverified.

**Vertical piston and fluid movement.** On the previous build, pistons could push down and pull up through a 3D ceiling. Falling water and lava could enter from wilderness or another owner's claim. The [1.7.10 probe](bukkit-1.7.10/README.md#vertical-movement) reproduced eight failures on CraftBukkit. The corrected JARs passed all 816 live checks across two boots each on CraftBukkit, Spigot, PaperSpigot, Crucible and Thermos 57 and 58. The 528 additional default and precise piston cases included empty heads, 96 item drops and 48 warnings to owners. A separate Thermos 57 storage cart reversed direction once. The identical rerun passed and the cause remains open. [Paper 26.4.1 build 91](legacy-tests/bukkit-regression/README.md#paper-2641) also passed piston and water tests in `EVERYWHERE_SIMPLE` and `EVERYWHERE` before and after restart.

The [1.7.10 boundary probe](bukkit-1.7.10/README.md) reproduced a flat subdivision masking the parent during environmental checks. CraftBukkit b3108jnks, Spigot 1649 and PaperSpigot ab9e48b passed the fix before and after restart. Five cached selections returned the correct layer for fractional Y positions and nested interactions. Injected fire spread events denied entry from outside, permitted spread inside the same claim when enabled and denied it when disabled. This isolates the Bukkit event path. It does not simulate every natural fire tick.

[Crucible 5.4 and Thermos 57 and 58](bukkit-1.7.10/README.md#crucible-machine-test) passed the same boundary probes before and after restart with the Crucible Forge companion. Crucible used the split Bukkit build. Both Thermos hosts used the dedicated Thermos plugin. On each host the test machine could read and write the control inventory and could do neither to the protected inventory. These runs used FML clients without the optional login companion. Login timing, third-party automation and original Cauldron remain separate concerns.

The [Bukkit addon and shovel checks](legacy-tests/bukkit-regression/README.md#addon-and-shovel-regressions) covered command aliases, event cancellation and claim data access by a Java 8 addon compiled against 19.3.9. The new Bukkit JAR retained all 2,901 public and protected members checked from that release. A Java 8 caller compiled against 19.3.6 also matched all 165,588 scroll observations. Bare `/claim` now respects `griefprevention.createclaims` alongside the named and standalone routes. This passed on Paper 1.21.11 and the six 1.7.10 Bukkit and hybrid hosts above.

The accompanying GPExpansion fix limits snapshot commands and suggestions to owned claims and subdivisions. Global access requires both `griefprevention.restoresnapshot` and `griefprevention.admin`. The Paper rental reset checks verified 46,464 blocks and four exterior controls on expiry, eviction and restart.

The latest regression run passed 1,787 Java tests across the selected suites. These covered Bukkit (634), core (298), shared legacy (93), Poseidon (42) and four Fabric and NeoForge modules (180 each). GPExpansion and [GPFlags 5.14 source](https://github.com/akdukaan/GPFlags/tree/a8e4f98e9ec0d4b1ee88493ddf918fbbc25bcec0) compiled against the Bukkit API. GPFlags uses Java 11’s `String.isBlank()`. The GPExpansion check uses a Java 25 compiler for its Paper 26.1.2 dependency and keeps the Java 21 target. Both addon checks passed with Gradle running on JDK 21. Supply `-PgpFlagsRepo=/path/to/GPFlags` and `-PgpExpansionRepo=/path/to/GPExpansion` to enable both optional checks outside the default checkout layout.

The [Quilt server installer](https://quiltmc.org/en/install/server/) ran the existing Universal JAR with the matching Fabric API through 26.3. The last row covers the separate experimental build.

| Minecraft | Quilt Loader | Evidence |
| --- | --- | --- |
| 1.14.4, 1.15.2, 1.16.5, 1.17.1, 1.18.2, 1.19.4 | 0.30.2 | Functional, vanilla protocol client created a claim and verified its balance after restart. Use a separate installer JVM for the Java 8 servers |
| 1.20.1, 1.21.1, 1.21.11, 26.1, 26.2, 26.3 | 0.30.2 | Functional, vanilla protocol client created a claim, reconnected after restart and verified its balance |
| 26.4 | 0.31.0-beta.9 | Universal blocked. Fabric API 0.169.3 requires Fabric Loader 0.20.0 or later, Quilt reported 0.19.5 |
| 26.4.1 | 0.30.2 and 0.31.0-beta.9 | Universal blocked at the same dependency check with Fabric API 0.170.1 |
| 26.4 and 26.4.1 | 0.31.0-beta.9 | [Standalone Quilt adapter](quilt-26.4/README.md) without Fabric API. Both versions loaded 143 classes and 57 Mixin targets, then passed two-client protection and restart checks |

The tested 26.4 loader profile for Quilt 0.30.2 was unavailable from the installer. Other Quilt versions remain unverified. Even the individual API modules examined for 26.4.1 require Fabric Loader 0.20.0. No loader or dependency metadata was overridden.

The [two-player test](legacy-tests/modern/README.md#two-player-protection) passed on Fabric and NeoForge 26.2, 26.3, 26.4 and 26.4.1, and Quilt 26.2 through 26.4.1 with the artifacts listed above. Across twelve combinations, clients attempted 96 chest interactions and 72 torch breaks. Each run checked container trust versus build trust, revocation, the 879-block balance after restart and the full 1,000-block refund after abandonment. All six 26.4 and 26.4.1 combinations also verified cow damage and armor stand equipment against the required trust tiers. The remaining versions have the narrower single-client claim and restart test.

The [expanded two-player suite](legacy-tests/modern/README.md#two-player-protection) powered pistons, released water and detonated TNT at a claim edge before and after restart. It repeated the water and TNT controls after abandonment. Successful sessions covered Fabric, NeoForge and Quilt on 26.2, 26.3, 26.4 and 26.4.1. Those sessions include different builds. The tests distinguish claim protection from the global surface-explosion setting.

**Opening a double chest.** On Fabric and Quilt 26.4.1 and NeoForge 26.3.0.118, a guest with trust on only one side could see both inventories. Existing checks blocked the attempted shift-click. The [two-player retest](legacy-tests/modern/README.md#double-chests-across-a-subdivision) now requires the window to stay closed, empty-handed and while holding a block. It also checks touching single chests, a fully authorized double chest, revocation mid-window, exact item counts and hopper transfers in both directions with `HoppersRequireBuildTrust` enabled.

**Open chests on modded servers.** The Fabric 26.4.1 control let a guest take the second stack after the owner claimed the open chest. The shared click check now examines the menu’s backing block inventories and closes the window on denial. In 13 two-client runs, the guest took three diamonds before each access change and the other five stayed in the chest. The test covered creation before restart and revocation after restart on Fabric and Quilt 26.2–26.4.1, NeoForge 26.2 and 26.3, and three NeoForge beta builds with the separate companion. All 72 modern Fabric and NeoForge versions also passed linkage and separate dedicated-server boot checks with the rebuilt Universal JAR. The boot checks used no login companion. [Separate pre-1.17 transaction checks](legacy-tests/modern/README.md#pre-117-chest-transactions) passed on four Fabric and two Quilt versions.

**Modern moving inventories.** The [protection suite](legacy-tests/modern/README.md#moving-inventories-and-pickup-results) now verifies loose drops at hopper and hopper cart boundaries on 13 profiles. Seven 26.4.x profiles also checked storage minecarts rolling into a claim while open. `Claims.HoppersRequireBuildTrust` remains off by default on these loaders. The suite exercises it enabled and has a separate permissive control. All 72 linkage and startup checks passed with the mod changes. NeoForge 1.21.2 timed out once while exiting after saving. Three individual repeats completed normally.

**Returning visitors.** The [standalone NeoForge experiment](neoforge-26.4-compat/README.md#reconnecting-visitors) passed 744 logins across 12 boots on three exact 26.4.x builds with diagnostics enabled and disabled. The tests denied access after 24 offline revocations. The ordinary control failed on each of those builds and passed on 26.3. This experiment remains outside the release set.

**Simultaneous gameplay and login checks.** The ordinary GP3D server failed on NeoForge 26.4.0.4-beta, 26.4.0.34-beta and 26.4.1.5-beta with a missing or duplicate vanilla filter. A [separate experimental companion](neoforge-26.4-compat/README.md) completed 372 logins and departures across six boots, keeping two gameplay clients connected during login bursts. Short empty-server controls passed this time, but earlier runs reproduced the intermittent failure without GP3D.

**NeoForge companion retest.** The split NeoForge JAR (`c537b15302cc`) with the separate experimental LoginCompat JAR (`28f67bb81cbf`) passed nested subdivision and restart checks on 26.4.0.4-beta and 26.4.1.5-beta. The latter also passed two boots with two concurrent pairs and six reconnecting pairs per boot, 28 joins and departures in total. The owner revoked trust while the visitor was offline on each boot. These tests required the companion, which stays separate from all distribution JARs.

**NeoForge 26.4.x remains on release hold.** The unmodified JAR reproduced duplicate `neoforge:vanilla_filter` handlers on 26.4.0.4-beta, 26.4.0.34-beta and 26.4.1.5-beta through 26.4.1.7-beta. Empty servers also failed on the first three builds. Neither Java NIO nor disabling compression reliably resolved it. See the [original controls](legacy-tests/modern/README.md#neoforge-login-control).

The [December 27 development split](neoforge-26.4-compat/README.md#december-27-development-build) serializes filter registration per vanilla connection only on those five game and loader pairs. Install the split alone. All five passed protection and restart under concurrent logins with and without diagnostics, totaling 1,240 verified joins and departures. Each also passed the shaped subdivision tests. The filter remained off during a boot-only check on 26.4.0.33-beta. The same split passed client and restart tests on all 20 earlier NeoForge versions through 26.3. Universal remains the unmodified linkage reference.

The [previous reconnect runs](neoforge-26.4-compat/README.md#sustained-reconnects-and-inventory-transfers) logged 2,672 movement warnings. The loopback client acknowledged spawn before the server established its initial position. Waiting for the first health update and the initial teleport fixed the test client. Restoring the early reply reproduced the warning. Removing the movement packet failed the destination check. Both server movement checks and logging remain enabled.

[Returning players](legacy-tests/modern/README.md#returning-players-and-trust-changes) on 26.4 and 26.4.1 took short steps on level ground. The server confirmed both endpoints before testing container access. Each trust swap accounted for all eight diamonds across two offline visitors. The 15 repeat runs used 30 isolated server starts.

| Loader | Joins and matching departures | Verified steps | Offline trust swaps | Movement warnings |
| --- | ---: | ---: | ---: | ---: |
| Fabric 0.20.1 | 976 | 192 | 32 | 0 |
| Quilt 0.31.0-beta.9 | 976 | 192 | 32 | 0 |
| NeoForge, five beta builds | 3,268 | 648 | 108 | 0 |

The [December 28 retest](neoforge-26.4-compat/README.md#december-28-retest) used the current split with and without a separate optional payload mod. It verified 1,240 additional joins and departures, 300 payload exchanges and 40 offline trust swaps across the five builds. A separate [native-client run](neoforge-26.4-compat/README.md#native-neoforge-clients) recorded 22 native and 16 protocol client sessions with matching departures across 16 starts. On each build a native owner created a claim and changed chest access for a vanilla guest. The guest remained denied after restart. On 26.4.1.7-beta two unmodified native clients and a vanilla guest also joined a server running GP3D alone. Authenticated sessions, third-party modpacks, more complex movement and larger native populations remain open. Keep NeoForge 26.4 and 26.4.1 on hold.

The [third-party NeoForge tests](neoforge-26.4-compat/README.md#third-party-mod-checks) added 17 isolated starts with 21 native and 17 protocol sessions. All-in-One VeinMiner & TreeFelle 1.2.0 respected claim boundaries on 26.4.1.5 through 26.4.1.7, including revocation and restart. Nineteen ore pairs covered the mod and an unmodded control. Two Swinging Lanterns combinations failed before play. These results leave both versions on hold.

## Architecture decisions

* **Core.** `gp3d-core` already provides Java 8 snapshots, shape validation, chunk indexing, subdivision placement, claim extensions, trust levels, budget and accrual rules, fluid flow and YAML codecs. The former package-private Fabric flat-file store now lives here as [ClaimFileStore](../gp3d-core/src/main/java/com/griefprevention/persistence/ClaimFileStore.java), with a logging callback instead of Log4j. It validates the graph, preserves unknown fields, backs up migrations and promotes staged claim trees. Grant and revoke operations moved into the immutable trust snapshot. A future platform can reuse this layer without a Minecraft runtime.
* **Bukkit.** Preserve the public plugin, mutable Claim API, addon contracts, database and file backends. Java 8 still works on 1.7.10 with a Guava fallback, guarded enum and event lookups, legacy piston handling and numeric client block changes. Beta has different event dispatch, player identity, packets and height. Its separate adapter targets the old event API so modern builds never load Beta classes.
* **Modern mod loaders.** Fabric and NeoForge share Mojang-mapped logic in `fabric-common`. The bootstrap selects a versioned adapter. Existing remapping and weaving cover older releases within those ranges. This arrangement depends on newer server APIs and world concepts.
* **Historical adapters.** [LegacyClaims](legacy-common/src/main/java/com/griefprevention/legacy/LegacyClaims.java) handles edits, commands, trust inheritance, accounts and protection decisions independently of the loader. The adapters own only sessions, world keys, packet formats, permissions and game hooks. The [historical build](historical-fabric/build.gradle.kts) uses Feather source names, Calamus intermediary and Tiny Remapper with Mixin processing. Routing through original names yields separate Babric, Legacy Fabric and Gen1 artifacts without parallel implementations. [Toolchain research](historical-fabric/README.md#architecture-and-toolchain) covers Ploceus, StationAPI, OSL and Legacy Fabric API.
* **Forge and hybrids.** Forge 1614 needs SRG names and LaunchWrapper. Event hooks cover ordinary gameplay. A small transformer handles missing operations. Native Forge and the Crucible companion share block event, chunk and tile checks. The companion consults the already-running Bukkit datastore. Neither its transformer nor any historical module is bundled in Universal.

## Commands and data

Beta Bukkit, the historical Fabric and Quilt adapters, and native Forge now share [Paper-style command names](legacy-common/src/main/java/com/griefprevention/legacy/LegacyCommands.java). The experimental `/gp3d` command has been removed. For its former `show` action, use `/claim show`. The table covers the legacy feature set. Ordinary Bukkit 1.7.10, Crucible and Thermos keep their existing commands and data paths.

Enable [player-owned 3D claims](../README.md#player-owned-3d-main-claims) with `GriefPrevention.Claims.Allow3DClaims` (default false). The default minimum is five blocks per axis. A 5×5×5 claim costs 25 claim blocks by default or 125 with `GriefPrevention.Claims.Use2DClaimBlockCostFor3DClaims` set to `false`. This pricing also applies to existing claims on restart and to the older personal `/claim 3d` shortcut.

| Command | Effect |
| --- | --- |
| `/claim help` | Show the available claim, editing and trust commands |
| `/claim [radius]`, `/claim create [radius]`, `/create [radius]` | Center a square on the player. Ordinary claims default to 10×10. A specified radius gives a side of `2 × radius + 1`, subject to minimum size checks |
| `/claim create <width> <length> [height]` | Create a centered player rectangle. With height, the floor is at the player's feet and height counts upward |
| `/claim mode basic3d`, `/3dc`, `/3dclaims`, `/3dbasicclaims`, `/basicclaims3d` | Select two opposite corners of a personal 3D main claim or move one of its corners |
| `/aclaim create [radius]` | Create an administrative claim with staff permission |
| `/claim 3d <radius> <height>`, `/claim sub <radius> [height]` | Start a volume at the current Y or create a subdivision. Subdivisions can nest |
| `/claim shape <x,z> ...`, `/claim subshape <x,z> ...` | Give 4–64 absolute orthogonal corners enclosing the player. The outline closes automatically |
| `/extendclaim <amount>`, `/claim expand <amount>` | Move the boundary you face. Negative amounts shrink the claim |
| `/claim resize <radius> [height]`, `/claim extend <direction> <amount>` | Resize a rectangle or move a specific face. A shaped claim extends the selected horizontal segment |
| `/mergeclaims <x> <z>`, `/claim merge <x> <z>` | Use the adjacent claim’s coordinates from `/claimslist`. Ownership, settings and trust must match. The older single-ID form still works. |
| `/abandonclaim`, `/claim abandon` | Remove the current claim. Delete children before their parent |
| `/trust <name>`, `/accesstrust <name>`, `/containertrust <name>`, `/managetrust <name>` | Grant build, access, container or management trust to an exactly named online player. `/claim trust <name> [type]` also works |
| `/untrust <name-or-UUID>`, `/claim untrust <name-or-UUID>` | Revoke trust using an online name or an offline UUID |
| `/trustlist`, `/claim trustlist` | Show direct and inherited grants to the owner or a manager, with Paper’s colored rows and legend |
| `/restrictsubclaim`, `/claim restrictsubclaim` | Toggle first-level parent trust inheritance. Nested subdivisions start restricted |
| `/claimpvp [on\|off]`, `/claim pvp [on\|off]` | Set local PvP or toggle it by omitting the setting |
| `/claimslist`, `/claim list`, `/claim blocks` | List your top-level claims and balance or check only your remaining claim blocks |
| `/claim show` | Inspect the claim at your feet. Right-click with a stick to inspect a targeted block |

On [Beta Bukkit](poseidon/README.md#shovel-modes), [native Forge 1.7.10](forge-1.7.10/README.md#shovel-and-investigation-tools) and [Babric, Legacy Fabric and Ornithe](historical-fabric/README.md#shovel-modes-and-size-limits), `/subdivideclaim` or `/sc` starts a 2D subdivision, `/3dsc` starts a 3D subdivision and `/bc` restores basic mode. Use `/shapedclaim` or `/ssc` for shaped outlines and `/3dssc` for shaped subdivisions with a selected height. On these historical loaders, [`/sr`](historical-fabric/README.md#scroll-resize) edits shaped subdivisions only. The default minimum width and area are 5 and 100 for ordinary player claims, 1 and 25 for shaped claims. Existing small claims keep their saved boundaries.

### Staff commands

These commands run in game. The historical mod loaders and native Forge use the server's operator list. [Beta Bukkit](poseidon/src/main/resources/plugin.yml) also supports individually assigned permissions. The table omits the `griefprevention.` prefix. Beta requires the root `adminclaims` permission for `/aclaim` in addition to the action permission. Use the standalone command to delegate an individual action.

| Command | Bukkit permission | Behavior |
| --- | --- | --- |
| `/aclaim help`, `/aclaim create [radius]` | `adminclaims` | Show staff help or create a single administrative claim |
| `/adminclaims` (`/ac`), `/aclaim mode admin` | `adminclaims` | New top-level claims created with the claim commands become administrative, including shaped and 3D claims |
| `/basicclaims` (`/bc`) | `basicclaims` | Return to personal claim creation |
| `/ignoreclaims` (`/ic`), `/aclaim ignore` | `ignoreclaims` | Toggle temporary direct player access. No override for trust management, ownership, PvP or machines |
| `/adminclaimslist`, `/aclaim adminlist`, `/aclaim list` | `adminclaimslist` | List top-level administrative claims |
| `/claimslist <player>`, `/claim list <player>` | `claimslistother` | Show a connected player's claims and available blocks |
| `/adjustbonusclaimblocks <player> <delta>` (`/acb`), `/aclaim blocks bonus <player> <delta>` | `adjustclaimblocks` | Add or subtract bonus blocks without replacing the rest of the player file |
| `/setaccruedclaimblocks <player> <amount>` (`/scb`), `/aclaim blocks accrued <player> <amount>` | `adjustclaimblocks` | Set a nonnegative accrued total. Overflowing adjustments are rejected |
| `/deleteclaim`, `/aclaim delete` | `deleteclaims` | Remove the claim at your feet only if it has no children. No bulk deletion |
| `/makeadmin`, `/makebasic` | `adminclaims.convert` | Convert a top-level player claim to administrative ownership or take ownership of an admin claim. Also available under `/aclaim` |
| `/transferclaim <player>` (`/giveclaim`), `/aclaim transfer <player>` | `transferclaim.others` | Repeat with `confirm` within 30 seconds in the same unchanged claim, naming the same player |

Use exact connected names for account and ownership changes. Ownership changes retain the existing grants, geometry and child claims. The new owner must meet the claim count and block budget limits. Disconnecting clears the creation mode, pending transfer and ignore state. New administrative claims use live staff access. Older explicit grants remain in the store because an automatic grant in an old file cannot be distinguished from intentional build trust.

Staff tests exercise the inventory after de-op and re-op as well as ordinary-player denials. The historical loaders and native Forge recheck open menus when the server removes an operator. Beta Bukkit polls active sessions and checks access before each staff-dependent inventory transaction. On b1092, removing a permission and handling a click before the next tick allowed three diamonds to leave the chest. [The Beta tests](poseidon/README.md#open-inventory-protection) now verify immediate denial on all five hosts, plus continued use when the player has ordinary container trust.

### Live glow changes

With display support, `/gpglow on`, `off` or `toggle` sets server-wide glow and refreshes active boundaries. `/claim glow` and `/claimglow` control one viewer’s preference. Neither command starts a new inspection. A player who opted out stays opted out when global glow returns. Servers and clients without block displays keep their fake block markers.

### Command suggestions

PaperSpigot `ab9e48b` returned `kit` for `/claim k` and `/claimkit` for `/claimk` to a non-operator. Arm swings no longer register a sulfur cube search on versions without that entity. Release 1.7.10 Legacy Fabric, Ornithe and native Forge also return server completions for the configured claim commands. SugarTab can show these answers as a dropdown on the client. Beta 1.7.3 has no native completion packets.

### Boundary previews

The command and stick use the [same outline calculation](legacy-common/src/main/java/com/griefprevention/legacy/LegacyOutline.java). A normal 2D rectangle shows 12 positions, with four glowstone corners and two gold nibs at each corner, one block along each adjoining edge. Shaped claims mark every turn, including inward bends. Short edges share coincident nibs and glowstone takes precedence. The markers follow the local floor, including inside caves. The vertical search stops after 16 blocks and skips columns with no nearby floor. Volumes keep their exact floor and ceiling outlines, connected at the corners. Long 3D edges use spaced markers to keep each preview within 512 positions. Only the inspecting player receives block changes in loaded chunks. The server leaves the world untouched.

On Beta Bukkit and historical Fabric and Quilt, right-click into the distance to inspect the first targeted block or sneak and right-click to see nearby claims. See the [Beta configuration and language settings](poseidon/README.md#configuration-and-language).

### Claim kits

`/claimkit` and `/claim kit` give the same kit. The permission `griefprevention.claimkit` defaults to true. Both spellings and configured aliases accept one online player name.

- `griefprevention.claimkit.others` allows `/claimkit Alex` and `/claim kit Alex`. Without a bypass, a successful grant starts Alex’s cooldown. A staff member’s own timer is independent.
- `griefprevention.claimkit.bypass` skips the cooldown check and leaves any existing receipt unchanged. The kit must still be enabled, valid and fit in the recipient’s inventory.
- Both permissions default to operators and are children of `griefprevention.admin.*`. On historical mod loaders the operator check controls both abilities. Use the exact connected name there. Legacy commands require a player. The Bukkit and modern mod consoles can name a recipient.

Set these entries under the existing `GriefPrevention.Claims` section in `config.yml`.

```yaml
GriefPrevention:
  Claims:
    ClaimKit:
      - GOLDEN_SHOVEL 1
      - STICK 1
    ClaimKitDelay: 86400
```

The list accepts up to 36 entries. Each item can have an optional count of 1 to 64. Use available item names for your server version. Older adapters translate the default shovel name to the historical item. Set `ClaimKit: []` to disable it or `ClaimKitDelay: 0` to allow repeated requests. Both commands check the entire kit against ordinary inventory slots before delivering anything. They never drop excess items on the ground. Invalid entries and lack of space do not start a cooldown.

A successful grant records the time in a separate `ClaimKitData/<account UUID>` file under the server's GP3D data directory. The wait is measured in seconds and survives restarts. Changing the delay applies to the last successful grant. A denial shows a compact remaining time such as `23h 59m`. The name-to-UUID migration also moves those receipts.

On Bukkit and modern mod loaders, use `/gpreload` after editing. On historical loaders, restart the server. The optional `alias.yml` next to `config.yml` can customize kit names. The historical servers do not generate an alias file. The built-in `/claimkit` remains available even with extra aliases.

```yaml
subcommands:
  claim:
    kit:
      enable: true
      commands: [kit, tools]
      standalone: [claimkit, gettools]
```

### Data and identity

Beta uses Y 0–127 and release uses 0–255. Legacy edits cap each horizontal side at 1,024 blocks. Shaped edits and merges do not support every modern tool operation. Beta Bukkit keys worlds by name. Mod servers use `world`, `world_nether`, `world_the_end` and `legacy:dim_<number>`. Keep the dimension registry and level names stable. Never reuse a data folder for an unrelated world.

All Minecraft loaders use `plugins/GriefPreventionData/` under the server root. [Poseidon](poseidon/README.md#identity-and-migration) moves the old Beta plugin’s `data/` contents and `identity.properties` into this directory. Historical mod loaders and [native Forge](forge-1.7.10/README.md#data-and-messages) move the previous `config/GriefPrevention3D/` store. Back up the server before upgrading. Conflicting stores and unverified identity changes require offline review. Sharing a directory name does not guarantee interchangeable world keys, identity schemes or claim formats across loaders.

The legacy layer writes `ClaimData` and `PlayerData` with the existing GP3D codecs. It reads claim block settings from `config.yml` and [UTF-8 command overrides](legacy-common/src/main/resources/gp3d-legacy.properties) from `messages.properties`. All legacy adapters read Paper-style overrides in `messages.yml` and the 15 language files in `Lang/`. The `GriefPrevention.Locale` setting in `config.yml` selects the language. Explicit `messages.properties` overrides take priority. Award delivery occurs in ten-minute batches. Beta Bukkit counts connected minutes, while the mod adapters sample movement. Full modern configuration, integrations and database backends remain unverified here.

**A name is not authentication.** Exact names are case sensitive and namespaced separately from offline UUIDs. Require an authentication layer that prevents impersonation and name reuse. On supported hosts use authenticated permanent account UUIDs. Unmarked nonempty stores and changes to `identity.mode` fail closed. A UUID's syntax alone cannot verify the account. Do not silently copy an old store into a new world or change a marker to force an import.

To move a stopped, backed-up name-mode store to UUID mode, independently verify one `Name=UUID` pair per line for every referenced player. Export to a fresh directory outside the source. The migration rejects duplicate or incomplete mappings, rewrites owners, trust and player filenames, and verifies the resulting claim tree before promotion. Review world keys, third-party fields and balances separately. The source is left in place. A local migration test reopened an export with renamed accounts and checked nested grants, local denials, balance preservation and name reuse. It used fixture UUIDs and did not contact an authentication service.

```sh
./gradlew -PlegacyPlatforms=true -Pjitpack=true :legacy-common:migrateIdentities \
  --args='/srv/gp3d/source /srv/gp3d/export /srv/gp3d/verified.txt'
```

## Build and verification

Use JDK 21 for the opt-in Gradle build, discoverable JDK 8 for historical servers, and Python 3. Initial builds fetch dependencies. The historical mapping and Forge tasks check pinned digests. The test harnesses bind offline servers to loopback and run disposable worlds. Use an isolated environment and an existing accepted Minecraft server EULA file. Test fixtures must never be deployed to a live server.

```sh
./gradlew -PlegacyPlatforms=true -Pjitpack=true checkLegacyPlatforms
./gradlew -PlegacyPlatforms=true -Pjitpack=true checkLegacyServers \
  -PlegacyEula=/path/to/accepted/eula.txt
```

The first task checks the shared code and ten separate artifacts. The second adds Poseidon V1, the ten historical loader profiles and native Forge. `-Pjitpack=true` skips configuring modern Loom and NeoForge projects. [Beta variants](poseidon/README.md#reproduce-the-compatibility-tests), [Bukkit, Spigot and hybrids](bukkit-1.7.10/README.md#reproduce-locally) require the specified local inputs. For modern checks use JDK 25 and the toolchains configured by the build.

```sh
./gradlew test :gp3d-core:check :checkLegacyCompatibility :checkAddonCompatibility :checkUniversal
tools=$(mktemp -d)
npm install --prefix "$tools" --ignore-scripts --no-audit --no-fund minecraft-protocol@1.68.0 minecraft-data@3.120.0
export NODE_PATH="$tools/node_modules"
./gradlew -PlegacyPlatforms=true :checkSplitJars :neoforge-26.4-compat:check
./gradlew -PlegacyPlatforms=true :checkModernClients
./gradlew -PlegacyPlatforms=true :quilt-26.4:check :quilt-26.4:checkQuiltServers
# Individual examples
./gradlew -PlegacyPlatforms=true :checkFabricClient_1_14_2 :checkNeoForgeClient_1_20_2
python3 -B platforms/legacy-tests/modern/smoke.py 1.21.11 build/libs/GriefPrevention3D-Universal-19.3.9.jar \
  --platform quilt --loader 0.30.2 --java /path/to/jdk21/bin/java
```

The modern client task depends on the existing boot and linkage tasks. The standalone runner copies a matching test installation from the Gradle cache. Pass `--server-dir` if multiple builds are installed for a version. Use `--boot-only` to check only startup and `gpstatus`. See [protocol details for 26.2–26.4.1](legacy-tests/modern/README.md). The client tasks are opt-in and run separately from the normal CI suite.

## Combined Bukkit download

Use one `20.0.0+bukkit` JAR on all listed Bukkit-family hosts. The [early adapters](poseidon/README.md) handle old Bukkit events and player names. The regular plugin handles server builds with the modern placement API, including the tested 1.7.9 build. The download keeps the original main class and descriptor. The release check compares every file from the modern Bukkit split and all shared files from the Beta build with their copies in the merged archive. The Maven plugin and Thermos converter continue to use the modern split.

The 20 additional tags match the SugarTab companion list. They represent specific releases. Support for the endpoints does not imply every intervening patch or fork works.

| Minecraft releases | Evidence on the combined download |
| --- | --- |
| b1.7.3, b1.8.1, 1.0, 1.1, 1.2.2, 1.2.3, 1.2.4, 1.2.5 | [Two-player inventory and restart tests](poseidon/README.md#early-craftbukkit-player-and-inventory-tests), including both event systems on 1.1 |
| 1.3.2, 1.4.2, 1.4.5, 1.4.6, 1.4.7, 1.5.1, 1.5.2, 1.6.2, 1.6.4 | A guest opened a chest in wilderness, lost access after claiming, regained it with trust and kept it over restart. Revocation blocked the guest again until abandonment. Hopper tests from 1.5.1 checked both transfer directions and same-claim and wilderness controls. |
| 1.7.2, 1.7.5, 1.7.9 | [Shovel and 3D shaped child tests](poseidon/README.md#shaped-subdivision-tests), chest access at both height limits, trust, revocation and restart. Enable both shaped-claim flags for the 1.7.9 test. |

The [Classic protection probes](poseidon/README.md#classic-physics-and-entity-tests) checked 336 block-physics outcomes across 14 builds and 105 potion collisions across 21 builds. The extra 1.3.1 b2340 test does not change the release tags. On 13 earlier builds the [two-player test](poseidon/README.md#early-craftbukkit-player-and-inventory-tests) checked all 12 private markers on a floating floor, placement and breaking at four trust levels, pistons and water.

CraftBukkit 1.5.0 b2649 has hoppers without the required inventory transfer event. GP3D refused a test login and the release omits that version. On any upgrade between name-based and UUID-based servers, [migrate verified identities offline](poseidon/README.md) before switching. A shared JAR cannot establish which account owns an old name.

The same combined file passed the 1.7.10 CraftBukkit, Spigot and PaperSpigot client and event suites, plus two-player tests on Spigot 1.8.8 and Paper, Purpur and Folia 1.21.11. Folia also passed concurrent creation and resize. These checks cover the exercised mechanics on the specified servers. They do not certify public authentication, every addon, or every protection event.

## Packaging and release policy

Run `./gradlew -PlegacyPlatforms=true :stageReleaseAssets` with JDK 21 and Python 3. The [stager](legacy-tests/release_assets.py) writes twelve Java JARs for GitHub and a manifest named `GriefPrevention3D-20.0.0.json` under `build/release-assets/`. It checks the source reports, content hashes and decimal 5 MB limit before replacing a build. The manifest records the byte count and SHA-256 of every JAR. Its eight Modrinth entries also specify the game tags, loader, environment, channel, download filename and both version fields. Staging has no network publication step. CASTLEDCODEX independently validates this set and handles any future publication.

| Modrinth name and version | Minecraft targets | Installation |
| --- | --- | --- |
| `20.0.0+bukkit` | 98 tags, [Beta and early releases](#combined-bukkit-download) plus 1.7.10 through 26.4.1 | `GriefPrevention3D.jar` in `plugins/` on Bukkit, Spigot, Paper, Purpur or Folia, where available |
| `20.0.0+fabric` | 50 tags, 1.14 through 26.4.1 | Fabric JAR, matching Fabric API and optional EconomyCraft |
| `20.0.0+neoforge` | 1.20.2–1.21.11, 26.1.2, 26.2 and 26.3 | NeoForge JAR |
| `20.0.0+babric` | Beta 1.7.3 | Babric JAR with Babric mappings |
| `20.0.0+quilt` | [14 exact versions](quilt-26.4/README.md#ranged-quilt-candidate) | Quilt JAR. Add matching Fabric API through 26.3. Omit it for 26.4 and 26.4.1. |
| `20.0.0+legacy-fabric` | 1.7.6–1.7.10 | LegacyFabric JAR with Legacy Fabric mappings |
| `20.0.0+forge` | 1.7.10 | Native Forge 1614 JAR in `mods/`, matching Forge client |
| `20.0.0+ornithe` | Beta 1.7, 1.7.2, 1.7.3 and release 1.7.6–1.7.10 | One [Ornithe JAR](historical-fabric/README.md#ranged-ornithe-verification) for eight games and both mapping generations |

All eight Modrinth entries use the Release channel and dedicated server environment. Select the loader and game before downloading. The public filename is always `GriefPrevention3D.jar`. Only the Fabric entry declares Fabric API and EconomyCraft dependencies. Follow the separate instructions for older Quilt installations. SpigotMC points to the [Modrinth downloads](https://modrinth.com/plugin/griefprevention-3d#download).

GitHub uses platform and version names. Its four extra Ornithe files are for installations pinned to a particular game and mapping generation. On Beta, Gen2 Quilt still needs the [server mappings overlay](historical-fabric/README.md#ornithe-gen2-beta-on-quilt). The experimental [Endstone wheel](endstone/README.md) is a GitHub-only asset labeled `20.0.0+bedrock`.

Install only the matching JAR. The 20.0.0 Universal archive is a local reference only. At about 5.66 MB it exceeds both the 5,000,000-byte distribution budget and the old single-file host limit (5,639,043 bytes). `:checkUniversalJar` still rejects that upload. Use `./gradlew :checkSplitJars` with JDK 21 and Python 3. It runs `:checkUniversalContents` and the [split verifier](legacy-tests/split.py) to check adapter isolation, content parity and the 5 MB cap per JAR. The NeoForge comparison uses the unchanged base JAR and checks the extra login files and split hash against the [login verifier](neoforge-26.4-compat/verify.py). A 5,000,001-byte test input failed as expected. `:checkUniversal` also runs boot and linkage checks.

The staged downloads measured about 2.04 MB for Bukkit, 3.17 MB for Fabric and 2.61 MB for NeoForge. Quilt measured 1,325,125 bytes for the standalone 26.4 adapter and about 3.56 MB for the 14-version JAR. The rebuilt ranged Quilt JAR passed client and restart checks on all 14 versions, including inventory permissions on 1.14.4, 1.15.2 and 1.16.5 and two-player protection checks on 26.2 through 26.4.1.

On December 28 the reference JAR built before the Bukkit ceiling fix passed dedicated startup and runtime linkage on all 50 configured Fabric versions and 22 NeoForge versions. The split JARs also passed claim creation and restart with a protocol client on all 50 Fabric versions and the 20 listed NeoForge versions through 26.3. Separate [two-player tests](legacy-tests/modern/README.md) exercised the split Fabric JAR on 26.4.1, the dedicated Quilt adapter on 26.4.1 and the split NeoForge JAR on 26.3. Each passed shaped subdivisions, nested subdivisions, glow, protection and claim kits through restart.

All ten historical Fabric and Quilt profiles passed gameplay and restart. The separate Beta Bukkit suite passed on Poseidon V1 and V2, UberBukkit and CraftBukkit b1092 and 26bd45c2. A [forced chunk reload](poseidon/README.md#chunk-reload-and-cross-boundary-containers) reproduced a stale block on 26bd45c2. Reading the live world fixed the Nether bed check. All five hosts protected the bed, allowed the wilderness explosion and restricted a cross-boundary double chest before trust and after revocation. UberBukkit logged its known second shutdown after saving chunks. These tests used isolated offline clients.

The [NeoForge 26.4.x login hold](neoforge-26.4-compat/README.md#december-28-retest) remains in effect pending wider client and networking coverage.

The split report checks the modern Bukkit input. The release stager checks the combined Bukkit file and supplies the full tag list.

**Candidate evidence.** Before adding claim kits, the staged Fabric and NeoForge JARs passed claim creation and restart on all 50 and 20 listed versions. NeoForge 1.21.2 needed a rerun after the first JVM timed out during shutdown following the world save. The [Quilt tests](quilt-26.4/README.md#200-test-results) covered 14 versions. Two-player protection tests covered Fabric and Quilt 26.2–26.4.1 and NeoForge 26.2–26.3. Paper 26.4.1 build 91 passed claim creation, chest denial, trust persistence, revocation, resizing and abandonment with two protocol clients. The protocol tests do not verify graphical rendering.

**Claim kit checks.** The new adapters passed cached linkage checks for 50 Fabric and 22 NeoForge versions. Runtime checks sampled the loader ranges and tested both command forms and cooldown persistence. See the [modern test commands](legacy-tests/modern/README.md) and [Paper regression](legacy-tests/bukkit-regression/README.md). These checks do not cover third-party inventory modifications.

**Paper candidate retest.** The [staged Bukkit JAR](legacy-tests/bukkit-regression/README.md#2000paper-candidate) passed two-player checks through restart on PaperSpigot 1.7.10, Spigot 1.8.8, Paper, Purpur and Folia 1.21.11 and Paper 26.4.1. Folia passed both region tests. Paper 26.4.1 also passed the glow suite. The report records the initial failures, offline conditions and retests.

**Excluded candidates.** The [legacy report](legacy-tests/artifacts.py) and the [NeoForge login report](neoforge-26.4-compat/verify.py) remain separate test inputs. NeoForge 26.4 and 26.4.1 stay on hold for login stability. The separate hybrid builds remain available for local testing only. A Bukkit plugin alone cannot establish protection for modded machines.
