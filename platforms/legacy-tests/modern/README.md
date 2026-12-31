# Modern loader loopback checks

For 26.2 through 26.4.1 `smoke.py` uses [client26.py](client26.py), a minimal Python standard-library client. Earlier releases use [client.cjs](client.cjs) and need Node.js with `minecraft-protocol` 1.68.0 and `minecraft-data` 3.120.0. Set `NODE_PATH` to the test dependencies as shown in the [matrix instructions](../../LEGACY-PLATFORMS.md) before running the Gradle tasks. The Python client handles login, configuration, teleports, commands, system chat and the chest and block interactions in the protection test. It requires no player account or client installation.

Use JDK 25, a built Universal JAR and an existing local Gradle dedicated server cache with its accepted `eula.txt`. Pass the matching Fabric cache to Quilt. The harness creates a temporary world under `build/modern-client-test/` and binds the offline server and client to `127.0.0.1`. It disables the whitelist in this disposable server for the Python client checks. The server uses its normal compression threshold unless you pass `--no-compression`. The Quilt path can download the pinned installer and loader dependencies.

From the repository root, adjust these paths to match your build and installed server versions.

```sh
test=platforms/legacy-tests/modern/smoke.py
jar=build/libs/GriefPrevention3D-Universal-19.3.9.jar
java=/path/to/jdk-25/bin/java
cache="$HOME/.gradle/caches/griefprevention3d"

python3 -B "$test" 26.4.1 "$jar" --java "$java" --platform fabric \
  --server-dir "$cache/fabric-servers/26.4.1-loader0.20.1"
python3 -B "$test" 26.2 "$jar" --java "$java" --platform neoforge \
  --server-dir "$cache/neoforge-servers/26.2-26.2.0.95"
python3 -B "$test" 26.3 "$jar" --java "$java" --platform quilt --loader 0.30.2 \
  --server-dir "$cache/fabric-servers/26.3-loader0.19.3"
```

Each client run requires a successful `/claim create 5` reply, a complete stop, one claim loaded on restart, then a second connection and a `/claimslist` reply showing 879 remaining blocks out of 1000. The 11×11 claim costs 121 blocks. `--boot-only` skips both player connections and the restart.

## Player-owned 3D main claims

Add `--player-3d` to the `smoke.py` command for a packaged adapter. On 26.3, 26.4 and 26.4.1 two non-op protocol clients run the same scenario as Paper and Purpur. They verify the default-off gate, aliases, independent floors, both creation methods, overlap, footprint and volume pricing on reload, exact-budget and over-budget edits, trust, revocation, resizing, restart, refunds and protection after disabling creation. On each boot, a downward piston and falling water must stop at the lower owner’s ceiling. A second piston pushes inside the upper claim and water falls in wilderness as controls. For Quilt 26.4.x use the ranged Quilt JAR with `--quilt-standalone`.

The two-player test also disables basic claims while leaving `Allow3DClaims` off. It verifies the default shovel, implicit height on commands, persistence of the settings, old columns, reduction of oversized claims and an inclusive six-block height cap on creation and resize.

On versions using the Node client, this option runs a shorter single-player check. It enables the setting, selects the mode through both command paths, checks minimum height and 25-block cost, restarts, rejects an overlapping column, and replaces the refunded volume with a 12×10 rectangle. These runs do not test two-player interaction on those versions.

## Vehicle damage and container trust

On 26.3, 26.4 and 26.4.1, add `--vehicles` for the same two-player [vehicle protection check](../bukkit-regression/README.md#vehicle-damage-and-container-trust) used on Paper and Purpur. The test covers both settings across a restart. For Quilt 26.4.x use `--quilt-standalone`.

## Shaped subdivisions

Use the normal packaged Fabric and NeoForge JARs and the standalone Quilt build. The adapter-only
Fabric development JAR omits the command resources that the test requires. For a fully local Quilt run,
pass a prepared Quilt 26.4.1 directory containing its accepted EULA, server JAR, libraries, launcher and
launcher properties. The test copies only those files into the temporary world.

```sh
./gradlew --offline -PlegacyPlatforms=true splitFabricJar splitNeoForgeJar :quilt-26.4:jar
python3 -B "$test" 26.4.1 build/intermediates/split/fabric/GriefPrevention3D-Fabric-20.0.0.jar \
  --java "$java" --platform fabric --shaped-subdivisions --server-dir "$cache/fabric-servers/26.4.1-loader0.20.1"
python3 -B "$test" 26.3 build/intermediates/split/neoforge/GriefPrevention3D-NeoForge-20.0.0.jar \
  --java "$java" --platform neoforge --shaped-subdivisions --server-dir "$cache/neoforge-servers/26.3-26.3.0.118"
python3 -B "$test" 26.4.1 platforms/quilt-26.4/build/libs/GriefPrevention3D-Quilt-26.4-20.0.0.jar \
  --java "$java" --platform quilt --quilt-standalone --shaped-subdivisions --server-dir /path/to/installed/quilt
```

Two players exercise `/3dssc`, `/3dshapedsubdivideclaims` and `/claim mode 3dshaped`. They check
wilderness and nonowner denial, cancel with the shovel and with `/basicclaims`, draw an L and select
its height from outside the outline. A wheel packet raises the ceiling by one. Sixteen single-chest interactions
check the guest's access before and after trust changes, on both faces, in the notch and immediately
outside the height range across restart. The second boot also checks `/ssc` and a 2D subdivision in
the notch. Both shutdowns check the stored polygon and height limits.

### Double chests across a subdivision

On both boots the guest can open only the trusted one of two touching single chests. With build trust
inside the L, the guest can open a double chest there. Clicking the trusted half must never open a
window when the other half sits in the untrusted notch. The guest tries each chest empty-handed and
while holding stone so the normal block placement check passes on the trusted side. With both
halves trusted, the guest shift-clicks three diamonds out of the second half. The owner revokes trust
while the menu is open. A second shift-click must leave all five remaining diamonds in the chest.

The disposable shaped test enables `HoppersRequireBuildTrust`. A hopper below either half must pull
an emerald from the opposite half inside the L. Across the boundary the emerald must remain in the
chest and the hopper must stay empty.

Before the fix, all three loaders exposed the combined window. A separate check found that shift-clicks
still left both stacks intact. The following local 20.0.0 builds passed the checks above and the restart.

| Minecraft | Loader | JAR SHA-256 prefix |
| --- | --- | --- |
| 26.4.1 | Fabric 0.20.1 | `fef9326d9ba63ef3` |
| 26.4.1 | Quilt 0.31.0-beta.9 | `0fd2da549b8062f6` |
| 26.3 | NeoForge 26.3.0.118 | `4c7d06e8ba67c60d` |

## Nested subdivisions

Use the three commands above with `--nested-subdivisions` in place of `--shaped-subdivisions`.
The two clients create an 11 × 11 claim and a rectangular 3D subdivision, grant the guest container
access there and confirm that nesting starts disabled. The fixture enables `AllowNestedSubClaims` via
`/gpreload`, draws a nested L on the parent's floor, checks refusal of an overlapping sibling and
raises the nested ceiling by one with the mouse wheel. It exercises local grants and revocation,
then disables nesting before the restart. The owner must delete the leaf before `/abandonclaim`
can remove its parent. Both deletions must leave the root's 879 available blocks unchanged.

The run checks the saved tree after each stop and 21 chest interactions per loader. These include
the shared floor, the changed ceiling, the L's notch, the surrounding claim and the spaces exposed
by deletion. Fabric and standalone Quilt 26.4.1 and NeoForge 26.3.0.118 passed on local development
builds. The protocol run covers two levels. The shared repository tests cover storage at depth 16,
rejection of depth 17, staff restrictions and parent/child resize constraints. Other versions and
third-party mod interactions still need separate checks.

## Refreshing active glow

Use `--glow` with the matching server cache on 26.3, 26.4 or 26.4.1. The test follows two protocol clients on a real server, including one restart. The owner creates an 11 × 11 claim. Staff enables global glow, the owner opts out, and staff disables and reenables it. On restart a stick click starts a new inspection. Personal glow then turns on and the global toggle turns it off.

Each step checks all twelve positions, the clientbound entity IDs and glowing flags, and an observer who must see no markers or transient display spawns. There is no extra click during a toggle. Fabric and Quilt 26.4.1 and NeoForge 26.3 passed with staged 20.0.0 JARs. These checks cover packets and persistence. They do not measure the rendered appearance on the client.

## Claim kits

Add `--claim-kit` to a regular client run with a 20.0.0 build containing the kit commands. A non-operator requests `/claimkit`, then uses `/claim kit` to check the shared cooldown before and after restart. The older Node client checks command replies. On 26.2 through 26.4.1 the Python client also checks player-only use, exact inventory contents, independent player cooldowns and a failed delivery with only one empty slot. The guest must be able to retry immediately after clearing their inventory.

The Python test then changes the disposable server’s configuration, aliases and messages with `/gpreload`. It checks that the client receives `/gettools` in the refreshed commands packet and that the server accepts both `/gettools` and `/claim tools`. It also checks rejection of a missing modded item, an empty kit, a zero-second cooldown, and a custom kit that must combine two entries with an existing stack, preserve a customized item and split two shovels into separate slots. The expected unknown-item error in the server log belongs to this test.

```sh
python3 -B "$test" 26.4.1 build/experimental/split/GriefPrevention3D-Fabric-20.0.0.jar \
  --java "$java" --platform fabric --claim-kit \
  --server-dir "$cache/fabric-servers/26.4.1-loader0.20.1"
```

## Earlier Quilt releases

[The matrix](results.csv) also records client and restart checks with Quilt 0.30.2 on 1.14.4, 1.15.2, 1.16.5, 1.17.1, 1.18.2 and 1.19.4. Each used Universal unchanged and the Fabric API from that release’s Gradle server cache. The first three ran on Java 8, the next three on Java 17. The pinned Quilt installer itself requires Java 17 or later. Set its JVM separately when using Java 8 and install the Node client as described in the [matrix instructions](../../LEGACY-PLATFORMS.md#build-and-verification).

```sh
python3 -B "$test" 1.14.4 "$jar" --platform quilt --loader 0.30.2 \
  --java /path/to/jdk8/bin/java --installer-java /path/to/jdk21/bin/java \
  --server-dir "$cache/fabric-servers/1.14.4-loader0.19.3"
```

## Pre-1.17 chest transactions

The older adapter reads the menu's slots as a Java list. Its descriptor changed in 1.17. A dedicated test uses two vanilla clients with the older click protocol. It creates a claim, grants container trust, restarts, shift-clicks three diamonds and revokes trust while the menu remains open. The next click must close that window. The owner independently checks the remaining five diamonds. After abandonment the guest verifies exactly three in their inventory.

The split Fabric JAR passed on Fabric 0.19.3 with Minecraft 1.14, 1.14.4, 1.15.2 and 1.16.5 and on Quilt 0.30.2 with 1.14.4 and 1.16.5. Use Java 8 and the [Node dependencies](../../LEGACY-PLATFORMS.md#build-and-verification) from the same checkout.

```sh
fabric=build/experimental/split/GriefPrevention3D-Fabric-19.3.9.jar
python3 -B "$test" 1.14 "$fabric" --platform fabric --java /path/to/jdk8/bin/java --menu
python3 -B "$test" 1.16.5 "$fabric" --platform quilt --loader 0.30.2 --menu \
  --java /path/to/jdk8/bin/java --installer-java /path/to/jdk21/bin/java
```

## Two-player protection

Add `--protection` to a client command above to run the following checks with two non-operator clients on 26.2–26.4.1.

1. The guest opens an unclaimed chest and breaks a torch. The console replaces the torch.
2. The owner claims both blocks. The guest receives a denial and no chest screen. The owner opens the chest.
3. The owner grants `/containertrust`. The guest opens the chest but cannot break the torch. Both checks repeat after a full restart.
4. The owner grants `/trust`. The guest breaks the torch. After the console replaces it and the owner runs `/untrust`, both actions are denied. The owner can still open the chest.
5. The owner abandons the claim and recovers all 1,000 blocks. The guest opens the chest and breaks the torch again.

Twice the guest holds a chest open across a change in access. Before claim creation and again before revocation after restart, the guest shift-clicks three diamonds out, then tries to take five more with the original window ID. The server must retain five in slot 1, leave slot 0 empty and remove exactly three diamonds from the guest during cleanup. On the Fabric 26.4.1 control build the guest took all eight. The shared fix checks block-backed slots at server-side click processing, including both halves of a double inventory. The live 26.x test uses a single chest. Arbitrary inventory wrappers still need separate tests.

The clients use normal protocol actions and GP3D commands. The console prepares the test area and checks the world. Successful chest access requires a chest screen packet. An unexpected screen fails the test. GP3D limits repeated denial messages, so after a rejected transfer the client waits for the matching action acknowledgement and a second command reply while checking that no screen opens. Each torch attempt requires its own acknowledgement and a server-side `execute if block` check for torch or air.

On 26.4 and 26.4.1 the guest also attacks a cow and tries to take boots from an armor stand. The test client acknowledges chunk batches, reads the server's entity IDs at the fixture locations and sends normal attack and interact packets. The cow must retain full health without trust and take damage with container trust. Boots must stay on the stand with container trust, including after restart. After build trust, the boots must leave the stand and appear in the guest's hand. All checks use server state.

The disposable protection world disables block drops. A dropped torch can end up in the guest's hand and turn a chest click into a build attempt. The harness verifies an empty main hand after the first torch break and again on restart.

The protection run also checks the eastern edge of the 11×11 claim at x=105 before and after restart. It keeps the test chunks loaded and waits for a completed 50-tick sprint before sampling the world.

- One powered piston must move stone from x=104 to x=105. A second must remain retracted with its stone at x=105 and air at x=106 under the default claims-only rule.
- In a three-block channel, water at x=106 must flow to x=107 and stop at the claim. Once the owner abandons the claim, it must also flow to x=105.
- Primed TNT above the boundary must appear, detonate and destroy glass at x=106. The adjacent glass at x=105 must survive until the test repeats after abandonment. The flat world's sea level is −63. The disposable protection config sets `BlockSurfaceOtherExplosions: false` so global surface protection cannot mask a missing claim check.

The disposable world explicitly sets `Claims.HoppersRequireBuildTrust` to true. A diamond stack of three overlaps the collector from the adjacent block. The test checks both directions across the claim edge for hoppers, and inward from the claim into a stationary hopper minecart outside. Each collector must leave the diamonds intact and collect a local iron stack. A separate hopper tries to push emeralds into a claimed chest. After abandonment all transfers must succeed. Add `--allow-cross-claim-hoppers` to `--protection` to check the normal false setting throughout.

On 26.4 and 26.4.1 the guest opens a storage minecart at x=106.5 and takes three emeralds. The console gives it horizontal velocity and the cart brakes on an unpowered rail at x=104. The second shift-click uses the original window. Five emeralds must stay in the cart without trust. After restart, container trust must allow the guest to take all eight. The test checks both inventories on the server.

Use the NeoForge split for client tests. `checkModernClients` runs the split with `--neo-ranged` on NeoForge and keeps Universal for Fabric. For repeated logins and the held beta builds see the [login tests](../../neoforge-26.4-compat/README.md).

```sh
neo=build/experimental/split/GriefPrevention3D-NeoForge-20.0.0.jar
python3 -B "$test" 26.4.1 "$neo" --java "$java" --platform neoforge --neo-ranged --protection \
  --server-dir "$cache/neoforge-servers/26.4.1-26.4.1.5-beta"
```

On 1.20.5, 1.20.6, 1.21 and 1.21.1 the test client corrects a stale banner recipe ID in `minecraft-data` 3.120.0 before compiling the codec. Both boots require a complete recipe packet with a correctly decoded decorated pot. The NeoForge runs verified 1,175 recipes in 99,290 bytes on protocol 766 and 1,290 in 108,271 bytes on 767. The old mapping failed this check even when claim creation succeeded.

### Recorded results

On 2026-12-25 all ten combinations with loader versions below passed both phases on Java 25 with Universal 19.3.9 (SHA-256 `473f13ac52a5ab4ffa3647608a60ec20b35f5b159eed8c0c21f31840d787e643`). Each run verified eight chest interactions and six torch attempts across two boots. Fabric 26.4.1 also passed the default single-player check.

| Minecraft | Fabric Loader | NeoForge | Quilt Loader | Fabric API on Fabric and Quilt |
| --- | --- | --- | --- | --- |
| 26.2 | 0.19.3 | 26.2.0.95 | 0.30.2 | 0.161.0+26.2 |
| 26.3 | 0.19.3 | 26.3.0.118 | 0.30.2 | 0.161.0+26.3 |
| 26.4 | 0.20.1 | 26.4.0.4-beta | [Blocked](../../LEGACY-PLATFORMS.md#modern-regressions-and-quilt) | 0.169.3+26.4 |
| 26.4.1 | 0.20.1 | 26.4.1.5-beta | [Blocked](../../LEGACY-PLATFORMS.md#modern-regressions-and-quilt) | 0.170.1+26.4.1 |

The expanded entity checks passed on 26.4 and 26.4.1 using Fabric, NeoForge with `--nio`, and [standalone Quilt](../../quilt-26.4/README.md). For this pair of releases the blocked Quilt entries above apply to Universal plus Fabric API. Standalone Quilt 0.31.0-beta.9 loads GP3D without Fabric API. The two additional [matrix rows](results.csv) record client evidence separately. Static member linkage remains untested on Quilt.

```sh
./gradlew -PlegacyPlatforms=true :quilt-26.4:checkQuiltServers
python3 -B "$test" 26.4.1 platforms/quilt-26.4/build/libs/GriefPrevention3D-Quilt-26.4-19.3.9.jar \
  --platform quilt --loader 0.31.0-beta.9 --quilt-standalone --protection --java "$java" \
  --server-dir "$cache/fabric-servers/26.4.1-loader0.20.1"
```

### Boundary checks on 2026-12-25–26

These follow-up runs used Java 25.0.5.1, the loaders above and an isolated copy of Universal 19.3.9 (SHA-256 `c3c5df5cb2a805cad92b8330f1ed529c8d20b45610441fc167edf04f99850da2`). Each pass includes two boots, two players, the piston, water and TNT checks, then water and TNT again after abandonment.

| Minecraft | Fabric | NeoForge |
| --- | --- | --- |
| 26.2 | Passed | Passed |
| 26.3 | Passed after isolating the empty-hand check | Passed |
| 26.4 | Passed | Passed with `--no-compression`. With default compression both transports passed the first boot and failed during restart login. |
| 26.4.1 | Passed | Passed with default transport and with `--nio`. Separate login controls still failed. |

An earlier Fabric 26.3 restart received a build denial when the guest expected a chest screen. The empty-hand check isolates container permissions from held-item placement rules. After adding it, Fabric 26.3, Fabric 26.4.1 and NeoForge 26.2 passed again or completed the previously blocked run. The other results predate that fixture change. This round did not exercise Quilt, fire spread, automation or modded inventories. Successful gameplay runs leave NeoForge login stability open.

### Separate artifacts on 2026-12-26

Two more passes used the [separate candidates](../../LEGACY-PLATFORMS.md#packaging-and-release-policy). The first used JDK 25 for Gradle, the second used JDK 21. All servers ran on Java 25 with default compression and transport. Each run started with a new world. Fabric used the Fabric candidate and NeoForge used the NeoForge candidate. Quilt used the Fabric candidate with Fabric API through 26.3 and the standalone Quilt build for 26.4 and 26.4.1.

| Host | Minecraft | First pass | Second pass |
| --- | --- | --- | --- |
| Fabric, Quilt | 26.2, 26.3, 26.4, 26.4.1 | All eight passed | All eight passed |
| NeoForge | 26.2, 26.3 | Both passed | Both passed |
| NeoForge | 26.4 | Passed | Login failed on restart |
| NeoForge | 26.4.1 | Login failed on initial boot | Passed |

Each of the 22 completed sessions verified both sets of claimed boundary checks plus water and TNT after abandonment. Both failures logged a duplicate `neoforge:vanilla_filter` handler. A separate 26.4.1 run with compression disabled passed the first boot's gameplay and failed on restart with the same error. These runs do not establish a relationship between the Gradle JVM and the login failure. The empty-mod controls below also failed.

The second pass used the following SHA-256 hashes. The [verification task](../split.py) writes fresh hashes for each build.

| Artifact | SHA-256 |
| --- | --- |
| Fabric | `af87c18edcfaf3aafeac743232e9fe297cd7db5bcebe86ad610d0e4852491c8d` |
| NeoForge | `98970e8c6d894181addf532c972bf81eeab248730165d27d5bb1c07750a69e3c` |
| Standalone Quilt | `8bc529fd2e21930c3f6862fe6d7e0d7e28c4143de0bfea2ba1ee8d2061171106` |

### Open-window reruns

The 2026-12-26 run verified both access changes in all 13 configurations. Fabric and Quilt each passed 26.2, 26.3, 26.4 and 26.4.1. NeoForge passed 26.2 and 26.3 and three 26.4.x betas with the [login companion](../../neoforge-26.4-compat/README.md). This includes the piston, water and TNT checks and, where available, the entity checks. The split Fabric and NeoForge JARs were used except for the two 26.4.x Quilt runs, which used the standalone adapter.

| JAR | SHA-256 |
| --- | --- |
| Fabric split | `93f9736b718e3e15483797c6b109edcfd2c296a05de64bd615a22179067a79f4` |
| NeoForge split | `d34269029e68c8c563c280c685ae672e853438ac459fb6a03cfe5ed2f55f5bcb` |
| Quilt standalone | `0f5a8832eaa3b3dbb8b58f2d318dd1a9b0f80e5cad2626a3f7fa53fe3d6a0144` |
| Universal for separate boot and linkage tests | `cfa084e40bb60e86bfd23ea88a1b684b426485172332709514087e4b0ed6ab19` |

### Moving inventories and pickup results

The 2026-12-26 Fabric 26.4.1 controls collected the overlapping diamonds and let a guest take the second stack from the moving cart. With the shared fixes all 13 protection and restart profiles passed. All exercised hopper pickup and chest transfer. Seven 26.4.x profiles also exercised the moving chest cart. Separate permissive runs passed on Fabric 26.4.1 and NeoForge 26.3.

| Artifact | Profiles | SHA-256 |
| --- | --- | --- |
| Fabric split | Fabric 26.2–26.4.1 and Quilt 26.2–26.3 | `fcc705c20bdd3298ae3c3bb01062f98286870976afbbc1b4d8a5fc39212a1f5c` |
| Quilt standalone | 26.4, 26.4.1 | `d12d63dbf7d14eb0bfebd795b1c540c2d6781679269a4b5716d8111c6941d58b` |
| NeoForge split | 26.2, 26.3 | `1b63a199e33636d229cda1b0af2b9514d88f2c0db269dc9325395649f36db6de` |
| Experimental NeoForge standalone | 26.4.0.4-beta, 26.4.0.34-beta, 26.4.1.5-beta | `a9c6c29ad70502f1b009905509b8a9d1bb7ef6b8d2133c203a528902a86256da` |

For the independent linkage and boot pass the Universal JAR was `5b31ff4c034fb6f22a09d46b8a2d0a57269eb9bf6254062e88e6805bd27dc1c7`, built before the separate Bukkit minecart change. All 72 Fabric and NeoForge targets passed linkage, Mixin checks and GP3D status. NeoForge 1.21.2 (21.2.1-beta) timed out on process exit once after reporting all dimensions saved. Three individual runs then exited cleanly. The cause of that timeout remains unknown.

### NeoForge login control

Both NeoForge betas intermittently failed during vanilla client configuration with duplicate or missing `neoforge:vanilla_filter` handlers. On 26.4.1.5-beta the failure reproduced with an empty mods directory on both the default transport and Java NIO. The latter completed a full protection run, then failed during a separate repeated-login control. Changing transport does not reliably resolve this. The Linux debug appender also reports an unrelated optional BSD `kqueue` probe. Keep login stability open.

In the follow-up control the Python client selected the matching vanilla core pack and used the default compression threshold. With no mods installed, 26.2 and 26.3 completed all ten pairs each. Both 26.4 and 26.4.1 failed on pair two, with a missing filter on 26.4 and a duplicate on 26.4.1. On 26.4.1 the `--nio --no-compression` control failed on pair eight. These are offline protocol-client observations. A stock graphical client remains untested here.

Use the two commands below to distinguish gameplay from connection stability. The control runs up to ten pairs of logins with no GP3D JAR, checks the online count and stops at the first failure. It waits for both logout messages before querying the empty player list because the server can close a socket before removing the player. Omit `--nio` to use the server's default transport.

```sh
neo=build/experimental/split/GriefPrevention3D-NeoForge-20.0.0.jar
python3 -B "$test" 26.4.1 "$neo" --platform neoforge --java "$java" --neo-ranged --protection --nio
python3 -B "$test" 26.4.1 --platform neoforge --java "$java" --login-control --nio
```

The follow-up experiment used three NeoForge builds, including 26.4.0.34-beta. Each failed with no mods and again with GP3D alone. With the [isolated login companion](../../neoforge-26.4-compat/README.md), all 360 pairs completed across four configurations. Use `--login-pairs N` with the split and `--neo-ranged`. For a companion control use `--neo-compat <jar>` alone or with the unmodified NeoForgeBase JAR. The split rejects the companion. The runner checks the server thread and event loop registration messages on each boot with the companion. Keep `--login-control` empty for comparison. These tests leave the production version holds in place.

For simultaneous logins add `--concurrent-pairs 5` to launch ten clients together. Select a batch size of one through five pairs that divides the requested pair count. The runner waits for all connections in a batch, verifies the full player list and observes all disconnects before reusing the names. The [ranged NeoForge experiment](../../neoforge-26.4-compat/README.md#ranged-build-and-simultaneous-logins) adds `--neo-ranged` to check the filter decision against the installed loader. Enabled builds must show enough registrations on both threads for the requested clients. A skipped build must have no registrations. All three empty controls reproduced the failure, while the ranged build completed 720 simultaneous-batch logins across four network configurations.

### Returning players and trust changes

To keep two players active during a Fabric, standalone Quilt or NeoForge protection run, use `--protection --churn-pairs 30 --concurrent-pairs 5`. On each boot six batches of ten extra clients log in while the owner grants and revokes container trust. The guest opens the chest, attempts to break the protected torch and verifies the chest stays closed after revocation. Each batch must reach twelve players and return to two. Both residents must then log out cleanly. See the [mixed gameplay results](../../neoforge-26.4-compat/README.md#logins-during-protected-gameplay).

Add `--rejoin-trust` to follow two returning visitors through three batches. The number of batches must be a multiple of three. The runner checks arrivals and departures by name and waits for all visitors to leave before reusing their names. The first visitor tries to break the protected torch in every batch.

On 26.4 and 26.4.1 both visitors also walk one eighth of a block before the chest checks in each batch. The server checks each player's starting coordinates after the setup teleport. The client sends a position packet and waits for a `/claimslist` reply on that connection. The server must then find that player within 0.001 blocks of the new position. A `moved too quickly!` or `moved wrongly!` warning anywhere in a reconnect run on these versions fails the test.

1. The first visitor must receive a chest denial. After the owner grants container trust, that visitor takes three diamonds. The second visitor must receive a denial.
2. The first visitor reconnects with the three diamonds and can still open the chest. The second visitor still cannot. After both leave, the owner revokes the first visitor's grant and gives container trust to the second.
3. The first visitor reconnects and must receive a fresh denial. The second takes the five remaining diamonds. The test checks both inventory totals and the empty chest. The owner revokes the second grant after logout.

For a longer run use `--churn-pairs 180 --concurrent-pairs 5 --rejoin-trust` with `--protection`. This repeats the sequence twelve times per boot. See [sustained reconnect results](../../neoforge-26.4-compat/README.md#sustained-reconnects-and-inventory-transfers).

For a second comparison, pass the **same JAR** with `--normal-startup` in place of `--neo-ranged` or `--neo-standalone`. This run omits the verification JVM property, which otherwise forces early class loading and additional console writes during login. The normal run still checks GP3D startup, the same interactions and clean logout. It rejects verification output. Keep the diagnostic run as well to verify that the filter actually ran. See the [isolated standalone tests](../../neoforge-26.4-compat/README.md#reconnecting-visitors).

On Fabric and standalone Quilt, use the same pair counts and movement checks without any NeoForge flags. Pass a prepared Quilt installation to stay offline. The test copies the server JAR, launcher and libraries and creates its own temporary world. Repeat each command with `--normal-startup` to test without eager Mixin checks. Keep `--quilt-standalone` on both Quilt runs. The server must report the Quilt adapter through `gpstatus` on both boots.

```sh
fabric=build/experimental/split/GriefPrevention3D-Fabric-20.0.0.jar
quilt=platforms/quilt-26.4/build/libs/GriefPrevention3D-Quilt-26.4-20.0.0.jar
python3 -B "$test" 26.4.1 "$fabric" --java "$java" --platform fabric \
  --server-dir "$cache/fabric-servers/26.4.1-loader0.20.1" \
  --protection --churn-pairs 60 --concurrent-pairs 5 --rejoin-trust
python3 -B "$test" 26.4.1 "$quilt" --java "$java" --platform quilt \
  --quilt-standalone --server-dir /path/to/installed/quilt \
  --protection --churn-pairs 60 --concurrent-pairs 5 --rejoin-trust
```

On December 28 the Fabric split and standalone Quilt build passed this test on both 26.4 and 26.4.1. Both startup modes used Java 25, default transport and default compression. Each row covers four runs, two per Minecraft version. Each run included a full restart.

| Loader | GP3D 20.0.0 SHA-256 prefix | Joins | Departures | Trust swaps | Verified steps | Movement warnings |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Fabric 0.20.1 | `fef9326d9ba63ef3` | 976 | 976 | 32 | 192 | 0 |
| Standalone Quilt 0.31.0-beta.9 | `0fd2da549b8062f6` | 976 | 976 | 32 | 192 | 0 |

Every swap accounted for three diamonds with the first visitor and five with the second. The two residents also checked moving storage, open chests, item pickups, hoppers, a cow, an armor stand, pistons, water and TNT. These were offline clients on isolated servers. The movement checks cover short steps on level ground. Authenticated logins, graphical clients and public-server load remain unverified.

## Protocol maintenance

When adding a release, check its server's `version.json` protocol number and the packet registrations in `LoginProtocols`, `ConfigurationProtocols` and `GameProtocols`. For 26.2–26.3 the client switches framing immediately after receiving the compression threshold. For 26.4–26.4.1 it verifies the options byte in login finished and switches after sending the login acknowledgement. The client accepts only the matching Minecraft core pack and leaves loader packs to the server. Check the teleport acknowledgement structure too. Starting with 26.3 it carries the absolute position and rotation as well as the teleport ID.

For protocols 778 and 779 the client waits for the initial position and the first health update before acknowledging spawn. These servers initialize the movement baseline in `ServerGamePacketListenerImpl.tickPlayer` before `ServerPlayer.doTick` sends that health update. An immediate loopback reply can arrive while the baseline still points to the world origin. The client continues processing packets during the wait and acknowledges subsequent teleports immediately.

Run `python3 -B platforms/legacy-tests/modern/test_client26.py` to check the protocol client without a server. The tests cover both arrival orders, keep-alive and ping replies while waiting, duplicate spawn rejection, later teleports and the immediate replies on 26.2 and 26.3.
