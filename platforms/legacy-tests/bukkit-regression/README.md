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

A failed assertion or timeout gives a nonzero exit code. The printed temporary directory contains the disposable world, `initial.log`, `restart.log` and `clients.log` for diagnosis. Remove that directory after reviewing the logs. These checks cover specific Bukkit regressions. They do not establish complete protection coverage or verify rendering in a graphical client.

## Folia region changes

First run the ordinary test with Folia and GP3D alone. Keep its printed temporary directory for the second run. Use the same Folia build and a full Java 21 JDK with `java`, `javac` and `jar` in the same directory.

```sh
folia=/path/to/folia-1.21.11.jar
java=/path/to/jdk21/bin/java
node "$runner" 1.21.11 "$folia" "$plugin" "$eula" "$java"
control=/path/to/printed/gp3d-bukkit-XXXXXX
node "$runner" 1.21.11 "$folia" "$plugin" "$eula" "$java" --folia-regions "$control/libraries"
```

The second run compiles a read-only test plugin against the control server's libraries and installs it only in the new disposable server. Its console command samples `Bukkit.isOwnedByCurrentRegion` on each player's entity scheduler. Both samples must report ownership of the scheduled player. Each must also report ownership of the other player when together and no ownership of the other player when apart. Look for paired `[RegionProbe]` lines with matching sample numbers in each server log.

The two players take turns moving 8,192 blocks along both horizontal axes and opening an unclaimed chest. The owner grants container trust, grants build trust and revokes trust while the guest is away. The guest attempts the claimed chest and armor stand while the owner is away. Both players disconnect in separate regions, rejoin there after a restart and meet again to check the persisted equipment and permissions.

On 2026-12-25 the GP3D-only control and the region test both passed on Folia 1.21.11 build 14 and Java 21 with Universal 19.3.9 (SHA-256 `473f13ac52a5ab4ffa3647608a60ec20b35f5b159eed8c0c21f31840d787e643`). Across the two boots, both schedulers confirmed nine separate-region and nine shared-region samples. Neither run logged a thread, event or linkage error. This exercises sequential interactions across region changes. Concurrent edits to the same claim and higher player counts remain untested.
