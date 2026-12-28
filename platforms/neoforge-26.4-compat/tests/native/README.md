# Native NeoForge login and claim checks

Use disposable worlds, game directories and an isolated loopback network. Keep these test mods out of public servers, ordinary client profiles and distribution JARs. Neither fixture depends on GP3D or registers a network channel.

## Prepare the test mods

Use Java 25 and an installed NeoForge 26.4 or 26.4.1 client and matching dedicated server. Supply the installer-generated patched client JAR. Run from the repository root.

```bash
server=/path/to/neoforge-server
client=/path/to/minecraft-client-patched-26.4.1.5-beta.jar
fixture=platforms/neoforge-26.4-compat/tests/native
scratch=$(mktemp -d)
cp=$(find "$server/libraries" -name '*.jar' -type f -printf '%p:' | sed 's/:$//')
javac -proc:none -cp "$cp" -d "$scratch/server" "$fixture/server/NativeProbe.java"
javac -proc:none -cp "$client:$cp" -d "$scratch/client" "$fixture/client/NativePlayer.java"
for side in server client; do
  jar cf "$scratch/$side.jar" -C "$fixture/$side" META-INF -C "$scratch/$side" test
done
```

The server fixture reads both NeoForge connection types on login. Its listener calls the base `PlayerEvent` getter for compatibility with 26.4.0.4-beta. The client fixture sends four fixed commands from the game thread. It logs system messages as `GP3D_REPLY`. Each command waits for an empty marker file in the client's working directory. Begin with no markers.

## Exercise ownership and container trust

1. Install the NeoForge GP3D split and `server.jar` from the scratch directory in the test server's mods directory. Use a flat world with four layers of stone, spawn protection zero, and `GriefPrevention.Claims.InitialBlocks` set to 1000.
2. Launch `NeoNative` with only the client fixture in its mods directory. Optionally launch a second matching NeoForge client, `NeoHelper`, at the same time from a separate directory with no mods. Use Quick Play to join the isolated server. Connect `LegacyGuest` using the [vanilla protocol client](../../../legacy-tests/modern/client26.py) or a matching vanilla game client.
3. Require `listener=NEOFORGE registry=NEOFORGE` for each native player and `listener=OTHER registry=OTHER` for the guest in the server log. Teleport the owner to `100.5 -60 100.5` and the guest to `100.5 -60 101.5`. Place a chest at `102 -60 100`. Require the guest to open and close it.
4. Create each marker only after checking the preceding result. The guest should attempt another open after each trust change. A repeated denial may suppress chat. The protocol test waits for the block acknowledgement and flushes the connection with `/claimslist`, failing on any unexpected open screen.

| Marker | Native client command | Expected result |
| --- | --- | --- |
| `go0` | `/claim create 5` | Claim created, guest denied |
| `go1` | `/containertrust LegacyGuest` | Guest can open and close the chest |
| `go2` | `/untrust LegacyGuest` | Guest denied again |
| `go3` | `/claimslist` | 121 blocks used and 879 remaining |

5. Verify all players are still connected. Stop cleanly and keep the world and `plugins/GriefPreventionData`. Remove both fixtures. Rejoin with the same names and only GP3D on the server. Require one loaded claim, the original chest, unchanged claim data and continued denial for the guest.

For the Linux loopback tests Xvfb provided an isolated display. The client used `earlyWindowControl = false` in its temporary FML configuration and `-Drenderpearl.vulkan.allowcpudevice=true` with Mesa's software Vulkan driver. Offline service discovery, missing narrator libraries and a debug appender warning about kqueue appeared in logs. These tests did not examine graphics or authenticated accounts.
