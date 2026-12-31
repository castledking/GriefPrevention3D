# Historical Fabric and Quilt servers

Install **one** server JAR in `mods/`. The Modrinth version **20.0.0+ornithe** downloads as `GriefPrevention3D.jar` and covers both generations of Ornithe mappings on Beta 1.7, 1.7.2, 1.7.3 and release 1.7.6–1.7.10. The [selector](src/ranged/java/com/griefprevention/ornithe/AdapterGate.java) reads class names before applying any mixins. Look for `[GP3D] Ornithe adapter` followed by `beta1`, `beta2`, `release1` or `release2` in the server log. Unknown or ambiguous mappings stop startup. Babric covers Beta 1.7.3. Legacy Fabric covers releases 1.7.6–1.7.10. Each has its own download.

To build the combined Ornithe JAR, run `./gradlew -PlegacyPlatforms=true :historical-fabric:checkRangedOrnithe` on JDK 21. The [packager](ranged.py) verifies all four remaps and shares one copy of the claim runtime. The following table lists the original test builds in `build/libs`, each prefixed with `GriefPrevention3D-`.

| Minecraft | Server profile | Loader tested | JAR suffix | Evidence |
| --- | --- | --- | --- | --- |
| Beta 1.7.3 | [Ornithe Gen2](https://meta.ornithemc.net/v3/versions/gen2/fabric-loader/b1.7.3/0.19.3/server/json) | Fabric 0.19.3 | `Ornithe-b1.7.3.jar` | Functional tests and restart |
| Beta 1.7.3 | [Ornithe Gen2 with custom server mappings](#ornithe-gen2-beta-on-quilt) | Quilt 0.31.0-beta.9 and 0.30.2 | `Ornithe-b1.7.3.jar` | Functional tests and restart on both loaders |
| Beta 1.7.3 | [Ornithe Gen1 server](https://meta.ornithemc.net/v3/versions/gen1/fabric-loader/b1.7.3/0.19.3/server/json) | Fabric 0.19.3 | `OrnitheGen1-b1.7.3.jar` | Functional tests and restart |
| Beta 1.7.3 | [Ornithe Gen1 server](https://meta.ornithemc.net/v3/versions/gen1/quilt-loader/b1.7.3/0.31.0-beta.9/server/json) | Quilt 0.31.0-beta.9 | `OrnitheGen1-b1.7.3.jar` | Functional tests and restart |
| Beta 1.7.3 | [Babric upstream intermediary](https://meta.babric.glass-launcher.net/v2/versions/loader/b1.7.3/0.19.3/server/json) | Fabric 0.19.3 | `Babric-b1.7.3.jar` | Functional tests and restart |
| 1.7.10 | [Ornithe Gen2](https://meta.ornithemc.net/v3/versions/gen2/fabric-loader/1.7.10/0.19.3/server/json) | Fabric 0.19.3 | `Ornithe-1.7.10.jar` | Functional tests and restart |
| 1.7.10 | [Ornithe Gen2](https://meta.ornithemc.net/v3/versions/gen2/quilt-loader/1.7.10/0.31.0-beta.9/server/json) | Quilt 0.31.0-beta.9 | `Ornithe-1.7.10.jar` | Functional tests and restart |
| 1.7.10 | [Ornithe Gen1](https://meta.ornithemc.net/v3/versions/gen1/fabric-loader/1.7.10/0.19.3/server/json) | Fabric 0.19.3 | `OrnitheGen1-1.7.10.jar` | Functional tests and restart |
| 1.7.10 | [Ornithe Gen1](https://meta.ornithemc.net/v3/versions/gen1/quilt-loader/1.7.10/0.31.0-beta.9/server/json) | Quilt 0.31.0-beta.9 | `OrnitheGen1-1.7.10.jar` | Functional tests and restart |
| 1.7.10 | [Legacy Fabric](https://meta.legacyfabric.net/v2/versions/loader/1.7.10/0.19.3) | Fabric 0.19.3 | `LegacyFabric-1.7.10.jar` | Functional tests and restart |

GitHub also offers separate Ornithe JARs with the game and generation in the filename. Pick a matching build if you need a single remap. Keep the ranged JAR out of the same `mods/` folder. Beta Gen2 on Quilt still needs the [server mapping setup](#ornithe-gen2-beta-on-quilt).

## Joining Legacy Fabric 1.7.10

Use a **release 1.7.10** client. Vanilla works on the baseline server. A Beta 1.7.3 client uses a different protocol. In isolated tests it showed “End of stream” before the server recorded a login, both with and without GP3D. To play Beta, use a matching Beta server such as Babric.

Before the minimum-size change, two vanilla 1.7.10 clients joined a local Legacy Fabric server. The owner received a kit, claimed 49 blocks and inspected the claim. After granting build trust, the other player's name appeared on the yellow row of `/trustlist`. These gameplay tests used isolated offline profiles. The online-mode controls reached authentication, which the isolated environment could not complete.

For Beta 1.7.3, the original vanilla client and server use historical Minecraft login endpoints. A stock client joined a Babric test server on loopback in offline mode. This test does not establish public authentication support. Keep offline tests isolated. A whitelist alone cannot authenticate a player name.

## Messages and language

The server copies Paper's translations to `plugins/GriefPreventionData/Lang/`. Set `GriefPrevention.Locale` in `config.yml` to the language code from a filename such as `messages_en.yml`. To customize individual messages, edit `plugins/GriefPreventionData/messages.yml` and restart. Missing keys fall back to the selected language, then English.

```yaml
Messages:
  BlockClaimed: '&bClaimed by {0}.'
  ClaimKitCooldown:
    Text: '&eNext kit in {0}.'
```

Beta splits long replies at word boundaries where possible and carries the active color into the next packet. On 1.7.10 the client chooses line breaks according to chat width. GP3D sends styled chat components so the color survives wrapping. Both versions support legacy color codes such as `&b`. The server uses the same owner message for `/claim show` and the investigation stick. `/claimslist` shows the world, coordinates, cost and remaining balance. `/trustlist` groups players by permission and includes a color key.

## Shovel modes and size limits

On Babric, Legacy Fabric and either generation of Ornithe, equip the golden shovel for about 15 ticks to see the basic or administrative mode and your balance. Right-click two opposite corners to claim land. You can aim at a distant block and right-click in the air. To resize an ordinary rectangle, click its existing corner and then the new location. Changing slots cancels unfinished selections.

| Mode | Commands | What to click |
| --- | --- | --- |
| Basic | `/basicclaims`, `/bc`, `/claim mode basic` | Opposite corners of a full-height claim |
| Player-owned 3D claim | `/3dc`, `/3dclaims`, `/3dbasicclaims`, `/basicclaims3d`, `/claim mode basic3d` | Opposite corners of a main claim, including the floor and ceiling |
| Subdivision | `/subdivideclaim`, `/subdivideclaims`, `/sc`, `/claim mode 2d` | Two corners inside a parent claim |
| 3D subdivision | `/3dsubdivideclaims`, `/3dsubdivideclaim`, `/3dsc`, `/sc3d`, `/subdivide3d`, `/3dsubdivide`, `/claim mode 3d` | Opposite corners including the intended bottom and top heights |
| Shaped | `/shapedclaim`, `/shapedclaims`, `/claim mode shaped` | Click 4–64 corners along X or Z, then click the first column again |
| Shaped subdivision | `/shapedsubdivideclaim`, `/shapedsubdivideclaims`, `/shapedsubdivide`, `/ssc`, `/claim mode shapedsubdivide` | Close a full-height outline inside a 2D parent |
| 3D shaped subdivision | `/3dssc`, `/3dshapedsubdivideclaims`, `/3dshapedsubdivideclaim`, `/shapedsubdivide3d`, `/claim mode 3dshaped` | Close the outline, then click one more block to choose the opposite height |
| 3D administrative | `/3dac`, `/3dadminclaims`, `/aclaim mode admin3d` | Two opposite corners, operators only |

In 3D shaped mode, the first corner sets one height. The other corners can follow uneven ground. After closing the outline, click any block in the same world to choose the second height. Both levels are included, and choosing the same Y makes a single layer. Use `/claim extend up 1` or `/claim extend down 1` inside the subdivision to move a face by a block. The whole volume must fit its parent and avoid sibling subdivisions. This mode requires both `AllowShapedSubClaims` and `Allow3DSubdivisions`.

### Scroll resize

Hold the configured modification tool and use `/sr` inside a shaped subdivision or while aiming at one. The other labels are `/src`, `/scrollresize`, `/scrollresizeclaim`, `/claim sr` and `/claim scrollresize`. These historical adapters currently offer scroll resizing for shaped subdivisions only.

Aim at an edge and scroll up to push it away or down to pull it closer. Inside a 3D subdivision, aim straight up or down to adjust the ceiling or floor. Only you see the preview. Right-click to save, or left-click a block, press Q or type `/sr cancel` to discard the edit. The preview expires after a minute without scrolling. The saved boundary and trust stay in effect while you preview.

On **1.7.10** the server returns your selection to the shovel after each step. **Beta 1.7.3** only sends slot changes from client to server, so the selected slot visibly moves as you scroll. Leave the shovel in its original slot. The apply click is consumed even when the new slot holds a placeable block. Select the shovel again after applying or cancelling on Beta. Jumping several slots with a number key cancels the preview.

### Investigation tool and configuration

Right-click with a stick to inspect a block nearby or at a distance. Sneak and right-click to see nearby claims around your position. The [marker rules](#player-commands) apply to both actions.

To customize these defaults, merge the keys into the existing sections of `plugins/GriefPreventionData/config.yml` and restart. Older files may omit the new keys. The two tools must be different. Distance and radius accept 1–512 blocks and preview duration accepts 1–12,000 ticks.

```yaml
GriefPrevention:
  VisualizationTicks: 200
  Claims:
    MinimumWidth: 5
    MinimumArea: 100
    AllowBasicClaims: true
    Allow3DClaims: false
    Minimum3DClaimSize: 5
    Maximum3DClaimHeight: 0
    Use2DClaimBlockCostFor3DClaims: true
    ShapedMinimumWidth: 1
    ShapedMinimumArea: 25
    Allow3DSubdivisions: true
    AllowNestedSubClaims: true
    AllowShapedClaims: true
    AllowShapedSubClaims: true
    InvestigationTool: STICK
    ModificationTool: GOLDEN_SHOVEL
    InvestigationDistance: 100
    NearbyRadius: 150
```

The 2D size checks apply to player-owned top-level rectangles. Existing small claims load unchanged. Subdivisions use the parent's land and cost no extra blocks. With default settings, `/claim` creates a 10×10 square. `/claim create 5 20` also qualifies. A 4×25 rectangle fails the width check.

Enable `Allow3DClaims` to let players claim separate floors at the same X/Z. The default `Minimum3DClaimSize` is five blocks on each axis. `/claim create 5 5 5` starts at your feet, extends four blocks above them and costs 25 claim blocks by default. Set `Use2DClaimBlockCostFor3DClaims: false` to charge for all five layers (125 blocks). The price applies to existing claims on restart and to the old `/claim 3d <radius> <height>` syntax. All players have access by default. On release servers with a custom Legacy Fabric permissions provider, grant `griefprevention.3dclaims` to eligible players.

Set `AllowBasicClaims: false` to require 3D player main claims even with `Allow3DClaims: false`. The shovel starts in 3D mode. `/claim`, `/claim <radius>` and `/claim create <width> <length>` use `Minimum3DClaimSize` for height, shifting down near the build limit. Set `Maximum3DClaimHeight: 64` to cap these claims at 64 layers including the floor and ceiling. The default `0` is unlimited. Existing full-height and oversized claims remain protected and can shrink. Admin claims and subdivisions keep their existing rules.

Run [the historical server matrix](matrix.py) with `--player-3d` to verify two owners, block breaking on opposite sides of the shared boundary, balances, restart, refunds and exclusion by full-height claims.

Fresh-install tests used a stock 1.7.10 client on Legacy Fabric and protocol 14 clients with an extended stone test area on Babric. Both rejected 7×7 and 4×25 selections without charging the player, accepted a 100-block rectangle, saved both 2D and 3D subdivisions, and rejected 24-block shapes while accepting 25. The broader protection matrix explicitly uses one-block minima for compact test plots.

## Claim kit

Operators can use `/claim kit GuestTester` or `/claimkit GuestTester` with an exact online name. Operator grants leave the recipient’s cooldown unchanged. Release 1.7.10 offers native command and kit alias completion with recipient names limited to operators. Beta has no native Tab transport.

Connected players can use `/claimkit` or `/claim kit` to get a golden shovel and a stick. Both share a per-player cooldown that survives restart. Edit the existing `GriefPrevention.Claims` section of `plugins/GriefPreventionData/config.yml` and restart the server to change the defaults.

```yaml
GriefPrevention:
  Claims:
    ClaimKit:
      - GOLDEN_SHOVEL 1
      - STICK 1
    ClaimKitDelay: 86400
```

The delay is in seconds. Use `0` for unlimited requests or `ClaimKit: []` to disable kits. Beta accepts [common tool names](../legacy-common/src/main/java/com/griefprevention/legacy/LegacyKit.java) and numeric IDs such as `"284 1"`. Minecraft 1.7.10 can also look up item registry names. An unknown item or too little inventory space cancels the whole grant. To configure extra spellings, use the [kit alias example](../poseidon/README.md#claim-kit) in `plugins/GriefPreventionData/alias.yml`.

## Ornithe Gen2 Beta on Quilt

**The stock Gen2 Beta profiles still fail before mod loading.** Empty servers using [Quilt 0.30.2](https://meta.ornithemc.net/v3/versions/gen2/quilt-loader/b1.7.3/0.30.2/server/json) and [Quilt 0.31.0-beta.9](https://meta.ornithemc.net/v3/versions/gen2/quilt-loader/b1.7.3/0.31.0-beta.9/server/json) both exited with code 1. Quilt requests `official`, while [Gen2 Calamus](https://maven.ornithemc.net/releases/net/ornithemc/calamus-intermediary-gen2/b1.7.3/) supplies `clientOfficial` and `serverOfficial`. For an unmodified server profile, choose Gen1 and its matching Gen1 JAR.

For a dedicated Gen2 server, [server_libraries.py](server_libraries.py) reads the pinned Tiny v1 mappings and exposes the server column as `official`. It preserves intermediary names and descriptors, drops client-only entries, and checks the 444 server classes against the archived server. The generated JAR in `build/quilt-beta/` contains just a manifest and mappings (444 classes, 1,751 fields and 1,352 methods). Keep it out of `mods/`. Fabric keeps the original cache. All tested Quilt profiles use the Fabric mod metadata directly.

### Existing Gen2 Quilt installation on Java 8

You can keep the installed server, loader and Calamus JARs unchanged if you can set a JVM option. Copy [server_libraries.py](server_libraries.py) and [server-libraries.lock](server-libraries.lock) together into a writable folder. The helper works offline without Gradle and checks the hashes of your vanilla Beta server and the original Gen2 Tiny v1 mappings. Use the generated option on every boot. Keep `GriefPrevention3D-Ornithe-b1.7.3.jar` in `mods/`.

The example below uses Beta 1.7.3. For Beta 1.7 or 1.7.2 pass `--game b1.7` or `--game b1.7.2` and use the corresponding Minecraft version, server and Calamus JAR throughout. The helper writes a separate mapping file for each game.

```sh
mapping=$(python3 -B ./server_libraries.py --quilt-beta-overlay ./server.jar \
    ./libraries/net/ornithemc/calamus-intermediary-gen2/b1.7.3/calamus-intermediary-gen2-b1.7.3.jar) || exit 1
/path/to/jdk8/bin/java "$mapping" -Dloader.fixPackageAccess=true -Dloader.gameVersion=b1.7.3 \
    -jar quilt-server-launch.jar nogui
```

The printed `-Xbootclasspath/a:…` argument points to the locally generated resource. Use only that class-free JAR for this option. Keep the argument together if its path contains spaces and put it before `-jar` or `-cp`. Quilt selects the first compatible mapping resource. Confirm `Loaded mapping namespaces: [intermediary, official]` in the log. Adding the generated JAR after Calamus on the regular classpath failed on both loaders.

Both pinned versions passed gameplay and restart on Linux with Java 8, using the original profile libraries and the extra option. Tests covered direct KnotServer launches and local manifest wrappers calling QuiltServerLauncher. Both wrappers also recovered after a failed first boot with the incomplete cache still present. Other launchers and managed hosts remain unverified. For OSL 0.18.0, also apply [the networking option](#beta-quilt-and-osl-networking).

### Dedicated classpath from the project

This alternative replaces Calamus on the dedicated server classpath only. It needs no extra mapping option.

To boot the mod alone in a fresh loopback directory, run from the repository root with JDK 21 for Gradle. Use a JDK 8 executable for the server.

```sh
./gradlew -Pjitpack=true -PlegacyPlatforms=true :historical-fabric:jarOrnitheBeta
module="$PWD/platforms/historical-fabric"
classpath=$(python3 -B "$module/server_libraries.py" --quilt-beta-loader 0.31.0-beta.9)
server=$(mktemp -d)
mkdir "$server/mods"
cp "$module/build/libs/GriefPrevention3D-Ornithe-b1.7.3.jar" "$server/mods/"
printf 'server-ip=127.0.0.1\n' > "$server/server.properties"
cd "$server" && /path/to/jdk8/bin/java -Dloader.fixPackageAccess=true -Dloader.gameVersion=b1.7.3 \
    -cp "$classpath" org.quiltmc.loader.impl.launch.knot.KnotServer nogui
```

Both loader versions booted and shut down cleanly with GP3D alone. In the separate gameplay matrix, each boot checks the loaded Quilt version and compares all remapped class names with Gradle's independent Tiny Remapper output from the original Tiny v2 server mappings. After preparing the matrix below, run these commands from this module to repeat both versions. The default matrix uses 0.31.0-beta.9.

```sh
python3 -B matrix.py /path/to/jdk8/bin/java --target quilt-Ornithe-b1.7.3
python3 -B matrix.py /path/to/jdk8/bin/java --target quilt-Ornithe-b1.7.3 --quilt-beta-loader 0.30.2
```

Append `--quilt-beta-overlay` to either matrix command to exercise the installed-library path. The runner keeps the original Calamus JAR on the classpath and checks the mapping namespaces on both boots. Once those inputs are cached, run `python3 -B test_server_libraries.py` for the offline installation and input validation checks.

### Beta Quilt and OSL networking

The custom Quilt server profile works without OSL. If using **OSL 0.18.0** with it, add `-Dloader.workaround.jar_copied_mods=osl-networking` to the server JVM before `-cp`. Quilt then uses a local copy of that one networking module. Use the exact name `osl-networking`. Copying only `osl-networking-impl` failed on restart. This setting does not fix stock mappings or OSL 0.28.0.

The original profile could disconnect the first player during the handshake. The Beta server interrupts its network reader each tick. On the failing boots Quilt reported `ClosedByInterruptException` while reading OSL’s `Connections` or `NotOnMainThreadException` class. With OSL alone, 11 of 12 ordinary Quilt 0.30.2 boots accepted both players. Waiting 100 ms after connecting and before sending the first packet reproduced the failure reliably.

| Java 8 control without GP3D or the fixture | Boots where both players spawned after a 100 ms delay |
| --- | ---: |
| Custom Quilt 0.30.2 and 0.31.0-beta.9, OSL 0.18.0 | 0 of 8 |
| Same Quilt loaders, no OSL | 4 of 4 |
| Fabric 0.19.3, OSL 0.18.0 | 4 of 4 |
| Same Quilt loaders, OSL 0.18.0 and local networking JAR | 8 of 8 |

With GP3D and the test fixture, both Quilt loaders reproduced the delayed handshake failure without the flag. With the local networking JAR each passed the full gameplay and restart suite twice with the delay and once with ordinary timing. The runner checks the selected networking version, first-boot copy log and the two class entries in Quilt’s cache. These loopback tests do not establish reliability on other releases.

```sh
# From platforms/historical-fabric, after preparing the fixtures below.
python3 -B matrix.py /path/to/jdk8/bin/java --target quilt-Ornithe-b1.7.3 \
    --quilt-beta-loader 0.30.2 --profile osl-0.18.0 --quilt-copy-networking --delay-beta-handshake
```

Repeat with `--quilt-beta-loader 0.31.0-beta.9`. Omit `--quilt-copy-networking` to run the failing control or omit `--delay-beta-handshake` for normal client timing.

## Ranged Ornithe verification

The 1,143,451-byte Ornithe JAR passed all 32 combinations of eight Minecraft versions, two mapping generations, and Fabric Loader 0.19.3 or Quilt Loader 0.31.0-beta.9. Beta Gen2 on Quilt used the dedicated server mappings above. The tests check the chosen adapter, create a claim, deny a guest access to a chest and grant container trust. The trust survives restart. Revocation blocks access until abandonment.

The staged release test installs each listing as `GriefPrevention3D.jar` and checks its hash and game tag against the manifest. The fresh-install suite covers default area limits, near and distant shovel clicks, subdivisions, shapes, saved balances and kit delays. The wider suite adds pistons, fluids, fire, moving inventories, projectiles, permission changes, scroll resizing, a restricted shaped child and its notch.

Both suites passed on all 32 Ornithe profiles, all five Legacy Fabric versions and Babric Beta 1.7.3. Each profile ran twice with a restart in each suite, for 152 server boots and 418 headless player sessions in total. These isolated server tests exclude public authentication and graphical rendering.

From the repository root use JDK 21 for Gradle and an existing accepted Minecraft EULA file for the release servers.

```sh
./gradlew -PlegacyPlatforms=true :stageReleaseAssets :historical-fabric:prepareHistoricalFixtures \
  :historical-fabric:betaClientClasses
python3 -B platforms/historical-fabric/matrix.py /path/to/jdk8/bin/java \
  --eula /path/to/eula.txt --release-assets build/release-assets --defaults
```

The staged matrix selects all 38 game, loader and mapping combinations. Use `--quick` for the focused checks or omit both options for the wider suite. Add `--target quilt-OrnitheGen1-1.7.6` for a single row or `--offline` for cached inputs. Use `--ranged-ornithe /path/to/GriefPrevention3D-Ornithe-20.0.0.jar` in place of `--release-assets` to test just Ornithe. Without either option the runner selects the original ten individual profiles.

## Reproduce the checks

From the repository root with JDK 21 for Gradle, a discoverable JDK 8 toolchain for servers and clients, and Python 3.

```sh
./gradlew -Pjitpack=true -PlegacyPlatforms=true :historical-fabric:build
./gradlew -Pjitpack=true -PlegacyPlatforms=true -PlegacyEula=/path/to/eula.txt :historical-fabric:checkHistoricalServers
```

The second task runs real dedicated servers. Supply your existing accepted [Minecraft EULA](https://www.minecraft.net/eula) file with `-PlegacyEula`. The runner copies it into each disposable 1.7.10 server. Beta-only probes need no such file. First use downloads pinned servers, mappings and loader dependencies. Subsequent runs can use `--offline` with a populated cache. The [Beta version manifest](https://ornithemc.net/mc-versions/gen2/version/b1.7.3.json) identifies the archived server. Minecraft classes remain in local build output.

Each row runs twice in the same disposable directory under `build/`, with a new loopback port per boot. See `server-0.log` and `server-1.log` in the printed directory. To repeat one row after preparing the matrix, run from this module, for example `python3 -B matrix.py /path/to/jdk8/bin/java --target quilt-OrnitheGen1-b1.7.3 --offline`.

* The runner checks server-only metadata, Minecraft version, Java 8 bytecode and packaging exclusions. The shipped mod loads required Mixin targets during server startup.
* Three offline protocol clients (14 or 5) play the owner, guest and operator. They join the same server, issue commands, click chests and use a stick. They check claim creation, resize, container and build trust, trust persistence across restart, revocation, deletion, 3D claims and subdivisions, concave claims, and client-only block updates. On Beta, clients ask the fixture to disconnect them and check the final disconnect packet. This avoids closing the socket while the server still writes chunk data. These are headless protocol clients. Rendering is unverified.
* Both protocol clients test `/3dssc` using the golden shovel. The player closes a six-corner L at Y=103 and clicks a block at Y=105 in the notch to set the ceiling. After container trust, the other player can open the chest at Y=104 and cannot open the one at Y=107. Removing the child removes access to the lower chest.
* The owner makes a second L-shaped child and disables trust inheritance. A player with parent build trust cannot resize it. The owner previews a higher ceiling with a real hotbar packet, cancels by mining and by command, then applies the change with a block click followed by a use-in-air packet. The fixture checks the selected slot, shovel, stone count and world blocks. The restricted child blocks the guest at Y=104 throughout the edit. Its chest at Y=106 remains accessible until apply. The notch and Y=107 remain accessible after the ceiling moves. The same checks run again after server restart and data migration before the owner removes the child and the guest regains access. All ten baseline combinations passed both boots on 2026-12-26. Additional Babric, StationAPI 2.0.0-alpha.6.5 and Legacy Fabric probes checked that only the owner saw the new gold rim at Y=106, the notch stayed open and cancelling restored the chest beneath the marker.
* The command and marker checks passed across all ten baselines, the alternate Gen2 Beta Quilt loader and seventeen optional API combinations, each with a restart. Both protocols use Paper command labels. The owner checks `/claimslist` for the resized area and `/trustlist` for the guest’s container grant. The guest can read `/claim help` but cannot create an admin claim or read the trust list. Before migration, `/gp3d show` still sent 12 markers on Ornithe Gen2 Fabric 1.7.10. The tests now require both that retired command and `/claimant show` to send no markers.
* All ten baselines, the alternate Gen2 Beta Quilt loader and seventeen optional API combinations passed the operator checks on both boots. The runner gives only `StaffTester` native operator status in the disposable server’s `ops.txt` or `ops.json`. No test command grants operator privileges. The operator lists another player’s claim, adds 12 bonus blocks, removes two and sets the accrued total to 200. The owner’s 49-block claim leaves 161 available, checked before and after restart. The guest has build trust but cannot inspect another player’s claims, list admin claims, change balances, delete the owner’s claim or enable ignore mode.
* The operator deletes a player claim, creates, lists and deletes an admin claim, then tests another player’s chest with ignore mode off, on and off again. Ignore mode cannot resize the other player’s claim. Reconnecting with operator status clears the override. After enabling it again, the operator takes three diamond blocks and issues vanilla `/deop StaffTester`. The chest must close before another click arrives. The test reuses the old window ID, verifies the three blocks returned to inventory and all five remaining blocks stayed in place, then checks that building, chest access and staff commands fail.
* Separate Ornithe Gen2 Fabric runs on Beta and 1.7.10 checked conversion to an admin claim and back, rejected a transfer confirmation after disconnect, then confirmed a fresh transfer. The new owner and guest retained chest access across restart. The former owner lost access. These conversion checks ran separately from the regular matrix.
* The original stick test on Ornithe Gen2 Fabric received a solid gold perimeter on 1.7.10 and a gold corner on Beta. Both protocols now check exact marker coordinates and materials. The 7 × 7 square has four glowstone corners and eight adjacent gold blocks, leaving the middle of each side clear. The L-shaped claim has six glowstone bends and ten gold blocks. Each two-block edge along its notch shares one gold midpoint. The 5 × 4 × 5 frame still uses 40 gold blocks.
* The owner uses a stick on the first boot and `/claim show` after restart. The guest must receive no markers. On all three shapes, the next command must restore every block ID and metadata value. The test surface includes a dip, raised corners, water and dyed wool. The Beta client reads through a final block update because that server queues updates separately from chat.
* Both protocol clients check chat text and color codes for inspection, claim balances, trust groups, kit delivery and staff actions. They reject internal claim numbers in chat and check custom kit and chest messages after moving the saved data and restarting. All ten baseline profiles passed these checks on 2026-12-26. This run excluded optional API combinations and the alternate Quilt loader.
* A separate Ornithe Gen2 Fabric 1.7.10 run left both clients idle after each square preview. All 12 original states returned automatically after 10.57 seconds for the stick and 10.64 seconds for `/claim show` after restart. The guest saw no markers.
* Protocol 5 checks wait for the server list to report a version and an empty player list. Only this readiness query may repeat. A valid status reply alone did not prevent the [1.7.10 connection race](#1710-connection-timing). The client requests the same server-initiated disconnect as the Beta client. It checks the final reason and waits for a new departure entry for that player before the next logout, rejoin or shutdown.
* On the second boot the guest opens a double chest, picks up three diamond blocks and holds them on the cursor. The owner revokes trust. The guest clicks a second stack with the old window ID. The server must have closed the menu, returned exactly three blocks to the player, cleared the cursor and left all five blocks of the second stack in place.
* The guest then opens a storage cart at X 12.25 with its centre outside the claim. After the guest takes three blocks, the fixture moves the centre to X 11.75 inside the claim. The client clicks the second stack using the same window ID. Both Ornithe Gen2 Fabric games failed this case with `window movedCart` before the fix. Without another trust edit, the server must close the menu, clear the cursor, leave the other five blocks in the cart and return three more to the player. The fixture checks all six diamond blocks across the inventory. An earlier test cleared the selected slot between transfers, but an Ornithe Gen1 Quilt save showed that vanilla had placed the first three blocks in a different slot. Both inventory scenarios passed on all ten baselines, the alternate Gen2 Beta Quilt loader and seventeen optional API combinations. The fixture positions the cart directly. Rail physics and cursor overflow remain unverified.
* A second double chest starts in wilderness. The guest opens it at X=11 and takes three diamond blocks from X=10. The owner creates a claim ending at X=10. The menu must close before the guest clicks again with the old window ID. The test checks that exactly three blocks returned to inventory and five stayed in the claimed half. After `/ct GuestTester`, the guest can open either half and take those five blocks through X=11. Revoking trust closes the menu, clears the cursor and leaves exactly eight additional blocks in the guest's inventory. Automation still requires both halves to be in the same claim.
* Before this change, Babric and Legacy Fabric both denied the trusted opener. A separate 1.7.10 control also denied a normal chest beside a claimed trapped chest. The test now requires that normal chest to open with exactly 27 storage slots plus 36 player slots while the trapped chest remains inaccessible. The split-chest checks passed through restart on all ten baselines, Babric with StationAPI 2.0.0-alpha.6.5 and Legacy Fabric with Legacy Fabric API 1.13.5. A separate Legacy Fabric control kept two stone blocks in the selected slot while verifying denial, container trust and revocation from the wilderness side.
* On both unpatched Ornithe Gen2 Fabric games, a lightning strike just outside the claim converted the claimed pig. A direct strike lit the claimed block immediately and again after the fixture cleared the first fire. The shared [lightning check](src/common/java/com/griefprevention/historical/mixin/LightningMixin.java) tests each spark destination, each later flash and each affected entity. It preserves normal lightning damage to players. The [test fixture](src/fixture/java/com/griefprevention/fixture/TestWorld.java) calls the actual bolt constructor and ticks, with a fixed seed that selects both horizontal neighbors. It checks sparks in both directions, a claimed pig, a wilderness pig and wilderness ignition. The final 28 configurations passed these checks and restart on 2026-12-26. The two Gen2 Beta Quilt runs with OSL 0.18.0 used the local networking JAR and delayed handshake. Each server’s mod and fixture matched the corresponding build output. Natural storms and modded bolts remain unverified.
* A separate test mod in `build/fixtures` stages the world and calls game methods. It checks placement, mining on both sides of 3D floors and ceilings, both arms and the notch of an L shape, boat attacks, explosion damage to boats and blocks, flowing water and fire. A non-network player copying the owner’s name or profile must fail to mine and place blocks. Never install the test mod on a shared server.
* Real arrow ticks exercise ownerless, untrusted, container-trusted and build-trusted attacks on boats, plus player damage with PvP off and on. Release 1.7.10 also checks that blocked arrows cannot ignite boats. Both versions exercise powered dispensers, piston extension, sticky pulls and ordinary retraction. A sticky piston with only its pull target inside a claim must leave the stone, head and base state intact. The ordinary piston in the same arrangement must retract.
* On unpatched 1.7.10 Ornithe Gen2 Fabric, one ownerless potion hitting a wilderness pig gave both that pig and a neighbouring claimed pig poison, jump boost and instant damage. The [splash fixture](src/fixtureRelease/java/com/griefprevention/fixture/SplashProbe.java) ticks the projectile and requires speed on both pigs. It checks the other effects independently across the rectangular edge, a volume ceiling and a shape notch. It also tests reversed healing on undead, self hits, ownerless effects on players and PvP off and on with either player outside the claim. Each 1.7.10 run requires six splash checks before restart and six after it. On 2026-12-26, all 22 release runs passed those twelve checks each, covering both Ornithe generations on both loaders and Legacy Fabric. The Gen2 Fabric baseline reproduced the original failure with the same fixture JAR.
* The splash animals are at Y 150 to keep them out of the subsequent lightning strike. Vanilla could still convert three removed wilderness pigs during the same tick, leaving zombie pigmen that interfered with other projectiles and killed test clients. The lightning probe now checks for exactly one pigman in wilderness and none in the claim. It moves the removed pig clear of later flashes and checks for repeated conversions. A failed cart run had a zombie pigman beside the displaced cart. The saved world could not establish the exact collision. The cart area now also stays clear of the earlier water test. All 22 restarted 1.7.10 worlds were free of pigmen in the checked area.
* The [impact fixture](src/fixture/java/com/griefprevention/fixture/ImpactProbe.java) reproduced claimed paintings breaking from ownerless snowballs, eggs and fireballs on both Ornithe Gen2 games. Even zero damage breaks a painting. On 1.7.10 it also reproduced small fireballs breaking paintings and setting fire inside a claim. The checks require the projectile to hit and disappear. Wilderness, build trust and the staff override allow the hit. No shooter, a guest, container trust alone, revoked trust and removal of operator status leave the claimed target intact.
* Hatching happens independently of direct damage. Both games allowed ownerless eggs and a synthetic player using the owner’s identity to hatch one or four chicks inside the claim. The adapter checks the actual chick position. The test launches an egg from the last claimed block into a wilderness wall, then reverses the direction. It checks the chick count and position for both vanilla outcomes and requires the egg to disappear.
* The same fixture forces stationary lava to ignite the air above planks. Both games previously lit a claimed block. It checks a rectangle, a 3D floor and the notch of a concave claim, with wilderness, above-ceiling and outside-notch controls. Release 1.7.10 tests both its upward and zero-step ignition paths.
* A powered piston with twelve stone blocks in wilderness must leave the whole row untouched when only its final destination is claimed. One block farther out, all twelve move. The thirteen-block control stays put under vanilla rules. These piston, projectile and lava checks passed all 28 configurations and restart on 2026-12-26.
* The 1.7.10 fixture checks hopper extraction below a 3D floor and insertion above its ceiling, access to a double chest spanning the boundary, dropper insertion, and minecarts overlapping the boundary. Each case has a permitted control. A chest cart within reach must respect the location of its centre. For loose items, both a hopper cart and a stationary hopper have a protected gold block and an accessible diamond block within reach at the same time. The game must take only the diamond block in either insertion order. A separate check exercises the pickup method directly.
* Two custom block entities in the test mod run once through the real world tick loop. One starts in a claim and one starts outside. Both try to replace a block, change metadata via the world and chunk, look up inventories through both APIs and use references acquired before the tick. They read, extract and insert items in chests, dispensers and furnaces, and write through a cached double chest. On 1.7.10 they also test brewing stands, hoppers and droppers. A subsequent player command checks the resulting world and slots. Both directions across the boundary must fail. Same-claim and wilderness-to-wilderness operations must work.
* A [test machine](src/fixture/java/com/griefprevention/fixture/RetainedMachine.java) reads seven stone and inserts five white wool into each target, keeping both stack references. The owner creates a claim around the targets. Another machine starts inside the claim and loses access when the owner shrinks it. On the next machine tick, each machine changes the stack count and wool color without calling the inventory again. Each inventory type has two protected targets, a same-claim control and a wilderness control.
* Before the fix, Babric and Legacy Fabric both let those edits reach dispensers and furnaces after either boundary change. Brewing stands and hoppers also failed on 1.7.10. The existing chest check held on both games. Each protected inventory must keep seven stone and five white wool. Both controls must contain five stone and five yellow wool. The test checks all 12 Beta or 28 release inventories again after restart.
* On 1.7.10 the fixture parks chest and hopper minecarts on separate level rails at Y=52 and Y=56, below the piston test. The carts are found through the world on both boots. The fixture checks their types, positions, rails and otherwise empty slots. It sets and checks a saved hopper cooldown to prevent loose drops from other tests changing the counts. A separate mixed pickup test exercises active hoppers.
* Before the cart fix, Legacy Fabric and Ornithe Gen1 on Quilt both let the machine remove two stone and recolor five wool in both cart types after claim creation and shrink. All five block inventories stayed protected.
* A separate [rail fixture](src/fixtureRelease/java/com/griefprevention/fixture/RailMachine.java) tests a fixed 1.7.10 claim. The machine retains a stone stack and inserts white wool before launching a chest cart or hopper cart. Vanilla moves each cart along a level track and brakes it on unpowered rails. At tick 15 the machine edits both retained stacks. Carts that traveled out of the claim or into it must keep seven stone and five white wool. Carts that stayed within the claim or entirely in wilderness must have five stone and five yellow wool. Each cart is checked outside the machine tick and again after restart.
* These checks passed before and after restart on 18 configurations, covering 228 protected inventories and 228 controls per boot. An independent read of the ten 1.7.10 Anvil saves confirmed the rail, position and exact contents of all 80 protected carts and 80 control carts after each shutdown. Half the carts traveled between the two machine operations. The runs used the ten baseline configurations, Babric with StationAPI 2.0.0-alpha.6.5, Legacy Fabric with Legacy Fabric API 1.13.5 and Ornithe Gen2 with OSL 0.18.0 on both loaders and both games. Two further 1.7.10 runs added Legacy Fabric API 1.17.1 to each OSL profile.
* On 1.7.10 the machines use the vanilla hopper insertion and loose-item pickup helpers with a single chest, a double chest, a chest minecart and a detached test tile with its own inventory implementation. The helpers must return a rejected stack intact and leave a rejected drop available. A combined inventory must reject the transfer when either half is inaccessible. The two machines exercise opposite halves.
* Both machines also schedule a custom block with no block entity. Each tries to start a callback on its own side of the boundary and one across it. The local callback attempts a block write and a chest extraction on each side. A separately queued control inside the claim signals completion. The clients verify the markers and chest contents before and after restart. On 1.7.10 the second machine uses the separate `loadScheduledTick` queue API.
* [RandomMachine](src/fixture/java/com/griefprevention/fixture/RandomMachine.java) lets the game choose actual random ticks inside and outside a claim. Each callback tries to replace stone and take a diamond block from a cached chest on both sides. An independent client command checks all four results after the callbacks return. Before the fix, Babric and Legacy Fabric replaced all four blocks and took an item from every chest. With the fix, each machine can change only its own side. Across the boundary the stone and both diamond blocks remain in place.
* [QueuedMachine](src/fixture/java/com/griefprevention/fixture/QueuedMachine.java) schedules work at X=42 and X=45 against separate blocks and chests at X=44. Shrinking the claim from radius four to three swaps which source can edit the target and take one of its two diamond blocks. Both callbacks must run exactly once, leave a local marker and produce the expected block, stack counts, item metadata and empty slots. The fixture checks these results again after restart.
* The next pair queues while the claim is smaller. Staff expands the claim, transfers it to the guest and loses permission to resize it. The server stops with both callbacks pending. The guest verifies ownership on restart and the clients check that the two outcomes have reversed. Minecraft 1.7.10 restores the original pending ticks from Anvil. Beta 1.7.3 saves the blocks but loses its tick queue. The Beta fixture verifies that the queue is empty and explicitly reschedules unfinished work from the saved blocks and markers. Mods on Beta need their own recovery mechanism.

**Machine-triggered chunk loads.** The [restart probe](src/fixture/java/com/griefprevention/fixture/LoadingMachine.java) saves a chest containing 13 diamond blocks in a distant wilderness chunk. After restart a real machine tick inside the transferred claim loads that chunk, tries to read the chest through the world and chunk APIs and attempts to replace it with an empty chest. The fixture checks the inventory outside the tick. Before the fix, Babric, Babric with StationAPI 2.0.0-alpha.6.5 and Legacy Fabric lost the contents. On 1.7.10 the probe also saves a delayed custom block tick beside the chest. The first inventory fix preserved the chest but Legacy Fabric still lost that queued update. The probe now requires both to survive. Beta does not persist scheduled ticks. On 2026-12-27, all ten base profiles plus Babric with StationAPI 2.0.0-alpha.6.5 and Legacy Fabric with API 1.13.5 passed this check and the full two-boot protocol suite.

**Minecraft 1.7.10 tick persistence.** The first fixture placed the outer source at X=46. Vanilla 1.7.10 includes the previous two columns when saving a chunk's pending updates. The neighboring chunk at (3, 6) saved a pending tick at (46, 74, 108) that subsequently ran in chunk (2, 6). On restart it ran again, even though the original callback had finished. We saw this on Legacy Fabric with and without Legacy Fabric API and on Ornithe Gen1 Fabric. The fixture now puts the outer source at X=45, still outside the claim but clear of that overlap. GP3D checks each invocation against the current boundary. It does not deduplicate vanilla ticks or guarantee exactly-once delivery.

**Random and queued machine checks.** All ten baseline configurations passed, along with Babric using StationAPI 2.0.0-alpha.6.5 and the five [Legacy Fabric API combinations](#legacy-fabric-player-permissions). Across these 16 configurations the runner verified 32 boots, 112 offline logins, 64 scheduled callbacks and 64 random-tick block and chest outcomes. The counts exclude a separate delayed-login repeat. Private mod schedulers remain unverified.

Before the tick checks, the Ornithe Fabric fixture on **both** games reported `Tile tick from 12 to 11, wrote=true, lookup=true, read=true, extracted=true` on a claimed target. The initial mixed pickup fixture on 1.7.10 also failed with the protected item first. The first drop was denied, but the permitted drop remained on the ground. The cached double chest test on Ornithe Fabric 1.7.10 then reported `Blocked machine insertion lost an item`. The hopper helper reported a successful transfer even though the protected chest refused the write. Before the scheduler checks, both Ornithe Fabric servers reported `Scheduled machine at 10,105, ran=true, wrote=true, took=true` on the claimed side. These cases are part of the regular suite.

Some vanilla 1.7.10 server logs show a Log4j appender writing to a closed stream on the shutdown thread after the world save. The affected runs saved the world and exited with status zero. An uncaught shutdown exception, linkage failure or nonzero exit still fails the run.

## 1.7.10 connection timing

The 1.7.10 TCP initializer put a connection on the server tick list before Netty assigned its channel. A server tick in that interval removed the connection as closed. The socket could still accept the handshake, but the client never received its first position. A 150 ms activation delay reproduced the failure on a server without GP3D, while the zero-delay control connected.

The [initializer hook](src/release/java/com/griefprevention/historical/mixin/RemoteChannelMixin.java) saves the original synchronized list on that connection. The [activation hook](src/release/java/com/griefprevention/historical/mixin/ConnectionMixin.java) adds it once the channel, address and initial protocol are ready. Only the 1.7.10 builds include these hooks. Login timing and authentication settings stay unchanged.

After preparing the matrix above, run from this module with an existing accepted EULA file.

```sh
python3 -B matrix.py /path/to/jdk8/bin/java --target 1.7.10 --offline \
  --delay-release-activation --eula /path/to/eula.txt
```

The test fixture waits for two network tick completions before each channel activates, guaranteeing at least one complete tick. The previous Gen2 Fabric JAR timed out before the first position. All five 1.7.10 baselines and both Gen2 loaders with `--profile osl-0.18.0-legacy-api` completed gameplay and restart. The 63 delayed connections were 14 status queries and 49 player logins. Online authentication and third-party network replacements remain unverified.

One optional Fabric run logged closed-channel errors when clients closed their own sockets. A later run with OSL 0.19.3 and Legacy Fabric API 1.18.3 logged another during logout even after the client received the disconnect packet. In that batch, shutdown began before the server logged the owner's departure on 41 of 44 boots. Waiting for each departure fixed the ordering, but a Quilt run with OSL and Legacy Fabric API still logged a closed channel. The 1.7.10 server ticks the play handler after processing incoming commands. A keepalive can therefore be queued behind a disconnect in the same tick. The test client now replies to a fresh keepalive before requesting logout, then waits for the disconnect reason and the server's departure message. The runner rejects logged assertions or closed-channel exceptions even if the process exits successfully.

A later Fabric run with OSL 0.19.3 and Legacy Fabric API 1.18.3 still reported a closed channel when staff logged out. The [test fixture](src/fixtureRelease/java/com/griefprevention/fixture/NetworkProbe.java) now schedules the requested disconnect for the end of the network tick, after all play handlers have run. The runner checks this callback for each session, as well as the final packet and departure.

The 28 gameplay profiles, seven delayed runs and four additional Gen2 Beta Quilt runs with the mapping option passed both boots, with matching server mod and fixture hashes. All 154 protocol 5 sessions across 44 starts recorded the expected disconnect reason and departure before shutdown. These checks cover orderly fixture logouts. The cause of every previous Netty error and behavior during abrupt disconnects remain unverified.

## Architecture and toolchain

The existing modern Fabric callback layer targets newer Minecraft classes and APIs. This module reuses `:legacy-common` and `:gp3d-core` for storage, account balances, trust, geometry, commands and boundary decisions. One historical server implementation owns session tracking and visualization. Small game-specific classes adapt numeric IDs, packets, signatures and mechanics. Build-time remapping handles the loader families.

* [Ornithe development](https://ornithemc.net/develop/) offers [Ploceus](https://github.com/OrnitheMC/ploceus) extensions for Loom, [Feather](https://meta.ornithemc.net/v3/versions/gen2/feather/1.7.10) names and [Calamus](https://meta.ornithemc.net/v3/versions/gen2/intermediary/b1.7.3) intermediary. We compile against each real dedicated server mapped with Gen2 and Feather build 2. A compile-time player package alias lets the two versions share imports.
* [Babric](https://babric.github.io/develop/) has its own [example project](https://github.com/babric/fabric-example-mod) using Barn names. We target the upstream Fabric Loader server profile and its Babric intermediary. Older Babric loader forks are untested. [Legacy Fabric](https://legacyfabric.net/usage.html) publishes [Yarn mappings](https://meta.legacyfabric.net/v2/versions/yarn/1.7.10) and a different intermediary.
* To avoid loading multiple Loom plugins in the main build, Gradle invokes Tiny Remapper 0.14.1 with Mixin processing. It maps the adapter from Feather to Gen2, then via original server names to each alternate intermediary. The test mod follows the same route. Only the remapped adapter and shaded legacy library ship.
* [Ornithe Standard Libraries](https://github.com/OrnitheMC/ornithe-standard-libraries), [StationAPI](https://github.com/ModificationStation/StationAPI) and the [Legacy Fabric API](https://maven.legacyfabric.net/net/legacyfabric/legacy-fabric-api/legacy-fabric-api/maven-metadata.xml) provide ecosystem-specific extension points. The current hooks use the vanilla server and loader Mixins directly. The optional smoke tests below check coexistence with specific releases. Third-party event handlers and modpacks need separate verification.

## Optional API probes

These are isolated runs with local API JARs. None is required for building or running the base matrix. Use `--target` to select a single profile, `--mod` once per API and `--library` once per additional server classpath JAR. For example, from this module after the baseline build and fixture setup, run

```sh
python3 -B matrix.py /path/to/jdk8/bin/java --target fabric-LegacyFabric-1.7.10 \
    --eula /path/to/eula.txt --mod /path/to/legacy-fabric-api-1.13.5.jar
```

Ornithe Gen2 Beta can run the pinned [OSL 0.18.0 distribution](https://modrinth.com/mod/osl/version/1WhjGgUz) on Fabric and on the [custom Quilt server classpath](#ornithe-gen2-beta-on-quilt). The runner checks that Beta's bundled Lifecycle Events `0.6.0+mcb1.3-mcb1.7.3` loaded. The standalone update for 1.7.10 is specific to that version range.

```sh
python3 -B matrix.py /path/to/jdk8/bin/java --target fabric-Ornithe-b1.7.3 --profile osl-0.18.0
python3 -B matrix.py /path/to/jdk8/bin/java --target quilt-Ornithe-b1.7.3 --profile osl-0.18.0
python3 -B matrix.py /path/to/jdk8/bin/java --target quilt-Ornithe-b1.7.3 --profile osl-0.18.0 --quilt-beta-loader 0.30.2
```

For Ornithe Gen2 1.7.10 the runner can download two optional profiles from the SHA-256 pins in [server-libraries.lock](server-libraries.lock). Run from this module after preparing the baseline matrix. Use `--offline` for a cached repeat.

```sh
python3 -B matrix.py /path/to/jdk8/bin/java --target quilt-Ornithe-1.7.10 \
    --eula /path/to/eula.txt --profile osl-0.18.0
python3 -B matrix.py /path/to/jdk8/bin/java --target quilt-Ornithe-1.7.10 \
    --eula /path/to/eula.txt --profile osl-0.18.0-legacy-api
```

Use `--target fabric-Ornithe-1.7.10` for Fabric. Both profiles install the full [OSL 0.18.0 distribution](https://modrinth.com/mod/osl/version/1WhjGgUz) alongside Ornithe’s standalone [Lifecycle Events 0.6.1](https://maven.ornithemc.net/releases/net/ornithemc/osl-gen2/lifecycle-events/0.6.1%2Bmc13w36a-mc19w07a/). The second adds [Legacy Fabric API 1.17.1](https://modrinth.com/mod/legacy-fabric-api/version/a6iSVA39). All files run unmodified with the loader’s normal dependency resolution. On each boot the runner checks the loaded IDs and versions, including `osl-lifecycle-events 0.6.1+mc13w36a-mc19w07a`. This distinguishes the selected update from the older module nested in OSL.

| Extra mod | Server profile | Observation |
| --- | --- | --- |
| [Legacy Fabric API 1.13.5](https://modrinth.com/mod/legacy-fabric-api/version/Znk9CSGQ) | Legacy Fabric 1.7.10 | Three-client suite and restart passed. See the [player permission checks and Mixin warnings](#legacy-fabric-player-permissions). |
| [OSL 0.16.3 Server](https://modrinth.com/mod/osl/version/GC9BkxIa) | Ornithe Gen1 Beta, Fabric and Quilt | Both passed the three-client suite, restart and shutdown with a strict protocol 14 decoder. |
| [OSL 0.16.3](https://modrinth.com/mod/osl/version/wbCVLcP4) | Ornithe Gen1 1.7.10, Fabric and Quilt | Both passed the three-client suite, restart and shutdown. |
| OSL 0.18.0 | Ornithe Gen2 Beta on Fabric 0.19.3 and both custom Quilt profiles | All three completed gameplay and restart with strict protocol 14 clients. Quilt has an [intermittent handshake failure and a tested launch option](#beta-quilt-and-osl-networking). All logged a class lookup warning for `C_22168528`, absent in Beta. Reproduced with OSL alone on Quilt 0.31.0-beta.9. |
| [Ornithe Standard Libraries 0.28.0](https://modrinth.com/mod/osl/version/k2srwhb5) | Ornithe Gen2 Fabric 1.7.10 | Two-client suite and restart passed. |
| OSL 0.28.0 | Ornithe Gen2 Fabric Beta | Two-client suite and restart passed with a test client that reads OSL’s packet 250 envelope. The plain protocol 14 decoder rejects that packet during login. |
| OSL 0.28.0 | Ornithe Gen2 Quilt 0.31.0-beta.9 on 1.7.10 and Beta with custom server mappings | Startup failed in OSL’s `ItemsMixinPlugin` while resolving Fabric Loader’s internal `McVersionLookup`. Reproduced without GP3D or its test mod. |
| OSL 0.18.0 plus Lifecycle Events 0.6.1, with and without Legacy Fabric API 1.17.1 | Ornithe Gen2 Fabric and Quilt 1.7.10 | All four combinations passed gameplay, restart and shutdown. See the [player permission checks and Mixin warnings](#legacy-fabric-player-permissions). |
| OSL 0.18.0 alone | Ornithe Gen2 Quilt 1.7.10 | Both client sessions and restart completed. OSL threw an exception on each shutdown, also reproduced without GP3D. |
| OSL **0.28.0** or [0.19.3](https://modrinth.com/mod/osl/version/e3cSeHZr) plus [Legacy Fabric API **1.18.3**](https://modrinth.com/mod/legacy-fabric-api/version/xmZOQGa6) | Ornithe Gen2 Fabric 1.7.10 | Both pairs passed the three-client suite, restart and shutdown. See the [player permission checks and Mixin warnings](#legacy-fabric-player-permissions). |
| OSL 0.28.0 plus [Legacy Fabric API 1.19.0](https://modrinth.com/mod/legacy-fabric-api/version/wPTx8NBq) | Ornithe Gen2 Fabric 1.7.10 | Block and item registry Mixins failed at startup, also without GP3D or its test mod. |
| OSL 0.28.0 plus [Legacy Fabric API 1.25.0 for Ornithe](https://modrinth.com/mod/legacy-fabric-api/version/mawrqsGF) | Ornithe Gen2 Fabric 1.7.10 | Startup failed in the API’s `RegistryMappingStorageMixin`. The registry sync injection matched zero targets, also without GP3D or its test mod. |
| [OSL 0.27.0](https://modrinth.com/mod/osl/version/ZiTNH2da) plus Legacy Fabric API 1.25.0 | Ornithe Gen2 Fabric 1.7.10 | Passed the registry injection, then failed in OSL’s `loadDataPacks` with a null pointer. Reproduced without GP3D or its test mod. |
| [StationAPI 2.0.0-alpha.6.5](https://maven.glass-launcher.net/releases/net/modificationstation/StationAPI/2.0.0-alpha.6.5/) | Babric Beta, Java 17 | Two-client suite and restart passed using StationAPI packet codecs. A standalone vanilla protocol 14 decoder rejects packet 254 during login. |

For Gen1 choose `--target quilt-OrnitheGen1-b1.7.3` or `--target quilt-OrnitheGen1-1.7.10`. Substitute `fabric` for `quilt` to test Fabric. Pass `--mod ornithe-standard-libraries-server-0.16.3.jar` for Beta or `--mod ornithe-standard-libraries-0.16.3.jar` for 1.7.10 and include the libraries below. [OSL 0.17.0](https://modrinth.com/mod/osl/version/J0HPCvjH) switched to Gen2. On Gen1 Beta Quilt, the 1.7.10 distribution of OSL 0.16.3 loaded only the parent and Core. The runner now checks loader listings for Core, Entrypoints, Lifecycle Events and Networking and rejects that incomplete installation.

To repeat the paired Fabric test, select `--target fabric-Ornithe-1.7.10`, pass the two Ornithe distributions separately with `--mod`, and add the classpath libraries below with `--library`. The 1.7.10 controls used fresh loopback servers with Java 8 and the same pinned loaders. Only unmodified API distributions went into `mods/` for each control. On Quilt, OSL 0.19.3 reached the startup banner but failed to load its core Mixin plugin because `McVersionLookup` was absent.

The bundled Lifecycle Events 0.6.0 invoked shutdown twice on 1.7.10. OSL’s `ConfigManagerImpl.destroy` threw `IllegalStateException` on Quilt and on Fabric with Legacy Fabric API 1.17.1. The process exited with code zero, so the runner checks the shutdown logs too. Lifecycle Events 0.6.1 checks that the server instance is still set before firing the stop event.

StationAPI replaces the vanilla chunk implementation. The machine fixture initially changed protected metadata through its `FlattenedChunk` override even with the vanilla checks active. The Babric JAR alone includes an optional Mixin for that override, block entity replacement and the StationAPI block-state write paths. The metadata case is directly tested. Without StationAPI, Fabric Loader logs a warning about the absent optional `FlattenedChunk` class. The plain Babric suite passed again with the same artifact. Other versions of StationAPI and custom world heights are unverified.

The fixture registers its custom block during block initialization, before Beta loads saved chunks or StationAPI and OSL close their registries. Delaying registration until first use left the custom block unavailable after a plain Babric restart. On StationAPI the fixture calls the public registry API. It reserves numeric ID 190 on Beta and 245 on 1.7.10 in disposable worlds.

StationAPI assigns packet types at runtime. For this probe only, three protocol clients run on a worker thread in the fixture JVM to use its loaded packet registry. All three connect over loopback TCP, submit ordinary offline logins and perform the same assertions as the baseline. This exercises server behavior with StationAPI installed. It does not establish compatibility with an unmodified client, online authentication or an independent modpack.

### Legacy Fabric player permissions

The full Legacy Fabric API 1.13.5 distribution on 1.7.10 selects permissions module `1.1.2+1.8.9`. It logs four missing Mixin targets for command statistics, execute and two sign handlers. A control boot with that distribution alone reproduced all four warnings. The remapped dedicated server lacks `class_2598$1`, `class_2164$1`, `class_224$1` and `class_224$2`. These warnings remain visible.

When the API is supplied, the runner requires both permissions modules in the loader's mod list. The [test fixture](src/fixture/java/com/griefprevention/fixture/TestWorld.java) invokes `PermissibleCommandSource.hasPermission("griefprevention.ignoreclaims")` on the connected players. The API's default provider denied the guest and allowed the operator on both boots. After `/deop StaffTester` it denied the same operator. The GP3D checks also required the open chest to close, a stale click to leave the remaining items intact and staff commands to be denied.

Those five checks passed on Legacy Fabric with API 1.13.5, Ornithe Gen2 Fabric and Quilt with API 1.17.1 and OSL 0.18.0 plus Lifecycle Events 0.6.1, and Ornithe Gen2 Fabric with API 1.18.3 paired separately with OSL 0.19.3 and 0.28.0.

A separate run with `--delay-release-activation` added to the Legacy Fabric API 1.13.5 command also passed. All seven player connections and two status checks crossed a network tick before their channels activated. Both boots completed the same protection and permission checks.

GP3D continues to use native operator checks. These tests establish compatibility with the default player permission provider only. They do not test the absent command or sign handlers, delegate GP3D permissions to the API or establish third-party permission provider support.

### Additional classpath for the probes

* With the pinned OSL profiles on Fabric 1.7.10, loading Minecraft’s bundled Log4j API together with newer Log4j Core produced a `StatusLogger.debug` linkage error. The fixture places the server’s own `log4j2.xml` and matching Mojang Authlib 1.5.13 and Gson 2.2.4 on the early classpath so Fabric finds those logging resources separately. All 53 Authlib classes and 153 Gson classes were compared byte for byte with the vanilla 1.7.10 server. These libraries stay in the test cache.
* All OSL and StationAPI runs included Log4j API and Core 2.25.3. For OSL on Fabric or Gen1 Quilt add FastUtil 8.5.19, Brigadier 1.3.10 and jopt-simple 5.0.4. These libraries were also included on Quilt in the isolated 1.7.10 controls. Add SLF4J API 2.0.17 for Gen1 OSL, the working Ornithe API pairs and the Quilt OSL 0.18.0 test.
* All Beta API runs added Gson 2.13.2, Guava 33.5.0-jre and failureaccess 1.0.3. OSL Beta also used Netty Buffer and Common 4.1.138.Final. StationAPI used Commons Lang 3.12.0, Commons IO 2.11.0 and SLF4J API 2.0.17.
* Use the bundled Legacy Fabric API 1.13.5 distribution for Legacy Fabric. The Maven parent JAR alone contains no implementation. The 1.18.3 and 1.25.0 distributions target Ornithe.

## Operational limits

Data lives in `plugins/GriefPreventionData/`, including on mod-only servers. Stop the server and back up the data before upgrading. GP3D checks the old `config/GriefPrevention3D/` store and moves it to the new location on startup. If both stores contain data or the identity marker conflicts with the server mode, startup stops for offline review. The restart matrix puts the first run’s files in the old location before testing persisted claims, kit cooldowns and aliases.

Beta uses Y 0–127 and validated case-sensitive names. Release uses Y 0–255 and online-mode profile UUIDs, rejecting absent or non-v4 profiles. Offline-mode release uses names. The identity marker prevents silent changes between these schemes. A name alone provides no authentication. The loopback setup is unsuitable for public servers. A separate 1.7.10 Ornithe Fabric startup check, without the fixture, refused an existing name-mode marker after switching to online mode and left the marker unchanged. The three-client tests exclude online authentication and identity migrations.

### Player commands

Run `/claim help` for syntax, `/claimslist` for your claims and `/claim blocks` for your balance. The server intercepts exact command labels, leaving unrelated commands to the game or other mods.

| Action | Command |
| --- | --- |
| Create land or an admin claim | `/claim create [radius]`, `/claim [radius]` or, for operators, `/aclaim create [radius]` |
| Set a volume or a custom shape | `/claim 3d <radius> <height>` or `/claim shape <x,z> ...` |
| Subdivide | `/claim sub [radius] [height]` or `/claim subshape <x,z> ...` |
| Change dimensions | `/claim resize <radius> [height]`, `/claim extend <direction> <amount>` or `/extendclaim <amount>` in the direction you face |
| Merge or abandon | `/claim merge <x> <z>` using the other claim’s coordinates from `/claimslist`, `/claim abandon` or `/abandonclaim` |
| Inspect or change direct grants | `/trustlist`, `/claim trust <name> [type]` or `/claim untrust <name>` |
| Trust shortcuts | `/trust`, `/accesstrust`, `/containertrust`, `/managetrust` or `/untrust` followed by a name |
| Change claim settings | `/claim pvp` or `/claimpvp`, `/claim restrictsubclaim` or `/restrictsubclaim` |

Use `/claim show` or right-click a block with a stick to view private claim markers. On flat claims, glowstone marks each corner, including inward bends. One gold block on each adjoining edge shows its direction. Shared positions on short edges appear once. Markers follow local terrain and liquid surfaces, skipping thin snow and non-solid plants. Three-dimensional claims keep their gold frame. Previews cover loaded chunks only and use at most 512 markers. The next GP3D command or a timeout of about ten seconds restores current block states.

### Operator commands

Use `/claimslist <player>` and `/adminclaimslist` to inspect claims. The account commands `/adjustbonusclaimblocks <player> <signed amount>` and `/setaccruedclaimblocks <player> <total>` require the exact name of a connected player. Accrued totals must be nonnegative. Use `/deleteclaim` or `/aclaim delete` to delete the current claim.

Use `/makeadmin` to convert a top-level claim to an admin claim. `/makebasic` assigns an admin claim to the operator. To transfer ownership, run `/transferclaim <player>` and then `/transferclaim <player> confirm` in the same session within 30 seconds. Existing trust remains in place.

`/ignoreclaims` and `/aclaim ignore` toggle temporary interaction access. They grant no ownership or editing rights. The server checks live operator status against the connected player and clears the override on disconnect. It rechecks open inventories after operator removal and polls active privileges each tick.

### Protection limits

Empty-hand interactions support separate container and access trust. Holding an item that can fall through to placement requires build trust. Unknown player objects receive no owner identity. Arrows, snowballs, eggs and fireballs check the connected shooter’s build trust at non-player targets and both players’ PvP settings at player targets. An ownerless arrow cannot damage a claimed target. Normal hostile mob attacks on players remain possible.

On 1.7.10, [splash potions](src/release/java/com/griefprevention/historical/mixin/PotionMixin.java) check each effect at each recipient’s position. Harmful and unknown effects follow the projectile rules. Jump boost also requires build access for non-player targets because it can let animals cross fences. Vanilla beneficial effects pass through, with instant healing and damage reversed for undead. Players remain subject to their own effects even when PvP is off. The vanilla projectile supplies no authenticated identity for dispenser shots, so they follow the ownerless rules.

Claim edits and incoming inventory slot clicks recheck the inventories exposed by the current menu. For entity-backed menus with a vehicle slot first, each network tick also checks the entity’s current world, removal state and centre block. A storage cart follows the same build-trust rule as direct interaction with that entity. Custom wrappers that hide their backing entity require separate coverage.

### Machine boundaries

The world tick hook records the initiating block entity’s world and coordinates for the duration of its synchronous tick. Nested calls retain that origin. A `finally` block clears it before the next tick. During that scope, world and chunk block writes, metadata changes and block entity lookups or replacement must remain in the same world and claim, including subdivision and vertical boundaries. A denied lookup returns no block entity. This can suppress indirect neighbour changes, and mods that assume a lookup always succeeds require separate checks.

The Alpha, Anvil and StationAPI storage hooks distinguish a saved block entity from a new machine write. They allow one registration for that exact chunk and block entity, then clear the exception before any validation callback. [Anvil scheduled updates](src/release/java/com/griefprevention/historical/SavedTick.java) use the same rule for the saved world, coordinates and block. Normal machine writes and inventory checks remain active during loading.

The scheduler checks the target when a machine queues a custom block tick. At dispatch the custom block’s own coordinates become the origin for the duration of its callback. The hooks cover immediate and queued dispatch and random block ticks from the world chunk loop. The fixture exercises delayed and random dispatch. A nested immediate callback keeps the initiating machine’s origin. The check uses the current claims at each operation. It carries no stored ownership or claim information across a delay. Vanilla blocks follow their separate physics policies. The adapter identifies them by the `net.minecraft.` class prefix in these intermediary mappings. Additions under that prefix and changes injected into vanilla callbacks require separate tests.

Cached vanilla chest, dispenser and furnace inventory access also checks the machine origin. On 1.7.10 this extends to brewing stands, hoppers and inventory minecarts. The hopper helpers check both backing inventories of a `DoubleInventory` before accepting a transfer. The custom inventory fixture verifies that these helpers respect its block entity coordinates. It exercises a standalone test implementation without registering a new block type.

Vanilla inventories can return a live item stack or keep a stack supplied by a caller. [InventoryReferences](src/common/java/com/griefprevention/historical/InventoryReferences.java) records both during a custom block entity’s tick. Before that machine ticks again, it rechecks access to each tracked inventory. A 1.7.10 minecart uses its current position and a private key tied to that cart instance because the game compares entities by network ID. If access ended, the inventory replaces only the exposed stacks still in its slots with copies. The machine’s old references can no longer edit those contents. This avoids invoking setters, marking the inventory dirty or causing block updates. The tracking table belongs to the machine, uses weak references and is allocated on first exposure. It adds no saved data.

These checks cover vanilla chests (including the halves of double chests), dispensers and furnaces on both games, plus brewing stands, hoppers, chest minecarts and hopper minecarts on 1.7.10. Cart tests cover parked carts and travel on straight, level tracks. Dimension changes, curves, slopes and Beta minecart stacks remain unverified. This does not protect stacks moved to other inventories, references passed between machines or edits outside the tracked block entity tick. Modded inventory subclasses require separate testing. Mods with raw storage access or private inventory implementations can still bypass the checks. Separate precipitation callbacks, arbitrary delayed tasks, other threads and custom event loops do not inherit the origin. Installed mods still run with the server’s own privileges.

Only the vanilla regular piston skips the second-block permission check during retraction. Unknown pistons using the same game method receive the stricter sticky-piston check. Mods implementing their own movement logic still need individual tests.

These checks establish partial functional coverage. They do not establish production readiness, complete protection, or compatibility with arbitrary modded blocks, inventories, custom dimensions, third-party fake players or machines. Remaining cases include modded pistons, custom potion implementations, custom spawn callbacks, unattended entity changes, custom automation and interactions with additional Mixins. The six historical artifacts are local candidates. Inclusion in the staging manifest does not establish production readiness.
