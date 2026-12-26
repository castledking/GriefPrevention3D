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
