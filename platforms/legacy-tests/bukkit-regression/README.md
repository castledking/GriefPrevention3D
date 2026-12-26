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

In the standard run the guest shift-clicks three diamonds from a chest after restart and tries to take five more from the same open window after revocation. The owner opens the chest independently to verify the five remain. After abandonment the guest reopens it to verify exactly three in their own inventory. Spigot 1.8.8, Paper, Purpur and Folia 1.21.11 passed this check. The separate Folia region and concurrency scenarios keep their own fixtures.

A failed assertion or timeout gives a nonzero exit code. The printed temporary directory contains the disposable world, `initial.log`, `restart.log` and `clients.log` for diagnosis. Remove that directory after reviewing the logs. These checks cover specific Bukkit regressions. They do not establish complete protection coverage or verify rendering in a graphical client.

## Folia region changes

First run the ordinary test with Folia and GP3D alone. Keep its printed temporary directory for the second run. Use the same Folia build and a full Java 21 JDK with `java`, `javac` and `jar` in the same directory.

```sh
folia=/path/to/folia-1.21.11.jar
java=/path/to/jdk21/bin/java
node "$runner" 1.21.11 "$folia" "$plugin" "$eula" "$java"
control=/path/to/printed/gp3d-bukkit-XXXXXX
node "$runner" 1.21.11 "$folia" "$plugin" "$eula" "$java" --folia-regions "$control/libraries"
node "$runner" 1.21.11 "$folia" "$plugin" "$eula" "$java" --folia-concurrent "$control/libraries"
```

The second run compiles a read-only test plugin against the control server's libraries and installs it only in the new disposable server. Its console command samples `Bukkit.isOwnedByCurrentRegion` on each player's entity scheduler. Both samples must report ownership of the scheduled player. Each must also report ownership of the other player when together and no ownership of the other player when apart. Look for paired `[RegionProbe]` lines with matching sample numbers in each server log.

The two players take turns moving 8,192 blocks along both horizontal axes and opening an unclaimed chest. The owner grants container trust, grants build trust and revokes trust while the guest is away. The guest attempts the claimed chest and armor stand while the owner is away. Both players disconnect in separate regions, rejoin there after a restart and meet again to check the persisted equipment and permissions.

A repeat exposed a delayed visualization reading an old region after the owner teleported while the guest kept the original chunk loaded. GP3D now rechecks the viewer's world and ownership of the original center on the scheduled tick. It checks the chunk of each marker independently. [Regression tests](../../../src/test/java/com/griefprevention/visualization/RegionVisualizationTest.java) simulate lost ownership between ticks and a loaded neighboring chunk outside the region. Both sequential region runs passed after the fix.

## Concurrent Folia claims

The third run uses the probe to hold paired commands or trust events for up to one second on a disposable server. The gate checks that two different threads each own just their local player. Never install the probe on a public server. The clients create separate claims, grant and revoke each other's container access and abandon both claims. For each trust operation the probe requires two distinct claim IDs.

Next, both players request radius 1,024 at positions 2,048 blocks apart on each horizontal axis. The two squares share only column (1124, 1124). Previously the command tried to read the surface of an unowned chunk and failed Folia's thread check. GP3D now samples the player's local surface when the far corner belongs to another region. Standard claims still cover the full column. Automatic depth scans only inspect loaded chunks owned by the current region.

Exactly one request must succeed and one must report an overlap. Both players then test a chest on the shared column. Only the winner may open it. The runner restarts with one claim, checks the same owner and denial, then verifies access after abandonment.

On 2026-12-25 the GP3D-only control, sequential region test and concurrent test passed on Folia 1.21.11 build 14 and Java 21 with Universal 19.3.9 (SHA-256 `c3c5df5cb2a805cad92b8330f1ed529c8d20b45610441fc167edf04f99850da2`). The sequential test confirmed nine separate-region and nine shared-region samples. The control suite also passed on Spigot 1.8.8, Paper 1.21.11 build 133 and Purpur 1.21.11 build 2568. Simultaneous mutations of an existing shared claim and high player counts remain untested.
