# Modern loader loopback checks

For 26.2 through 26.4.1 `smoke.py` uses [client26.py](client26.py), a minimal Python standard-library client. Earlier releases still use [client.cjs](client.cjs) and minecraft-protocol. The Python client handles login, configuration, teleports, commands, system chat and the chest and block interactions in the protection test. It requires no player account or client installation.

Use JDK 25, a built Universal JAR and an existing local Gradle dedicated server cache with its accepted `eula.txt`. Pass the matching Fabric cache to Quilt. The harness creates a temporary world under `build/modern-client-test/` and binds the offline server and client to `127.0.0.1`. For client checks on these releases it turns off compression and the whitelist only in that disposable server. The Quilt path can download the pinned installer and loader dependencies.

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

## Earlier Quilt releases

[The matrix](results.csv) also records client and restart checks with Quilt 0.30.2 on 1.14.4, 1.15.2, 1.16.5, 1.17.1, 1.18.2 and 1.19.4. Each used Universal unchanged and the Fabric API from that release’s Gradle server cache. The first three ran on Java 8, the next three on Java 17. The pinned Quilt installer itself requires Java 17 or later. Set its JVM separately when using Java 8 and install the Node client as described in the [matrix instructions](../../LEGACY-PLATFORMS.md#build-and-verification).

```sh
python3 -B "$test" 1.14.4 "$jar" --platform quilt --loader 0.30.2 \
  --java /path/to/jdk8/bin/java --installer-java /path/to/jdk21/bin/java \
  --server-dir "$cache/fabric-servers/1.14.4-loader0.19.3"
```

## Two-player protection

Add `--protection` to a client command above to run the following checks with two non-operator clients on 26.2–26.4.1.

1. The guest opens an unclaimed chest and breaks a torch. The console replaces the torch.
2. The owner claims both blocks. The guest receives a denial and no chest screen. The owner opens the chest.
3. The owner grants `/containertrust`. The guest opens the chest but cannot break the torch. Both checks repeat after a full restart.
4. The owner grants `/trust`. The guest breaks the torch. After the console replaces it and the owner runs `/untrust`, both actions are denied. The owner can still open the chest.
5. The owner abandons the claim and recovers all 1,000 blocks. The guest opens the chest and breaks the torch again.

The clients use normal protocol actions and GP3D commands. The console prepares the test area and checks the world. Successful chest access requires a chest screen packet. An unexpected screen fails the test. GP3D limits repeated denial messages, so after revocation the client waits for the matching action acknowledgement and a second command reply while checking that no screen opens. Each torch attempt requires its own acknowledgement and a server-side `execute if block` check for torch or air.

For example, this runs the two-player check against NeoForge 26.4.1.

```sh
python3 -B "$test" 26.4.1 "$jar" --java "$java" --platform neoforge --protection \
  --server-dir "$cache/neoforge-servers/26.4.1-26.4.1.5-beta"
```

### Recorded results

On 2026-12-25 all ten combinations with loader versions below passed both phases on Java 25 with Universal 19.3.9 (SHA-256 `473f13ac52a5ab4ffa3647608a60ec20b35f5b159eed8c0c21f31840d787e643`). Each run verified eight chest interactions and six torch attempts across two boots. Fabric 26.4.1 also passed the default single-player check.

| Minecraft | Fabric Loader | NeoForge | Quilt Loader | Fabric API on Fabric and Quilt |
| --- | --- | --- | --- | --- |
| 26.2 | 0.19.3 | 26.2.0.95 | 0.30.2 | 0.161.0+26.2 |
| 26.3 | 0.19.3 | 26.3.0.118 | 0.30.2 | 0.161.0+26.3 |
| 26.4 | 0.20.1 | 26.4.0.4-beta | [Blocked](../../LEGACY-PLATFORMS.md#modern-regressions-and-quilt) | 0.169.3+26.4 |
| 26.4.1 | 0.20.1 | 26.4.1.5-beta | [Blocked](../../LEGACY-PLATFORMS.md#modern-regressions-and-quilt) | 0.170.1+26.4.1 |

NeoForge's debug file appender logged errors while probing Netty's optional BSD `kqueue` transport on Linux. Both clients connected and completed the checks on each NeoForge build. The test covers vanilla chests, instant block breaking and trust transitions. It does not exercise automation, modded inventories, entities or environmental damage. The [matrix](results.csv) keeps full protection coverage unverified.

## Protocol maintenance

When adding a release, check its server's `version.json` protocol number and the packet registrations in `ConfigurationProtocols` and `GameProtocols`. Check the teleport acknowledgement structure too. Starting with 26.3 it carries the absolute position and rotation as well as the teleport ID.
