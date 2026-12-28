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

The server fixture reads both NeoForge connection types on login. Its listener calls the base `PlayerEvent` getter for compatibility with 26.4.0.4-beta. The `GP3D_PLAY` line lists the negotiated play channels when the loader provides a payload setup. This records negotiation only. The client fixture logs system messages as `GP3D_REPLY`. Each command or mining action waits for an empty marker file in that client's working directory. Begin with no markers.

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

For a third-party mod run keep the same third-party mods on their respective sides during both starts. Compare the native player's play channels against the expected mod IDs. The vanilla protocol guest should have an empty list.

## Exercise adjacent ore with VeinMiner

Use Minecraft 26.4.1 with All-in-One VeinMiner & TreeFelle 1.2.0 on the server and both native clients. Leave the mod at its default sneak activation and vanilla break speed. Install the client fixture on both native clients, each with its own working directory. Keep the vanilla guest connected and repeat the chest sequence above. Before `go0`, teleport `NeoHelper` with `/tp NeoHelper 106.5 -60 102.5 180 24` and equip a diamond pickaxe with `/item replace entity NeoHelper weapon.mainhand with minecraft:diamond_pickaxe`. Use survival mode.

For each trial restore two coal ore blocks with `/fill 105 -60 99 106 -60 99 minecraft:coal_ore`. Let the clients receive the block updates before creating the helper marker. The fixture holds sneak, targets only the ore at x=106 and uses the normal client mining controls. Require a `GP3D_FACING` line with x=106 and `sneak=true`, then `GP3D_MINED` for that trial. Treat `GP3D_TIMEOUT` as a failure. After the mod finishes, use server-side `/execute if block` to check both positions. The target must always be air.

| Owner action in NeoNative's directory | Marker in NeoHelper's directory | Expected adjacent block at x=105 |
| --- | --- | --- |
| Before `go0` | `mine0` | Air in wilderness |
| After `go3` | `mine1` | Coal ore inside the new claim |
| `go4` sends `/trust NeoHelper` | `mine2` | Air while trusted |
| `go5` sends `/untrust NeoHelper` | `mine3` | Coal ore after revocation |

Repeat in a new world without VeinMiner as a control. All four adjacent blocks should remain coal ore.

For the restart check, save the VeinMiner world and GP3D data after `mine3`. Preserve the server's `usercache.json` as well when checking the offline owner's name. Without a cached name the denial falls back to the UUID. Relaunch the server with GP3D and VeinMiner only. Keep the owner offline and use a fresh helper directory with VeinMiner and the client fixture. Rejoin the helper and guest. Check that the guest still cannot open the chest, the adjacent ore remains and x=106 is air. Teleport the helper back to the same position and orientation, keeping the saved pickaxe. Replace only the outside ore and use the helper's `mine0` marker. Require a build denial, air at x=106 and coal ore at x=105. Compare the saved claim file before and after restart.

For the Linux loopback mining tests, give each native client its own Xvfb display. Sharing one display caused intermittent input focus loss in the wilderness control. The client used `earlyWindowControl = false` in its temporary FML configuration and `-Drenderpearl.vulkan.allowcpudevice=true` with Mesa's software Vulkan driver. Offline service discovery, missing narrator libraries and a debug appender warning about kqueue appeared in logs. These tests did not examine graphics or authenticated accounts.
