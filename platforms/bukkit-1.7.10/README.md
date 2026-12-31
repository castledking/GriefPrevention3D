# Bukkit 1.7.10 compatibility tests

CraftBukkit, Spigot, PaperSpigot and Crucible use the existing Bukkit implementation in the normal plugin and Universal JARs. Stock Thermos needs the separate build of that same plugin described below.
It requires Java 8 on the server. Claim files, UUIDs, public claim APIs, and the shared
geometry and accounting code stay unchanged. A client needs no GP3D installation.
These tests cover selected features. Production readiness and full protection coverage
remain unverified.

The [two-client test](smoke.py) opts into player-owned 3D claims in its disposable world. It checks the creation permission on both dimension commands, the minimum height, the 25-block cost of a 5×5×5 claim, an overlapping full-height rectangle and the refund. It then returns to basic mode before running the existing protection and restart scenarios.

## Findings

| Local fixture | Observed result |
| --- | --- |
| Bukkit API 1.7.10-R0.1, build 20140817.175650-8 | Java 8 link checks and test plugin compilation passed. |
| CraftBukkit b3108jnks, Minecraft 1.7.10 | Dedicated startup, two clients, event checks and restart passed. |
| [Spigot 1649](https://www.spigotmc.org/threads/our-dmca-response.28772/), Minecraft 1.7.10 | Dedicated startup, two clients, event checks and restart passed. |
| PaperSpigot `git-PaperSpigot-ab9e48b`, Minecraft 1.7.10 | Dedicated startup, two protocol-5 clients, event checks and restart passed on a local Paperclip installation. The optional 1.8 client protocol was not exercised. |
| [Crucible 5.4](https://github.com/CrucibleMC/Crucible/releases/tag/v5.4) | Two FML connections, Bukkit checks and Forge fake-player block events passed on a clean server. Modpack compatibility is open. |
| [Thermos 57](https://github.com/CyberdyneCC/Thermos/releases/tag/57) and [58 alpha](https://github.com/CyberdyneCC/Thermos/releases/tag/58), Forge 1614 | Stock servers passed with the Thermos plugin and the Crucible companion. Universal alone fails before enable. |
| Original Cauldron | Untested. No verified original binary. The [archived project site](https://web.archive.org/web/20150305030039/http://cauldron.minecraftforge.net:80/) announced removal of the downloads. The server artifact for 1.1207.01.198 was unavailable from Forge Maven. Both hybrids above identify themselves as Cauldron in their Bukkit banner. |

### Stock Thermos

The bundled SpecialSource 1.7-SNAPSHOT visitor cannot process Java 8 type annotations, parameter names or static interface calls. The opt-in [Thermos build](../thermos/build.gradle.kts) removes that metadata, preserves listener annotations and converts static interface instructions to constant call sites with the original caller and descriptor. The build checks each transformed class against the ASM 4 visitor API. The Java 17 metrics dependency is omitted. The Bukkit implementation, public claim types, commands and storage are unchanged. No server library replacement or class loader override is needed.

Build with `./gradlew -Pjitpack=true -PlegacyPlatforms=true :thermos:jar :forge-1.7.10:crucibleJar`. For isolated testing put only `GriefPrevention3D-Thermos-1.7.10-<version>.jar` in `plugins/` and `GriefPrevention3D-Crucible-1.7.10-<version>.jar` in `mods/`. Leave out Universal and the native Forge adapter. This pair was exercised on Thermos 57 and 58 alpha with their original Forge 1614 libraries.

### Legacy Bukkit API

On 1.7.10 the server supplies Guava 10. The name cache uses its expiring `MapMaker` on
that version. The plugin registers the ordinary player listeners without resolving the
1.8 armor-stand event and sends numeric block changes through Bukkit. Legacy sticky
retractions report a facing and no moved-block list. The handler checks the single source
two blocks ahead. Pre-1.13 chests join automatically, so placing across ownership boundaries
is rejected. Opening an existing double chest checks both halves, as do hopper transfers
when `GriefPrevention.Claims.HoppersRequireBuildTrust` is enabled.

## Reproduce locally

Use a trusted local 1.7.10 API, a server distribution you are authorized to run, an existing
accepted Minecraft server `eula.txt`, the project's Gradle JDK, a Java 8 toolchain and
Python 3. Run from the repository root. The verification tasks are opt-in. They do not
fetch servers, accept the EULA, or include the test plugin in release artifacts.

```sh
./gradlew -Pjitpack=true :checkBukkit1710 \
  -Pbukkit1710Jar=/path/to/bukkit-api-1.7.10.jar

./gradlew -Pjitpack=true :testBukkit1710Server \
  -Pbukkit1710Jar=/path/to/bukkit-api-1.7.10.jar \
  -Pbukkit1710Server=/path/to/server.jar \
  -Pbukkit1710Eula=/path/to/accepted/eula.txt
```

The server test defaults to the local `:jar` output. To test the universal artifact,
build `:universalJar` first and append `-Pbukkit1710Plugin=/path/to/universal.jar`.
For hybrids, also supply `-Pbukkit1710Libraries=/path/to/unpacked/libraries` pointing
at the directory containing `net/`, `com/` and the remaining libraries. This selects
the FML handshake and extra Forge checks. Use the standalone Bukkit API for the link check.

The runner copies its inputs into a disposable directory and binds the offline server and
both clients to loopback. Use an isolated test environment with external networking disabled.
The recorded runs used a private network namespace and Java 8u502. Old server update
checkers may log failed outbound lookups. Never install the probe on a live server.

## What the checks establish

* With `griefprevention.claims` enabled and `griefprevention.createclaims` denied,
  the owner receives a denial for `/claim`, `/claim create 5` and `/createclaim 5`.
  The probe checks both the land and the remaining claim blocks before restoring
  permission and creating the claim. This passed on CraftBukkit, Spigot, PaperSpigot,
  Crucible 5.4 and Thermos 57 and 58 with the default command configuration.
* Two non-operator protocol-5 clients run claim creation, trust, extension, revocation
  and abandonment commands. The guest attempts real chest opens. The owner receives
  glowstone and gold block-change packets and the guest is checked for marker leakage.
  Restart reuses the same flat files, players and world.
* After restart the owner attacks the guest inside the claim. The server cancels
  the hit, health stays unchanged and neither player enters combat. Three more
  client attacks take place in wilderness, one for each open inventory below.
  Each must deal damage, tag both players with each other's names and expire
  through the configured three-second combat timeout.
* The trusted guest opens the wilderness half of a double chest across the
  claim boundary. After the first wilderness hit the guest tries to shift-click
  three diamonds out. All eight must stay in the chest until combat expires.
  The same transfer then succeeds. Revoking trust blocks a further five from
  the same window. The probe checks the click result and both inventories.
  With theft protection enabled, the plugin rechecks block inventories as
  they change. Unit tests also cover mixed drags, player-side shift-clicks and
  double-click collection.
* On CraftBukkit, Spigot, PaperSpigot, Crucible and both Thermos builds, a guest
  opens a chest minecart in wilderness and takes three of 15 diamonds. The cart
  rolls across a claim edge on rails while the same window remains open. The
  guest repeats this sequence with a hopper minecart. For each cart, seven
  client shift-clicks check both inventories and the cursor. With no trust or
  only access trust, the guest keeps three and the cart keeps 12. Container trust
  allows the transfer of five. Revoking it leaves seven in the cart.
  With theft protection off, combat still blocks the last seven until the
  fixture enables `PvP.AllowContainerAccess`.
* With both combat tags expired, the owner opens a hopper cart and the guest
  opens a single chest, both in wilderness. The guest sends `/siege ClaimOwner`.
  Both clients must receive the start messages and the two players and claim
  must share the active siege. Shift-clicks leave five diamonds in the cart
  and three in the chest. The attacker disconnects and the defender receives
  the victory announcement. The probe checks that siege state clears and the
  defender can take all five diamonds from the same open window.
* Earlier CraftBukkit and PaperSpigot runs allowed the five-diamond transfer
  after the chest cart crossed into the claim. CraftBukkit and Crucible also
  reproduced three separate issues before their fixes. Combat allowed transfers
  from a hopper cart and a trusted double chest, and starting a siege left a
  wilderness chest usable. The plugin now checks the current cart location,
  combat and siege status on transactions. Cart interaction and drag events
  are also dispatched by the probe. Custom menus, other mobile inventories and
  other siege outcomes remain open. The hopper minecart automation checks below
  exercise a different path.
* The test plugin checks a 3D subdivision, a shaped subdivision with a nested child,
  a flat subdivision on its parent's edge and an L-shaped top-level claim. CraftBukkit,
  Spigot and PaperSpigot 1.7.10 passed before and after restart with the December 26
  development JAR. With five different cached selections, Y 10.75 resolved to the room,
  Y 5.75 to its parent, and Y 11 to the parent even on a surface inspection. Nested
  queries returned the child for interaction and the root for environmental checks.
  Three injected fire spread events verified denial from outside, same-claim spread when
  allowed and denial after disabling fire spread in claims. Look for
  `GP3D_SUBDIVISION_BOUNDARY cached=5 fire=deny,allow,deny` on both boots.
* On 1.7.10, lightning can replace a pig without a creature damage event. In
  CraftBukkit and Crucible control runs, both a direct hit and a bolt two blocks
  outside the claim converted a claimed pig. A dedicated 1.7.10 listener now
  checks the pig's location in `PigZapEvent` when `Claims.ProtectCreatures` is on.
  The [lightning probe](probe/LegacyLightningProbe.java) puts one pig on each
  side of the boundary. It strikes the claimed pen on one platform and the
  wilderness pen on another. For both strikes the claimed pig survives and
  only the wilderness pig becomes a pig zombie. With protection off, a third
  strike converts both pigs. The probe checks the event, pig survival and
  live replacements after 40 ticks. All six outcomes passed on CraftBukkit,
  Spigot, PaperSpigot, Crucible and both Thermos builds. The probe disables
  fire ticks for these strikes to isolate conversion.
* The separate [ignition probe](probe/LegacyIgnitionProbe.java) enables fire
  ticks and uses normal difficulty on elevated netherrack platforms. A real
  bolt inside the claim leaves air and a wilderness bolt lights fire. Clearing
  the wilderness fire lets the probe check both outcomes again on later flashes.
  CraftBukkit and Crucible control runs passed both center checks but a random
  offset from a wilderness bolt ignited the neighboring claim. The 1.7.10
  listener now checks the destination alongside the usual strike location
  check. The probe requires an actual ignition attempt across the boundary,
  with up to 64 strikes to sample those offsets. It checks cancellation and
  the resulting block, then restores the fire rule and difficulty. All six
  hosts passed both center checks and blocked the neighboring ignition.
* Stationary lava can ignite a block without a `BlockSpreadEvent`. With
  `GriefPrevention.FireSpreads` enabled, CraftBukkit and Crucible each
  reproduced six unwanted ignitions. Both native tick paths crossed from
  wilderness into a claim with either value of `Claims.FireSpreadsInClaims`.
  Both also started fire inside one claim with that setting off. The
  plugin now applies the same source and destination rules to lava ignition
  and regular fire spread. The [lava probe](probe/LegacyLavaProbe.java)
  places lava beside oak planks and uses seeded ticks to exercise both paths.
  It checks the source, cancellation and resulting air or fire, then restores
  both settings and the fire tick rule. All six hosts passed 12 cases each,
  including global spread disabled, wilderness fire allowed, same-claim
  spread enabled and disabled, and attempted spread from wilderness into a claim.
* The probe dispatches Bukkit events through the server plugin manager for placement,
  breaking, cow damage, player combat, explosions, fire, fluids, sticky piston movement,
  double chests and hoppers. These checks verify listener decisions. The [vertical
  movement tests](#vertical-movement) also drive actual piston and fluid ticks. Broader
  in-world physics, graphical rendering, database migration and a modpack run remain open.
* The hybrid probe posts Forge break and place events for vanilla stone with
  `FakePlayerFactory.getMinecraft`. It requires cancellation inside a claim and allows
  wilderness actions. [Crucible](https://github.com/CrucibleMC/Crucible/blob/v5.4/patches/net/minecraftforge/event/world/BlockEvent.java.patch)
  and [Thermos](https://github.com/CyberdyneCC/Thermos/blob/57/patches/net/minecraftforge/event/world/BlockEvent.java.patch)
  bridge these events into Bukkit. Their interaction bridges have special cases for
  `[CoFH]` in [Crucible](https://github.com/CrucibleMC/Crucible/blob/v5.4/patches/net/minecraftforge/event/ForgeEventFactory.java.patch)
  and [Thermos](https://github.com/CyberdyneCC/Thermos/blob/57/patches/net/minecraftforge/event/ForgeEventFactory.java.patch).
  Custom machines, inventories, mod-specific fake players and direct world writes can use
  other paths. Require separate protection tests for those before enabling a modpack.

### Vertical movement

The [vertical probe](probe/LegacyVerticalProbe.java) tests a bounded claim at Y 80–86.
Part of its ceiling meets wilderness and part meets another player's claim at Y 87–95.
The second boot reuses both saved claims. Before each run the probe checks which claim
contains every piston, moved block, liquid source and destination.

* With `EVERYWHERE_SIMPLE`, a redstone block powers each sticky piston. One piston
  pushes stone. A second extends into air, receives a stone beyond its head and
  loses power. Fourteen checks compare the actual extension and retraction events
  with the resulting blocks. They cover the ceiling, floor, two different owners,
  movement entirely in wilderness and movement inside a single claim.
* Ten enclosed shafts test downward water and lava flow. The probe checks both
  cancellation and the target block after 44 ticks. Each liquid can flow within one
  claim, in wilderness and out through the floor. Neither liquid may enter through
  the ceiling from outside or from the upper claim.

On December 28 the previous Bukkit JAR (`e39658d9`) failed eight of the 24 checks
on CraftBukkit b3108jnks. Both ceiling sections allowed a downward push, an upward
pull, water and lava. The floor checks and positive controls passed. The updated
Bukkit (`4d0eb10d`) and Thermos (`8836bc6a`) builds passed all 24 checks on each boot
on CraftBukkit, Spigot, PaperSpigot, Crucible and both Thermos versions. The hybrids
used the Crucible companion (`b06dae29`). Hashes are SHA-256 prefixes. Each log must
contain 48 `GP3D_VERTICAL` observations and two `GP3D_PROBE_OK vertical` lines.

#### Default and precise piston modes

The same clients exercise two more sets of 22 piston operations on each boot.
Each set tests regular pushes, sticky pulls and empty heads in both directions
across the shared ceiling. Controls cover movement inside one claim, movement
in wilderness and a piston inside the lower claim reaching into wilderness.
The probe checks the event, base, head, stone and dropped items.

| Mode | Blocked | Allowed | Expected drops per boot |
| --- | ---: | ---: | --- |
| `CLAIMS_ONLY` (server default) | 17 | 5 | None |
| `EVERYWHERE` (precise) | 10 | 12 | Four normal and four sticky pistons |

In default mode a wilderness piston cannot even extend into air. The probe
counts that event as an empty extension. A pull requires a successful extension
followed by placing stone and removing power. Both modes stop empty heads at
the shared ceiling and leave their bases intact. For a blocked stone move in
precise mode the base must disappear and drop exactly one matching item.
The probe checks each item spawn and the final stacks. Both owners must receive
the coordinates of their own two removed pistons in chat.

On CraftBukkit the earlier build (`e39658d9`) passed the 22 default checks but
failed four precise checks. Stone crossed the ceiling in both directions from
pistons above the lower claim, leaving only two normal and two sticky drops.
The control used the same probe JAR and skipped the known failing simple-mode
and fluid phase so the precise checks could run.

With Bukkit `4d0eb10d`, Thermos `8836bc6a` and companion `b06dae29`, all six servers
passed the 44 additional checks on both boots. Crucible and both Thermos builds
repeated the vertical checks with companion `5cdf1c2a` and matched every result.
Each log must contain 88
`GP3D_PISTON` observations, six `GP3D_DROPS` counts and two
`GP3D precise piston owner warnings passed` lines. The full set of 68 checks per
boot covers these specific vanilla mechanics. It does not establish coverage for
other modded machines or the original Cauldron server.

On the first Thermos 57 run with `5cdf1c2a`, the separate storage minecart test
timed out after the cart moved from X 2 to X 1 instead of X 3. Both vertical
phases had already passed. A fresh run with identical input hashes crossed
into X 3 twice and passed the full suite. The cause of the reversal is unresolved.

## Crucible machine test

The same test runs on Crucible and Thermos. The extra mod registers a block and ticks a custom tile just outside a live claim. It tries to change stone to gold at two locations and count the diamonds in two chests. The test validates both target claims and the unclaimed control before dispatch. It deliberately fails when the claimed operations succeed.

| Crucible 5.4 with Universal | Claimed block after tick | Claimed chest | Unclaimed control |
| --- | --- | --- | --- |
| Plugin alone | Gold, **failed** | Read three diamonds, **failed** | Gold and one diamond |
| Plugin plus GP3D Crucible companion | Stone, passed | No tile returned, passed | Gold and one diamond |

The table records the initial world-access probe. Both configurations loaded the plugin and passed the vanilla stone fake-player events. The expanded suite also exercises direct chunk writes, metadata changes and tile lookup. A chest reference obtained before the tick is used to read, extract, insert and remove stacks. The probe checks the resulting stone and both inventories through Bukkit after the tick. All three hybrid builds passed with their matching plugin and companion.

The [shared machine probe](../forge-1.7.10/src/machineProbe/java/com/griefprevention/fixture/MachineProbe.java) also retains a combined inventory in both orientations, a chest with custom slot methods and a chest minecart. Both the allowed and denied controls must run. On all three hybrids the checks passed with the companion. Without it, Crucible logged a warning and allowed all four owner-profile fake-player actions in the negative control.

The [random block tick fixture](../forge-1.7.10/src/machineProbe/java/com/griefprevention/fixture/RandomProbe.java) runs on Crucible 5.4 and both Thermos builds with the companion. After the claim shrinks, the game's chunk update loop selects a custom block inside the claim and another in wilderness. The companion now uses each block's own location for the same world and cached inventory checks as scheduled updates. The fixture checks local and cross-boundary changes in both directions, then checks the saved result after the claim expands, ownership changes and the server restarts.

### Hopper configuration and coverage

On a 1.7.10 Bukkit server with FML, an absent `GriefPrevention.Claims.HoppersRequireBuildTrust` now defaults to `true`. Other Bukkit servers keep the previous default of `false`. **Existing configurations keep their value.** If an older hybrid installation wrote `false`, set it to `true` and use `/gpreload` to enable the checks. The plugin warns when checks are off on a hybrid or when it cannot find the Crucible companion. The companion remains necessary for direct machine access.

The suite starts without the key, checks the generated value and the value on restart, then changes it and verifies the explicit override after `/gpreload`. On CraftBukkit, Spigot, PaperSpigot and all three hybrids, the event probe exercises both settings and both sides of a claim edge. Death-drop locks remain independent of this setting.

The [fixture](probe/CrucibleMachine.java) calls real hopper and cart updates outside a scheduled tile tick. A [Bukkit listener](probe/LegacyProtectionProbe.java) observes both inventory transfer and loose-item pickup events. The tests check the actual source and destination and read the stationary hopper and chest again after restart.

* Crucible 5.4 and Thermos 57 and 58 alpha cancelled the push from wilderness into a claimed chest. All denied a cart at Y 5.1 pulling from a chest on a subdivision floor at Y 6. Both transfers succeeded in wilderness and within one claim.
* Crucible initially allowed a stationary hopper below that floor to collect a loose drop above it. The pickup listener now checks the occupied block of the item and collector. Stationary hoppers and carts preserved the denied drop and collected the same-claim and wilderness controls on all three hosts. Real world searches also left a drop at X 3.05 inside a claim untouched and collected the separate wilderness control at X 2.6.
* The [moving cart fixture](../forge-1.7.10/src/machineProbe/java/com/griefprevention/fixture/RailProbe.java) uses natural entity ticks on six rail lines per hybrid. A cart rolling out of the claim left three diamonds at X 3.05. A second cart moving under the subdivision floor left one diamond in the chest at Y 6. Both denied carts stayed empty, while same-claim and wilderness controls picked up the full stacks. Crucible 5.4 and Thermos 57 and 58 alpha passed the position and item-count checks before and after restart with the companion and hopper protection enabled.

The rail checks cover straight tracks and one source per cart. Curves, slopes, simultaneous mixed drops on hybrids and opaque custom wrappers remain unverified.

A separate test posts break, placement, right-click and multi-placement events for a Forge fake player carrying the online owner’s profile. Crucible initially allowed all four inside the claim. With the shared Forge event guards, every protected operation was denied and every wilderness control succeeded on all three builds. Omit `-Pbukkit1710Bridge=true` while retaining `-Pbukkit1710Machine=true` for an expected failing control. It may stop at the owner-profile check before testing the tile.

```sh
./gradlew -Pjitpack=true -PlegacyPlatforms=true :testBukkit1710Server \
  -Pbukkit1710Jar=/path/to/bukkit-api-1.7.10.jar \
  -Pbukkit1710Server=/path/to/Crucible-1.7.10-5.4.jar \
  -Pbukkit1710Libraries=/path/to/libraries -PlegacyEula=/path/to/accepted/eula.txt \
  -Pbukkit1710Machine=true -Pbukkit1710Bridge=true
```

For Thermos use the stock Thermos server and its matching libraries in that command, and add `-Pbukkit1710Thermos=true`. This selects the adapted plugin. `-Pbukkit1710Plugin` takes precedence when supplied explicitly.

### Hybrid login timing

The runner waits for a scheduled server response, checks the protocol 5 server list and allows time for Netty to switch handlers. It never retries a player login. All three hybrids passed ordinary client tests and restart. A server-list reply cannot guarantee the next connection will complete.

A separate loopback test held the first login in `NetworkManager.channelActive` for 150 ms. On Crucible 5.4 and both Thermos builds the network tick checked the connection before it had an open channel. The player timed out waiting for the first position. Each host also reproduced this without GP3D, and each zero-delay control connected. This reproduces one cause of the timeout. Earlier intermittent failures had no timing instrumentation.

A local prototype deferred registration until the channel was active. With the delay applied to every channel, all three hosts completed the earlier machine and client suite across six boots, with twelve player logins and six status requests. The hosts used both the normal list and the pending set. The hosts copy the pending connections into the main list with `addAll` and then call `clear` on the set. A test JVM paused each step to check the order of operations.

| Test with the local prototype | Crucible 5.4, Thermos 57 and Thermos 58 alpha |
| --- | --- |
| Register before the copy | All three clients received their initial position. The connection was in the main list at the next network tick. |
| Register after the copy, before the clear | All three connections were present in the pending set just before the clear, then absent from both collections at ticks 1, 50 and 200. All three clients timed out after 15 seconds. |
| Remove only the copied entries, exercising both timings | All six clients received their initial position. Late registrations stayed pending for one tick and reached the main list by tick 2. |

These 12 loopback launches checked a status query and one player login each. They establish the failure under forced timing. Its frequency on live servers is unknown. The prototype and the test JVM's change to the queue stay outside the companion.

The [separate login experiment](../forge-1.7.10-compat/README.md) now registers activated connections through a per-server queue. All three hybrids passed the forced before-copy and after-copy timings with this approach. The unmodified server's timing issue remains relevant for players running only the protection JARs.

### Simultaneous hybrid logins

Two protocol 5 test clients starting together failed to complete both FML handshakes in all six prototype runs. The same test on clean Crucible 5.4 and Thermos 57 and 58 alpha also failed. All three clean hosts logged an FML decoder exception in `FMLMessage$OpenGui.fromBytes`. Joining one at a time worked on every host. Both clients received initial positions and appeared together in the server console list. A successful status query preceded both outcomes.

To reproduce with Java 8, run these commands from this directory, supplying the same server JAR, libraries directory and accepted EULA for both trials. Each run uses a temporary world without GP3D, the observer or the companion. The parallel command returns a failure when a client fails to join.

```sh
python3 -B hybrid_logins.py /path/to/java /path/to/server.jar /path/to/libraries /path/to/eula.txt
python3 -B hybrid_logins.py /path/to/java /path/to/server.jar /path/to/libraries /path/to/eula.txt --parallel
```

A [separate FML experiment](../forge-1.7.10-compat/README.md) reproduces the overlapping completion failure on native Forge as well. The runner now accepts `--sync-registry` to align the registry acknowledgements, `--interrupt` to drop one player and reconnect, and `--compat` to test the isolated workaround. The clean control still fails with synchronized acknowledgements.

The clients implement a minimal FML handshake with an empty mod list. These results do not establish how full Forge clients or real modpacks behave. The interruption test covers a disconnect before the registry acknowledgement. Disconnects after completion is queued, proxies, online authentication and other coremods still need testing.

The [companion](../forge-1.7.10/README.md) shares the native Forge tile hooks and uses Bukkit for the actual claim lookup. Never install the native Forge protection mod at the same time. The companion remains experimental. More machines, inventory wrappers and modpacks need individual tests.
