# Universal Bukkit regression

Run the same two-player check against Spigot 1.8.8 (Java 8) and Paper, Purpur or Folia 1.21.11 (Java 21). Supply your own trusted server JARs, a built GP3D Universal JAR and an existing `eula.txt` for a Minecraft EULA you have already accepted. The runner copies the EULA into each new test directory. It never accepts it for you. Paper may download its required Minecraft server files on first launch.

From the repository root, with a recent Node.js and npm installed, set the paths below to your local files. The protocol library stays outside the repository.

```sh
tools=$(mktemp -d)
npm install --prefix "$tools" --ignore-scripts --no-audit --no-fund minecraft-protocol@1.68.0
export NODE_PATH="$tools/node_modules"
runner=platforms/legacy-tests/bukkit-regression/smoke.cjs
plugin=build/libs/GriefPrevention3D-Universal-19.3.9.jar
eula=/path/to/accepted/eula.txt

node "$runner" 1.8.8 /path/to/spigot-1.8.8.jar "$plugin" "$eula" /path/to/jdk8/bin/java
node "$runner" 1.21.11 /path/to/paper-1.21.11.jar "$plugin" "$eula" /path/to/jdk21/bin/java
```

Each invocation starts a fresh offline server on a dynamically selected `127.0.0.1` port. It grants 500 bonus blocks to the owner and uses the default English messages and claim costs. Two protocol clients create a claim and test chest access and precise armor stand interactions before and after container and build trust. The runner restarts the server, verifies persisted equipment and permissions, revokes access, resizes with a golden shovel, inspects ownership with a stick and abandons the claim.

Append `--player-3d` to a standard Node run to create an 11×11×5 lower claim with a second owner's 5×5×5 claim directly above it. The test repeats the trust, inventory, entity and restart checks, then extends and abandons the lower claim and verifies the upper owner's balance. The Python 26.x scenario below also tests shovel creation and changing the settings while the server is running.

In the standard run the guest shift-clicks three diamonds from a chest after restart and tries to take five more from the same open window after revocation. The owner opens the chest independently to verify the five remain. After abandonment the guest reopens it to verify exactly three in their own inventory. Spigot 1.8.8, Paper, Purpur and Folia 1.21.11 passed this check. The separate Folia region and concurrency scenarios keep their own fixtures.

The initial teleport loads the home chunk. Previously the test tried to fill a floor spanning four chunks. Paper could report an unloaded position and later disconnect the player for floating. The runner now fills a 13 × 13 floor entirely inside the destination chunk and requires the server to confirm all 169 blocks before placing the chest. Flight settings remain unchanged.

On 2026-12-26 the [1.7.10 combat, siege and lightning fixes](../../bukkit-1.7.10/README.md) passed the modern regression suite with Bukkit SHA-256 `1ba6e8f48843d45f462409fc67b31306dd00b076d67373bf368e693df0d04617`. Spigot 1.8.8, Paper 1.21.11 build 133, Purpur 1.21.11 build 2568 and Folia 1.21.11 build 14 all passed the standard two-client run and restart. Folia also passed both region tests. These runs checked the existing modern scenarios. The actual lightning and siege probes ran on 1.7.10.

A failed assertion or timeout gives a nonzero exit code. The printed temporary directory contains the disposable world, `initial.log`, `restart.log` and `clients.log` for diagnosis. Remove that directory after reviewing the logs. These checks cover specific Bukkit regressions. They do not establish complete protection coverage or verify rendering in a graphical client.

## Addon and shovel regressions

For a local compatibility check, supply the two addon source trees and a previously released JAR. Run Gradle with JDK 21 and the standalone [class file comparison](CheckAddonApi.java) with JDK 25.

```sh
./gradlew :jar :test :checkLegacyCompatibility :checkAddonCompatibility \
  -PgpFlagsRepo=/path/to/GPFlags -PgpExpansionRepo=/path/to/GPExpansion
/path/to/jdk25/bin/java platforms/legacy-tests/bukkit-regression/CheckAddonApi.java \
  /path/to/GriefPrevention3D-Universal-19.3.9.jar build/libs/GriefPrevention3D.jar
```

Check that both optional addon compilation tasks ran. The comparison reads the Bukkit packages without starting a server. It requires each baseline public class to keep its flags, superclass, direct interfaces and public or protected declarations, including JVM field and return types. Additions are allowed. A changed declaration needs review even when the change is source compatible. This check cannot verify event order, behavior or third-party use of private internals.

On 2026-12-28 the Bukkit build with SHA-256 `e39658d916aad106cd946cb7cba25eb514b6d4ba7c98249b1b9ecc3b1c50e7fc` retained all 280 classes and 2,901 members checked from 19.3.9. It also retained all 283 classes and 2,954 members of the preceding v20 build (`20e86e9ba191`) and added nine members for older addons. A control that changed a field and a protected return type from `ArrayList` to `List` failed on both descriptors.

Two older differences deserve separate treatment.

- Against 19.3.6–19.3.8, the strict check reports a changed interface list and a moved `PlayerEventHandler.onPlayerInteractAtEntity`. The method is inherited from `ArmorStandInteraction` so 1.7.10 can load the handler. Java 8 callers compiled against each of 19.3.6–19.3.9 invoked it successfully on both 19.3.9 and v20. Reflection using `getDeclaredMethod` only sees methods declared directly on the class.
- The seven scroll methods from 19.3.6 are available again. An unchanged Java 8 caller compiled against 19.3.6 produced 165,588 matching geometry results. Current sessions retain free targeting. The old `Messages.ScrollResizeStartCorner` and `MessageKey.SCROLL_RESIZE_START_CORNER` fields point to the current localized instruction. This restores compiled field reads and preserves the current enum ordering. The old names are unavailable to `Enum.valueOf` and source-level enum switch labels. The strict comparison with 19.3.6 still reports the change in enum field flags.

Run the [scroll probe](ScrollAddonProbe.java) from the repository root with Java 8. Keep only one plugin JAR on each runtime classpath so an older copy cannot supply missing members.

```sh
set -eu
out=$(mktemp -d)
old=/path/to/GriefPrevention3D-Universal-19.3.6.jar
javac -proc:none -cp "$old" -d "$out" platforms/legacy-tests/bukkit-regression/ScrollAddonProbe.java
java -cp "$out:$old" ScrollAddonProbe >"$out/baseline"
java -cp "$out:build/libs/GriefPrevention3D.jar" ScrollAddonProbe >"$out/candidate"
cmp "$out/baseline" "$out/candidate"
```

| Check | Observed result |
| --- | --- |
| Command and shovel tests | The original refactor matched all 18 creation outcomes. The permission correction below applies to every creation route. Both interaction paths matched the baseline on 2,070 shaped resize proposals each. Tests exercised cancellable creation, subdivision and resize starts with main, off-hand and legacy hand input. Cancellation left no new selection or markers. |
| PaperSpigot 1.7.10 ab9e48b | A Java 8 probe compiled against 19.3.9 ran unchanged. It read `managers` and child lists, received the selected claim, cancelled exactly one shovel resize, re-registered and read the persisted claim after restart. |
| GPExpansion on Paper 1.21.11 build 133 | The snapshot fix passed both as an isolated change on the 1.2.9 source tree and with the 1.2.10 development changes. Each run used three starts, nine re-registrations and 24 completion requests. Both `/claim` and `/land` returned the same snapshot ID. With restoration enabled, expiry and eviction each restored all 46,464 blocks in a test rental. Four exterior markers stayed intact. An independent read of the saved chunk confirmed the result. |
| Two-player regression runs | CraftBukkit, Spigot, PaperSpigot and Crucible 5.4 on 1.7.10, Spigot 1.8.8, and Paper, Purpur and Folia 1.21.11 passed gameplay and restart. Folia also passed separate-region and concurrent claim and resize runs. Thermos 57 and 58 used the dedicated Thermos build. Paper 26.4.1 passed standard, glow and shaped volume runs including cross-boundary double chests. |

Update GPExpansion together with GP3D for snapshot execution through root aliases. GP3D can remove a legacy proxy even if its equality check fails, but the old GPExpansion proxy cannot consume the command context. The updated proxy also accepts the earlier positional callback. Native commands keep priority. Addon-only argument completion requires an exact subcommand advertised to that sender on that root.

**Creation permission.** On 19.3.9 and the preceding v20 build, a non-operator with `griefprevention.claims` could create land with bare `/claim` even when `griefprevention.createclaims` was denied. The shared creation action now checks that node before looking up the world or claim data. The classic executor, bare command, radius, explicit create, translated command and configured fallback have regression tests. On Paper 1.21.11 the player could still use `/claim list`, received a denial on all three default creation routes and successfully used bare `/claim` after the grant. The [1.7.10 probe](../../bukkit-1.7.10/README.md#what-the-checks-establish) verifies that denials leave claim blocks unchanged.

**Snapshot administration.** Earlier GPExpansion builds let a non-owner with `griefprevention.restoresnapshot` list all snapshot IDs and delete another owner's snapshot. GPExpansion commit `bd284cb` limits that node to owned claims and their subdivisions. Global access requires both `griefprevention.restoresnapshot` and `griefprevention.admin`. Update GPExpansion before delegating the snapshot node.

On Paper 1.21.11 an ordinary guest with the snapshot node saw no foreign IDs in listings or completion packets, including in wilderness. Removal of a known foreign ID failed. The owner could remove a snapshot from wilderness. The same guest with both nodes could list, complete and remove another owner's snapshot. We tested `/claim` and the `/land` alias with Bukkit permission attachments and disposable rental records. The test called the rental reset handlers directly, without processing payments or waiting for a scheduled expiry.

These were isolated offline protocol clients and targeted addon probes. Graphical rendering, authenticated login and arbitrary third-party addons remain separate checks.

## 20.0.0+paper candidate

On 2026-12-26, the staged JAR with SHA-256 `a569db8f9b52ce9718fe81c7a4fc1a7f30a075d6d2fd4a34f0235902018e6871` passed the following two-player gameplay and restart checks. The servers ran on isolated local networks with protocol clients. No online authentication or external plugins were tested.

| Server | Evidence on this JAR |
| --- | --- |
| [PaperSpigot 1.7.10](../../bukkit-1.7.10/README.md) ab9e48b | The first run hit a broken pipe on owner disconnect after resizing. An unchanged retry passed both boots and 49 probe checks, including claim kits, lightning, ignition, lava, siege, inventory windows, storage minecarts and hopper configuration reload. |
| Spigot 1.8.8, Paper 1.21.11 build 133, Purpur 1.21.11 build 2568, Folia 1.21.11 build 14 | Each passed the standard run, including persisted trust, armor stand interactions, private investigation, resize, abandonment and item counts after revoking open chest access. The guest retained three diamonds and the chest retained five. |
| Folia 1.21.11 build 14 | The sequential test recorded nine samples with both players in one region and nine with them in separate regions. The concurrency test observed two region threads. Revoking the manager stopped a pending grant and the revoked access stayed denied after restart. |
| Paper 26.4.1 build 91 | The standard and glow suites passed across four boots. Seven glow checkpoints verified 12 private markers, immediate changes via `/gpglow`, `/claim glow` and `/claimglow`, and saved preferences after restart. |

The offline environment blocked Mojang key refreshes, and the initial Folia run stopped on the runner's console error check. The supplemental 1.21.11 runs kept that diagnostic in the raw logs and excluded only that refresh error from the console check. Paper 133 also needed `-Dpaper.disableStartupVersionCheck=true` after the first run stopped on its update check. The first Folia concurrency attempts had a single scheduler thread and a floating-player disconnect. The passing fixture exposed CPU topology and used two region threads.

## Paper 26.4.1

This opt-in check uses Python 3, Java 25 and the local [26.x protocol client](../modern/client26.py). Point it at a trusted Paper 26.4.1 directory containing `server.jar`, `cache/mojang_26.4.1.jar`, `plugins/GriefPrevention3D.jar` and your previously accepted `eula.txt`. Only those four files are copied. The test binds a new server to loopback, uses default English settings and deletes its temporary world on exit. Redirect output to retain both server logs.

```sh
python3 -B platforms/legacy-tests/bukkit-regression/paper26.py \
  --server-dir "/path/to/Paper 26.4.1 Server" --java /path/to/jdk25/bin/java
```

Both starts must enable GP3D. Two players check access to a chest before claiming, after denial and after container trust. They reconnect after restart to verify trust persists, then test revocation, extension with a golden shovel, the claim block refund and access after abandonment. Look for both `PASS` lines and a zero exit code.

Add `--vertical` to test the ceiling of a 3D administrative claim with `PistonMovement: EVERYWHERE_SIMPLE`. Use `--vertical EVERYWHERE` to repeat in precise mode. Simple mode must leave the blocked piston in place. Precise mode must remove it. The operator uses `/3dac` and two shovel clicks, then loses operator status. The server powers two downward-facing sticky pistons and releases water above the ceiling. One piston pushes stone and the other extends empty before attempting to pull stone upward. Matching wilderness machines must move the stone and water. Repeat after restart with the saved claim.

On December 28 the previous JAR (`e39658d9`) failed the first ceiling check after the wilderness controls passed. The corrected JAR (`4d0eb10d`) passed all three movements in both modes before and after restart, plus the standard, glow and shaped volume suites on Paper 26.4.1 build 91. See the [1.7.10 probe](../../bukkit-1.7.10/README.md#vertical-movement) for the stacked owner and lava cases.

Add `--glow` to the Paper 26.4.1 command to test live changes and persistence. On build 91 a second player toggled global glow while the owner held an active visualization. Personal changes, the saved opt-out on restart, and all twelve private marker positions passed the [packet checks](../modern/README.md#refreshing-active-glow). The same build restored nearby markers when entering shaped mode.

The owner gets the shovel and stick from `/claimkit`. The default one-day cooldown must also apply to `/claim kit` and survive restart. With one slot free, the guest must receive neither item and incur no cooldown. The test reloads invalid, empty and custom kits in the disposable world, then checks that a zero delay permits both commands back to back.

### Waterlogging at claim boundaries

For [#19](https://github.com/castledking/GriefPrevention3D/issues/19), add `--waterlogging` to the Paper 26.4.1 command or use `--waterlogging purpur` with a Purpur 26.3 directory and `cache/mojang_26.3.jar`.

Two non-operators test a claim spanning X 95–105. Clicking the outer face of stone at X 105 should place a water source at X 106. With a bottom stone brick slab at the same spot, the guest must keep their water and the slab must stay dry, both without trust and with container trust. At X 94 the guest can waterlog and drain a slab even when looking at it from inside the claim.

The owner grants build trust and the server restarts. The guest must now be able to waterlog the protected slab. Revoking trust must prevent draining it, and restoring trust must allow it. The test checks the block states and held buckets on the server.

### Glow marker cleanup

For [#18](https://github.com/castledking/GriefPrevention3D/issues/18), run the same command with `--glow-cleanup` on Paper 26.4.1 or `--glow-cleanup canvas` on Canvas 26.3. For Canvas, supply that server's directory with `cache/mojang_26.3.jar`. Both runs use disposable worlds with glow and anti-cheat compatibility enabled.

The first player keeps the claim loaded while its owner teleports away and disconnects. All twelve GP3D displays must disappear from the server. The test then saves a marker with the old GP3D tags and a control display with only a partial tag match. Only the control should survive loading the chunk after restart. Finally, the owner inspects the claim, teleports to X 5000 and Z 5000, verifies the chunk unloaded, and returns before the one-minute timeout. The first stick click back must draw twelve fresh glowing markers.

### Player-owned 3D main claims

Add `--player-3d` to the Paper 26.4.1 command or use `--player-3d purpur` with a Purpur 26.3 server directory. Two players without operator status each start with 1,000 claim blocks. On both boots the shared [client scenario](../modern/client26.py) checks a downward piston and falling water against the ceiling between owners, with controls for movement inside one claim and water outside both. The test checks the default denial, enables `GriefPrevention.Claims.Allow3DClaims` in the temporary world and reloads the configuration. It checks the five-block minimum on each axis, the ordinary 100-block minimum for 2D claims and a request costing 25 blocks over budget. It rejects a one-layer overlap and creates a 5 × 5 × 5 claim. With both `AllowBasicClaims` and `Allow3DClaims` set to `false`, the second owner uses `/claim create 5 5` to claim the next five layers. Each owner must have 975 blocks left. Vertical extensions must keep the same cost, respect the minimum height and stop before reaching another owner.

The players open chests on either side of the shared boundary at Y −56 and −55. The test checks private access, container trust across restart, revocation and independent refunds. It also checks overlap in both directions between a full-height 11 × 10 rectangle and a 3D claim. Finally, one player switches modes with `/3dbasicclaims`, `/3dclaims`, `/basicclaims3d` and `/3dc`, then uses two golden shovel clicks to make a 5 × 5 × 5 main claim. The other player claims the space above it.

The clients switch to volume pricing with `/gpreload` and check both claim list entries and balances. They verify that creation and extension each fail when 25 blocks short, an exact-budget resize succeeds, abandonment refunds the full charge and a 2D rectangle keeps its original price. Switching back reprices the existing floors.

With glow enabled, the first claim spans Y −60 through −56 above a flat surface at Y −61. After restart, mushroom pillars reach the lower claim's ceiling and the upper claim's floor at opposite corners. The first player sneaks and clicks with a stick to show both claims. The test compares fake blocks and glowing displays against real glowstone and gold block states from the same server. It expects 8 glowstone corners and 24 gold markers for one claim, then 16 corners and 48 gold markers together. The second client must receive none of the preview blocks or displays.

After restart the test checks that the shovel, `/basicclaims`, `/claim` and the radius command all use 3D mode when required. It allows six layers under a six-block cap, rejects a seventh on creation and extension, and verifies that older columns and taller claims keep their protection without gaining space.

Use `--first-chest` or `--first-chest purpur` to test automatic protection separately. The owner places a survival chest. The test verifies the saved 9 × 9 × 5 bounds, denies a second owner access, rejects one layer of overlap and accepts an adjacent claim. Both owners recover 81 claim blocks on abandonment after restart.

### Vehicle damage and container trust

Use `--vehicles` or `--vehicles purpur` for the [issue #20](https://github.com/castledking/GriefPrevention3D/issues/20) regression. A guest with container trust opens a chest minecart and attempts to damage it, a boat and a horse. Each target must survive until the guest receives build trust. The server then restarts with `VehiclesRequireBuildTrust: false` and repeats the attacks with container trust alone.

### Shaped 3D subdivisions

Add `--volume` to the Paper 26.4.1 command for a separate two-player run. The disposable server enables shaped subdivisions and starts each player with 1,000 claim blocks. The guest first opens chests at the future denial positions to prove they are within reach.

On 2026-12-26 the development JAR with SHA-256 `d7ebe2a94567ad2d339782f354502ba032576e407418e2b214d9419e260f9059` passed on Paper 26.4.1 build 91 with Java 25. The owner used `/3dssc` and a golden shovel to close an L at Y −61. Clicking outside the outline at Y −58 set the ceiling. One held-slot change during `/sr` raised it to −57. The owner received 12 corner and 28 side markers at the expected coordinates both times. The guest received none of those markers. These checks inspect packets and do not verify graphical rendering.

Subdivision-only container trust opened chests on both faces and inside the volume. The notch and blocks immediately above and below stayed protected. The same decisions held after restart, and revocation denied access again. The owner then used `/claim mode 3dshaped` to draw a single layer at Y −56 with the same outline. Granting container trust there opened its chest while the chest one block below stayed protected.

The same development JAR also passed the standard two-player restart suites on PaperSpigot 1.7.10 and Spigot 1.8.8, and both Folia 1.21.11 region suites in the offline setup above. Those regression runs cover existing gameplay. The shaped-volume scenario itself ran on Paper 26.4.1.

### Double chests across a subdivision

The `--volume` scenario enables `GriefPrevention.Claims.HoppersRequireBuildTrust` in its disposable configuration. On Paper 26.4.1 build 91, a double chest at Y −58 and Z 98 had one half inside the L at X 100 and the other in the notch at X 101. The old build let a hopper under X 100 pull a diamond from X 101. Checking both halves stopped the transfer, but the guest with container trust only inside the L could still open the combined window by clicking X 100.

The December 27 development JAR (`a3a3c068c863` SHA-256 prefix) passed before and after restart. Neither hopper position could pull from the opposite half, the diamond stayed in its source slot and the guest received no window. A double chest entirely inside the L allowed both opening and transfer. Two touching single chests kept their independent permissions. [Unit tests](../../../src/test/java/me/ryanhamshire/GriefPrevention/ShapedVolumeTest.java) also check pushes, disabling transfer checks and resizing the subdivision to include both halves.

The same JAR passed the two-player restart suites on PaperSpigot 1.7.10 ab9e48b, Spigot 1.8.8, Paper 1.21.11 build 133, Purpur 1.21.11 build 2568 and Folia 1.21.11 build 14. The new hopper scenario ran on Paper 26.4.1. PaperSpigot's existing probe checks both transfer directions with Bukkit events.

## Folia region changes

First run the ordinary test with Folia and GP3D alone. Keep its printed temporary directory for the second run. Use the same Folia build and a full Java 21 JDK with `java`, `javac` and `jar` in the same directory.

```sh
folia=/path/to/folia-1.21.11.jar
java=/path/to/jdk21/bin/java
node "$runner" 1.21.11 "$folia" "$plugin" "$eula" "$java"
control=/path/to/printed/gp3d-bukkit-XXXXXX
node "$runner" 1.21.11 "$folia" "$plugin" "$eula" "$java" --folia-regions "$control/libraries"
node "$runner" 1.21.11 "$folia" "$plugin" "$eula" "$java" --folia-concurrent "$control/libraries"
node "$runner" 1.21.11 "$folia" "$plugin" "$eula" "$java" --folia-resize "$control/libraries"
```

The second run compiles a read-only test plugin against the control server's libraries and installs it only in the new disposable server. Its console command samples `Bukkit.isOwnedByCurrentRegion` on each player's entity scheduler. Both samples must report ownership of the scheduled player. Each must also report ownership of the other player when together and no ownership of the other player when apart. Look for paired `[RegionProbe]` lines with matching sample numbers in each server log.

The two players take turns moving 8,192 blocks along both horizontal axes and opening an unclaimed chest. The owner grants container trust, grants build trust and revokes trust while the guest is away. The guest attempts the claimed chest and armor stand while the owner is away. Both players disconnect in separate regions, rejoin there after a restart and meet again to check the persisted equipment and permissions.

A repeat exposed a delayed visualization reading an old region after the owner teleported while the guest kept the original chunk loaded. GP3D now rechecks the viewer's world and ownership of the original center on the scheduled tick. It checks the chunk of each marker independently. [Regression tests](../../../src/test/java/com/griefprevention/visualization/RegionVisualizationTest.java) simulate lost ownership between ticks and a loaded neighboring chunk outside the region. Both sequential region runs passed after the fix.

## Concurrent Folia claims

The third run uses the probe to hold paired commands or trust events for up to one second on a disposable server. The gate checks that two different threads each own just their local player. Never install the probe on a public server. The clients create separate claims, grant and revoke each other's container access and abandon both claims. For each trust operation the probe requires two distinct claim IDs.

Next, both players request radius 2,048 at positions 4,096 blocks apart on each horizontal axis. The two squares share only column (2148, 2148). Previously the command tried to read the surface of an unowned chunk and failed Folia's thread check. GP3D now samples the player's local surface when the far corner belongs to another region. Standard claims still cover the full column. Automatic depth scans only inspect loaded chunks owned by the current region.

Exactly one request must succeed and one must report an overlap. Both players then test a chest on the shared column. Only the winner may open it.

On 2026-12-25 the GP3D-only control, sequential region test and original concurrent test (radius 1,024) passed on Folia 1.21.11 build 14 and Java 21 with Universal 19.3.9 (SHA-256 `c3c5df5cb2a805cad92b8330f1ed529c8d20b45610441fc167edf04f99850da2`). The sequential test confirmed nine separate-region and nine shared-region samples. The control suite also passed on Spigot 1.8.8, Paper 1.21.11 build 133 and Purpur 1.21.11 build 2568.

### Concurrent trust changes on one claim

The larger radius keeps the center and corner in distinct Folia regions. The test requires both event handlers to reach the probe on different region threads with the same claim ID. The owner grants management to the second player. The owner and manager then grant public access and the manager's individual container trust concurrently. The owner checks both grants and the separate management entry with `/trustlist`.

Next, the manager requests container trust again while the owner runs `/untrust` on that manager. The probe holds the manager's pending event until the owner's next scheduled tick confirms the revocation command returned. The unpatched server accepted the pending grant and opened the chest. GP3D now rechecks native authority and ownership while applying trust changes under the datastore lock. It dispatches addon events outside the lock. The former manager must receive a denial, be unable to open the chest and fail to grant public container trust. After a restart, only public access remains, the owner can use the chest, and the former manager gains access only after abandonment.

On 2026-12-26 the Bukkit JAR (SHA-256 `9aa238b296083819b4843cbed375eef67bec421ef6d3ff102827bed42955df6a`) passed all three two-client tests on Folia 1.21.11 build 14 with Java 21, including six dedicated server starts. The sequential test again recorded nine paired observations in separate regions and nine together. The concurrent test recorded two distinct threads and one claim ID for both the permitted grants and the manager's removal.

The [command tests](../../../src/test/java/me/ryanhamshire/GriefPrevention/TrustCommandPermissionTest.java) also cover revocation during a pending removal, promotion of its target, inactive claims, an ownership change during a global grant and an addon granting management through the permission event. Changes to external addon permissions during a command and high player counts remain unverified.

### Concurrent resizes on one claim

Run `--folia-resize` on a disposable server with at least two region threads. The fixture temporarily
grants operator rights to the guest and uses `/ignoreclaims`. Both players run `/extendclaim 1`
against the same 4,097-block-wide square. The probe waits inside the staff member's resize event
until the owner's eastward extension has returned on a different thread. A stale southward
extension previously replaced the eastward extension in the saved claim.

On Folia 1.21.11 build 14 the owner kept the new column at X 2149 and the staff member received
a retry message. With operator rights and ignore mode removed, the guest could open the control
chest at X 2151 and could no longer open the chest at X 2149. Both decisions survived restart.
Abandonment restored access. The [shaped resize tests](../../../src/test/java/me/ryanhamshire/GriefPrevention/ShapedVolumeTest.java)
also check stale previews after a change of owner or a different polygon with identical bounding coordinates.
The protocol test covers concurrent rectangle extensions. Concurrent polygon edits still need a live run.
