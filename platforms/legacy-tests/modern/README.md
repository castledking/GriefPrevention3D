# Loopback checks for 26.2 through 26.4.1

For these four releases `smoke.py` uses [client26.py](client26.py), a minimal Python standard-library client. Earlier releases still use [client.cjs](client.cjs) and minecraft-protocol. The Python client handles only the login, configuration, teleport, command and system chat packets needed by the smoke test. It requires no player account or client installation.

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

Each client run requires a successful `/claim create 5` reply, a complete stop, one claim loaded on restart, then a second connection and a `/claimslist` reply showing 879 remaining blocks out of 1000. The 11×11 claim costs 121 blocks. `--boot-only` skips both player connections and the restart. Neither test verifies full protection coverage.

When adding a release, check its server's `version.json` protocol number and the packet registrations in `ConfigurationProtocols` and `GameProtocols`. Check the teleport acknowledgement structure too. Starting with 26.3 it carries the absolute position and rotation as well as the teleport ID.
