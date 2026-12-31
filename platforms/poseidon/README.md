# Historical Bukkit servers

**Experimental, functionally tested.** The `20.0.0+bukkit` server JAR includes a pre-annotation adapter for Beta 1.7.3, Beta 1.8.1 and early releases, and a Classic adapter for the later 1.1 builds through the tested 1.7.5 build. The same file uses the regular implementation on the tested 1.7.9 and newer servers. [Check the exact targets](../LEGACY-PLATFORMS.md#combined-bukkit-download) before installation. The early adapters share GP3D's legacy command layer and core. They require Java 8 or newer on the server and no client mod. Modern Bukkit addon APIs are unavailable on those adapters.

## Build and install

Download `GriefPrevention3D.jar` from the Bukkit entry on Modrinth or `GriefPrevention3D-Bukkit-20.0.0.jar` from GitHub. For a local build, use JDK 21 and a Java 8 test toolchain.

```sh
./gradlew -PlegacyPlatforms=true -Pjitpack=true :releaseBukkitJar :poseidon:test
```

Install `build/combined-bukkit/GriefPrevention3D.jar` in `plugins/`. Remove the previous standalone Beta plugin when replacing it. The standalone file under `platforms/poseidon/build/libs/` remains a test input. Look for `[GP3D] Beta protection active` or `[GP3D] Classic Bukkit protection active` before admitting players on early servers. An incompatible identity mode, unreadable store or missing required event triggers login refusal. Keep backups and test against a copy of the world.

The adapters use unique Bukkit world names as keys. The pre-annotation implementation limits Y to 0–127. Classic uses the server's reported height. Keep world names stable across restarts and dimension changes. The plugin stores `identity.properties`, `identity.mode`, claim and player files, `config.yml`, `Lang/` and message overrides together in `plugins/GriefPreventionData/`. Claim block delivery uses online minutes.

**Before upgrading**, stop the server and back up both folders. On first startup GP3D checks the configured identity mode and host capabilities, then moves the contents of `plugins/GriefPrevention3D-Beta/data/` and its sibling `identity.properties` into `plugins/GriefPreventionData/`. If both locations contain data, startup refuses logins. Review both stores offline and keep only the intended one in service. The folder move preserves ownership and trust.

## Identity and migration

**Authenticate every player before allowing play.** In the default `mode=name` setting in `identity.properties`, the exact case-sensitive username owns land, trust and balances. Names must match `[A-Za-z0-9_]{1,16}`. A name change creates a different identity. Anyone who can reuse the old name can access the old claims. Offline servers require a trusted authentication layer that also prevents bypass, name reuse and impersonation. The plugin logs a warning in name mode. It never transfers ownership on login.

Use `mode=authenticated-uuid` only when the host verifies online accounts and returns permanent account UUIDs with no offline or random fallback. Set it before first launch on a new store. Original CraftBukkit exposes only an entity UUID and cannot use this mode. The adapter requires online mode and a player account API. It rejects the player if the API fails, returns no UUID or supplies an invalid UUID version or variant. A syntactically valid UUID alone cannot prove authentication.

The adapter refuses mode changes against an existing store and refuses to guess the identity mode of unmarked data. To migrate a name-mode store, stop the server, back it up and independently verify an exact `Name=UUID` mapping for every owner, trust entry and player record. Put one pair per line in a UTF-8 file. Export into a **new** directory outside the source.

```sh
./gradlew -PlegacyPlatforms=true -Pjitpack=true :legacy-common:migrateIdentities \
  --args='/srv/beta/plugins/GriefPreventionData /srv/beta/export /srv/beta/verified.txt'
```

Review the export, retain the old store separately, install the verified export as `plugins/GriefPreventionData/` and set `mode=authenticated-uuid` in its `identity.properties` before restarting. Never edit `identity.mode` to bypass migration.

## Configuration and language

The plugin reads `plugins/GriefPreventionData/` on startup. A new installation gets [config.yml](src/main/resources/beta-config.yml). Existing configurations stay byte-for-byte intact. Missing settings use the defaults below and an upgrade writes `config.example.yml` beside your file. Merge any settings you want into the existing sections and restart the server.

| Setting beneath `GriefPrevention` | Default | Effect |
| --- | --- | --- |
| `Locale` | `en` | Server-wide language. For example, `es` selects `Lang/messages_es.yml` |
| `Claims.MinimumWidth` | `5` | Minimum length of each side of a 2D player rectangle |
| `Claims.MinimumArea` | `100` | Minimum area of a new 2D player rectangle |
| `Claims.AllowBasicClaims` | `true` | Set to `false` to require 3D player main claims, including when `Allow3DClaims` is off |
| `Claims.Allow3DClaims` | `false` | Allow players to create and resize height-limited main claims |
| `Claims.Minimum3DClaimSize` | `5` | Minimum width, length and height of a player-owned 3D claim |
| `Claims.Maximum3DClaimHeight` | `0` | Maximum height of a 3D player main claim, counting both endpoints. `0` means unlimited |
| `Claims.Use2DClaimBlockCostFor3DClaims` | `true` | Charge width × length. Set to `false` to include height in the price. |
| `Claims.Allow3DSubdivisions` | `true` | Allow height-limited subdivisions, including shaped ones |
| `Claims.AllowShapedClaims` | `true` | Allow personal shaped claims |
| `Claims.AllowShapedSubClaims` | `true` | Allow shaped subdivisions |
| `Claims.AllowNestedSubClaims` | `true` | Allow new subdivisions inside subdivisions |
| `Claims.ShapedMinimumWidth` | `1` | Minimum width of a shaped player claim |
| `Claims.ShapedMinimumArea` | `25` | Minimum area of a shaped player claim |
| `Claims.ClaimKit` | `["GOLDEN_SHOVEL 1", "STICK 1"]` | List of item names or numeric IDs with amounts. Use `[]` to disable kits |
| `Claims.ClaimKitDelay` | `86400` | Seconds between grants per player, or `0` for no delay |
| `Claims.InvestigationTool` | `STICK` | Beta Bukkit material name or numeric item ID such as `280` |
| `Claims.ModificationTool` | `GOLDEN_SHOVEL` | Claim and resize tool. Also accepts `GOLD_SPADE` or `284` |
| `Claims.InvestigationDistance` | `100` | Maximum line-of-sight distance in blocks, from 1 to 512 |
| `Claims.NearbyRadius` | `150` | Horizontal range on each side of the player, from 1 to 512 |
| `VisualizationTicks` | `200` | Preview time in server ticks, from 1 to 12000 |

The 15 Paper message catalogs ship in the JAR. Missing language files are added under `Lang/` without replacing local edits. Put individual overrides under `Messages:` in [messages.yml](../legacy-common/src/main/resources/legacy-messages.yml). The selected locale supplies missing entries, followed by English. For example, `BlockClaimed: '&bThis block belongs to {0}.'` uses the owner name. Colors accept `&` or `$`. Beta cannot show RGB colors. Existing [messages.properties](../legacy-common/src/main/resources/gp3d-legacy.properties) command overrides still take precedence. A few Beta-only help and validation messages use their legacy wording. Beta has no tab completion and generates no `alias.yml`.

### Claim kit

All players have `griefprevention.claimkit` by default. Use `/claimkit` or `/claim kit` in game. Both check the same permission and share the cooldown saved in `plugins/GriefPreventionData/ClaimKitData/`. The entire kit must fit in the main inventory. An invalid item or insufficient space gives nothing and starts no cooldown.

`/claimkit GuestTest` and `/claim kit GuestTest` require `griefprevention.claimkit.others` and an exact online name. The sender’s `griefprevention.claimkit.bypass` skips the recipient’s cooldown without resetting it. Both nodes default to operators and belong to `griefprevention.admin.*`.

To add `/claim tools` and `/gettools`, create `plugins/GriefPreventionData/alias.yml` beside `config.yml` and restart. The standard `/claimkit` command stays available.

```yaml
subcommands:
  claim:
    kit:
      commands: [kit, tools]
      standalone: [gettools]
```

## Commands and hooks

Start with `/claim help`. The former `/gp3d` command has been removed. The [legacy command reference](../LEGACY-PLATFORMS.md#commands-and-data) includes subdivisions, shaping, resizing, merging, PvP and administrative claims.

- Hold a golden shovel for 15 ticks in basic or administrative mode to see your mode and remaining blocks. You can click immediately. Right-click two opposite corners on the ground to create a rectangular claim. To resize a top-level 2D rectangle, right-click an owned corner and then its new position. Switch hotbar slots to discard an unfinished selection. Use `/bc` to return to basic mode.
- Use `/claim` for a 10×10 claim at the default settings, `/claimslist` to find your claims and `/abandonclaim` to remove the current claim. The size limits apply to new player claims and boundary edits. Existing small claims still load.
- Use `/trust <name>`, `/accesstrust <name>`, `/containertrust <name>` or `/managetrust <name>` with an exact connected name. Check `/trustlist` or revoke access with `/untrust <name>`.
- Use `/aclaim help` for the [staff commands and permissions](../LEGACY-PLATFORMS.md#staff-commands). `/adminclaims` and `/basicclaims` switch the creation mode for claim commands. `/ignoreclaims` temporarily allows direct access to protected blocks and containers.
- Use `/claim show` at your feet or right-click a block with the investigation tool. Right-clicking air traces from eye level for up to 100 blocks by default. The trace stops at the first obstruction or unloaded chunk. A miss or unclaimed block clears the old preview. Unknown offline owners appear as “someone” until their first join in the current server session.
- Sneak and right-click a block or air to inspect nearby top-level claims around your position. The default search extends 150 blocks along each horizontal axis. A 3D volume is visible only within 16 vertical blocks. The closest claims draw first, with up to 512 private markers total. The count includes eligible claims whose distant edges may be unloaded. `griefprevention.visualizenearbyclaims` defaults to everyone. `griefprevention.seeclaimsize` defaults to operators.

The [Bukkit permissions](src/main/resources/plugin.yml) require `griefprevention.claims` for commands and the stick. Ordinary actions default to everyone and `griefprevention.adminclaims` defaults to operators. The shortcut and subcommand check the same action permission. For example, denying `griefprevention.containertrust` covers `/containertrust`, `/ct` and `/claim trust <name> container`. Ownership and trust rules still apply.

### Shovel modes

Use `--player-3d` with [classic.py](classic.py) on CraftBukkit 1.7.2, 1.7.5 or 1.7.9 to check independent floors, trust, restart, refunds and shovel selection.

Set `GriefPrevention.Claims.Allow3DClaims` to `true` and restart to enable player-owned 3D claims. The `griefprevention.3dclaims` permission defaults to true and is a child of `griefprevention.claims`. Two players can own different floors in one column. By default, `/claim create 5 5 5` costs 25 blocks and starts at the player's feet. With `Use2DClaimBlockCostFor3DClaims: false`, it costs 125. Restarting with a new price also recalculates existing claims. `/claim create 5 20` makes a full-height 2D rectangle and costs 100 blocks either way.

To require 3D player claims, set `AllowBasicClaims: false`. The shovel starts in 3D mode. `/claim`, `/claim <radius>` and `/claim create <width> <length>` use `Minimum3DClaimSize` for the height, starting at the player's feet and shifting down near the build limit. Set `Maximum3DClaimHeight: 64` to cap a claim at 64 layers. Existing full-height and oversized claims remain protected and can shrink. Admin claims and subdivisions keep their existing rules.

| Command | Long form | What to click |
| --- | --- | --- |
| `/3dc`, `/3dclaims`, `/3dbasicclaims` or `/basicclaims3d` | `/claim mode basic3d` | Opposite corners of a player-owned main claim, including floor and ceiling |
| `/sc` or `/subdivideclaim` | `/claim mode 2d` | Two opposite corners within a claim |
| `/3dsc` | `/claim mode 3d` | Opposite corners at the desired floor and ceiling |
| `/shapedclaim` | `/claim mode shaped` | The turns of a new outline in unclaimed land |
| `/ssc` | `/claim mode shapedsubdivide` | The turns of an outline within a claim |
| `/3dssc` or `/3dshapedsubdivideclaims` | `/claim mode 3dshaped` | An outline within a claim, then the other height |
| `/3dac` | `/aclaim mode admin3d` | Two opposite corners of an administrative volume |

For a shaped outline, right-click each turn in order. Keep either X or Z the same as at the previous turn. Close the shape by clicking the first column again. In 3D shaped mode, the **first click sets one height** even on uneven terrain. After closing, click a block above or below that level to set the other height. Only Y matters on this last click. Both heights are included and the same height makes a one-block layer.

`/3dssc` requires `griefprevention.3dshapedsubdivideclaims`, `griefprevention.3dsubdivideclaims` and `griefprevention.shapedsubdivideclaims`. The server checks permissions again on each click. `/3dac` requires both `griefprevention.adminclaims` and `griefprevention.3dadminclaims`. Switching modes, changing worlds and disconnecting all discard the unfinished selection.

### Scroll resize

Hold the configured claim tool and run `/sr` inside a shaped subdivision or while aiming at one. You can also use `/scrollresize`, `/src`, `/scrollresizeclaim`, `/claim sr` or `/claim scrollresize`. The `griefprevention.scrollresize` permission defaults to everyone. You still need permission to edit the selected subdivision.

Point at the side to adjust, then scroll up to push it away or down to move it closer. In a 3D shaped subdivision, look straight up or down inside the outline to adjust the ceiling or floor. The preview is private. The saved boundaries and trust continue to apply until you right-click a block to confirm. To cancel, left-click a block or use `/sr cancel`. Q also cancels when the selected slot contains an item. Beta Bukkit returns the item to inventory and may choose another slot. Dragging a stack out of the inventory still drops it. A preview expires after a minute without scrolling.

**Beta clients change slots during scrolling.** After confirming or cancelling, select the slot shown in chat to use the claim tool again. To customize the hint, add `BetaScrollReturnSlot: 'Select slot {0} to use your claim tool again.'` under `Messages` in `messages.yml`. The slot number is 1–9. Moving the tool out of its original slot or jumping several slots at once cancels the preview. GP3D consumes the confirmation click and refreshes the selected item's count. This adapter currently supports scroll resizing for shaped subdivisions only.

### Claim markers

A normal 2D rectangle shows **12 markers**. Each glowstone corner (89) has two gold block nibs (41), one along each adjoining edge. Shaped claims follow the same rule at each turn. Short edges can share a marker. The preview follows nearby terrain and skips unloaded chunks. A 3D preview retains its gold floor and ceiling outlines and vertical corner edges, spaced as needed to fit within 512 changes.

Only the inspecting player receives the markers. The server leaves the terrain untouched and resends the current block IDs and data on the next preview or after 200 ticks (about 10 seconds).

The listener uses `Event.Type` and explicit executors. It checks both halves of double chests, beds and doors, every moved piston position, the liquid destination, ignition and burning, inventory access, interactions, projectiles, paintings and vehicles. Unknown actors cannot build or use containers in claims. Lightning cannot turn a pig inside a claim into a zombie pigman, even when the bolt strikes outside the claim. Beta hosts may ignore edits to an explosion's block list, so a blast that would damage protected blocks is cancelled as a whole. Incendiary explosions can place fire before the block damage event. The adapter clears the fire flag near claims at prime time and blocks explosive bed use near claims outside the normal dimension.

### Open inventory protection

Beta Bukkit has no portable hook for cancelling inventory clicks. After successful claim and trust edits the [Beta window adapter](src/main/java/com/griefprevention/poseidon/BetaWindows.java) immediately checks each open chest, furnace, dispenser and storage minecart against the updated claims. It reads the inventory attached to the window, including both backing tiles of a double chest. Players who keep their permission can continue working. A player who loses access receives a server-side close and the server discards the old window ID before another click can move a stack.

A permission plugin can revoke staff access and process a click before the next scheduler tick. For a block menu that depends on staff permission, GP3D runs the host's normal open action at Bukkit's Highest priority and consumes the interaction. This lets GP3D check even the first click. A combined chest needs ordinary access to both halves to avoid that extra check. An ordinary window can acquire the same check when a trust or claim edit makes access depend on staff privileges. Earlier event cancellations still apply. Plugins that also change the interaction at Highest priority need a separate compatibility test.

For these menus and all storage minecarts, the adapter checks access when Beta asks whether the viewer may transact. The window keeps its original transaction state. Startup checks the host's transaction method against a temporary empty menu before allowing logins. The normal periodic check still closes idle windows when permissions change.

A storage minecart can cross a claim edge while its inventory is open. When Bukkit reports a move into a new claimed block or another world, the adapter checks each player viewing that cart against its current position. It closes unauthorized windows without stopping the cart. A teleport can skip the move event, so each cart transaction checks that the viewer and cart share a world, the cart passes the host's life and reach checks, and the viewer has access at the current location.

The original CraftBukkit builds can leave an ordinary chest open when the viewer changes worlds. GP3D closes storage windows before a cross-world player teleport or portal transfer at Bukkit's Monitor priority. GP3D skips cancelled and same-world teleports. Poseidon V1 and UberBukkit close the window while constructing the teleport event, before any listener can cancel the move or return the cursor stack. On those hosts the stack can drop at the departure point even with space in the player's inventory.

An item already on the cursor is in the player's possession. The adapter tries to put it in the player's inventory, then uses the normal Beta close behavior for any overflow. Excess items drop into the world, where another player can pick them up after the pickup delay. The adapter relies on the mapped Beta server classes shared by the five tested builds. It checks the two internal double-chest fields at startup and refuses logins on incompatible layouts.

### Dispensers and eggs

Dispensers may fire only when the block directly in front belongs to the same claim or both blocks are in wilderness. Beta ignores the dispense event's velocity for arrows, so the adapter uses the block facing. An arrow fired from farther back can still reach a protected player. The damage listener checks the victim's PvP setting when a projectile has no shooter.

Eggs may hatch inside a claim only for a player with build permission at the hatch location. Dispenser eggs bypass the player egg event. The adapter also checks the creature spawn event, allowing only a live player-thrown egg at the same position in the same world during that tick. The five tested builds spawn the chick synchronously. Plugins that defer the spawn or change its location may lose that attribution.

## Reproduce the compatibility tests

### Chunk reload and cross-boundary containers

On 2026-12-28 a forced Nether chunk reload reproduced a second cause of the intermittent CraftBukkit 26bd45c2 bed failure. The Bukkit block still reported netherrack (87) while the active world contained a bed (26). With the previous JAR the bed exploded beside the claim. The Beta adapter now reads the block ID and metadata from the active world when checking interactions, placement, adjacent containers, dispenser direction and marker restoration.

The 927,305-byte build (SHA-256 `a07f9106a9e3556d08b5f568de0f18c2e108bb9e068908dc04d45d5afd5765c6`) passed all 15 starts across the five hosts below. The forced reload runs only on 26bd45c2 and requires the stale block to be present. On every host the protected bed at X 105 stayed intact, the wilderness bed at X 124 exploded once and the guest tried the wilderness half of a double chest spanning X 102–103. The client saw no window before trust, 54 slots with container trust and no window after revocation. UberBukkit logged a second shutdown after saving. All five hosts persisted the claims and refused the incompatible identity mode.

### Earlier builds

On 2026-12-27 the 924,173-byte inventory fix (SHA-256 `317accd45cf28c19018e8d56228d6604393312e6c2edd1ebcb528fe17a6602c5`) passed 42 unit tests and 15 isolated starts on the five Beta 1.7.3 hosts listed below. The adapter also compiled independently against each server JAR with JDK 25 and `javac --release 8`. Each host ran two-player interaction tests, a persistence restart and an incompatible identity check that had to reject login. All 15 processes saved and exited successfully. UberBukkit logged the known second shutdown warning after saving chunks on the identity check.

The JDK 21 rebuild (924,230 bytes, SHA-256 `f44201c7029d1332b4aaa2e110ba7f95f5ccdbe1545989aec42aeaddce7a9e36`) passed the same five-host suite. The first run timed out on CraftBukkit 26bd45c2 while the guest changed dimensions and the owner waited for a bed interaction. The protocol client now keeps the idle peer connected while it processes the other player's packets. All 15 starts then passed, including the denied Nether bed at X 105 and a wilderness explosion at X 124. Only the test client changed for that rerun.

The earlier 923,549-byte drawing build (SHA-256 `dae9ddbf81ea663b524d2e305b5aaf14daa413ec5f4260d4dd24628ee4d2250c`) passed two rounds of 15 starts before the inventory tests were added. The second round added downward 3D shaped subdivisions and permission loss during a scroll preview. Both checks remain in the current suite.

### Running the suite

The stock Beta 1.7.3 client's packet decoder rejected a server-issued hotbar selection with `Bad packet id 16` and accepted a slot contents update (packet 103). Only the client can choose the active slot. On the earlier build, Poseidon V2 kept the stone on the server but sent no slot update after a consumed placement. The current two-player test requires that update on every host. These checks cover packet handling and server-side decisions. Graphical rendering remains unverified.

```sh
./gradlew -PlegacyPlatforms=true -Pjitpack=true :poseidon:smokePoseidon
./gradlew -PlegacyPlatforms=true -Pjitpack=true :poseidon:smokePoseidon \
  -PposeidonServerJar=/absolute/path/to/server.jar -PposeidonJava=/absolute/path/to/java
```

The default uses the pinned Poseidon server from its [Maven repository](https://repository.johnymuffin.com/repository/maven-public/). The smoke task creates fresh offline loopback worlds, a local profile lookup stub and a test-only fixture under `build/smoke/`. **Never deploy the fixture.** It can place blocks, grant items and teleport players. The harness drives two protocol 14 clients through two name-mode launches. Between launches it places the first run’s data in the old split layout and checks the upgrade on restart. A third launch intentionally tries authenticated UUIDs on the offline host. The expected refusal in `pass-2.log` must match the actual disconnect packet, and the original identity marker must remain intact.

| Server | Tested JVM | Evidence |
| --- | --- | --- |
| [Project Poseidon 1.1.12-261108-0541-6943873](https://github.com/retromcorg/Project-Poseidon/releases/tag/1.1.12-261108-0541-6943873) | 8 | Default compile API, loopback suite |
| [Project Poseidon V2 2.0.0-rc-5](https://github.com/legacyminecraft/Project-Poseidon-V2/releases/tag/2.0.0-rc-5) | 25 | Same plugin, loopback suite |
| [UberBukkit 2.0.2-241217-1442-3a5552b](https://github.com/Moresteck/uberbukkit/releases/tag/2.0.2-241217-1442-3a5552b) | 8 | Same plugin, loopback suite |
| [CraftBukkit 26bd45c2](https://hub.spigotmc.org/stash/projects/SPIGOT/repos/craftbukkit/commits/26bd45c2336259d1499b7038ecdeafe34992029b) with [Bukkit 79ac053e](https://github.com/Bukkit/Bukkit/commit/79ac053ef657886be7c0e1520310f91546aad198) | 8 | Original 2011-08-15 source compiled locally, loopback suite |
| CraftBukkit b1092 (`git-Bukkit-0.0.0-1000-g41d06f4-b1092jnks`) | 8 | Archived binary, two protocol 14 clients, restart and offline UUID refusal |

An earlier run on all five hosts used the same 857,678-byte plugin with SHA-256 `9b18112f4f613a1bff44abb1f2724ed8fd6604753dd8302fe7c885760d4de435`. Those adapter sources also compiled independently against each listed server JAR with JDK 25 and `javac --release 8`. The distributed classes target Java 8 (class file version 52). The default Gradle build uses only the pinned Poseidon V1 API.

The original server was assembled from both revisions' unchanged Java sources with the Beta 1.7.3 mapped Minecraft server dependency, Guava r03, Ebean 2.7.3, jopt-simple 3.2, JLine 0.9.94, JSON.simple 1.1 and SnakeYAML 1.7. Earlier Bukkit builds that lack the required event or permissions API remain unverified.

The b1092 server SHA-256 was `d704c4325011ca06489cc41d66755d1ae0a0258952274d28e9663f0b70439389`. Both the initial moving-cart build and the subsequent startup guard passed all three launches. In the rail test the guest retained three diamonds, the cart retained twelve and the cursor was empty. Container trust permitted a later transfer of five.

The `:poseidon:smokeMergedBukkit` task exercises the same scenarios with the combined release file. With the same JAR as the release stager, both Poseidon generations and UberBukkit passed claim, trust, kit, tool, visualization, container, entity and restart checks. They also refused logins with an incompatible identity mode. UberBukkit still logged a second shutdown after saving chunks.

### Early CraftBukkit player and inventory tests

The separate [early.py](early.py) test runs a supplied JAR on a fresh loopback CraftBukkit server. It compiles the [two-player probe and world fixture](src/early/) against the supplied server. The fixture belongs only in the disposable test world. Run on an isolated host with a JDK 8 installation, for example

```sh
python3 platforms/poseidon/early.py /path/to/jdk8 /path/to/craftbukkit-b1337.jar \
  /path/to/GriefPrevention3D.jar 17
```

The final argument selects the Minecraft protocol. Use 14 for Beta 1.7.3, 17 for Beta 1.8.1, 22 for release 1.0, 23 for 1.1, 28 for 1.2.2–1.2.3 and 29 for 1.2.4–1.2.5. The server and plugin hashes, player messages and test outcomes go to standard output. Each run keeps both startup logs and the world under `build/early` or `--output`.

Two non-operator players create a default 100-block claim, check that a guest cannot open a chest, then grant container trust and open it. After stopping and restarting the same world, the test verifies the kit cooldown and trust list. The guest picks up three diamonds before the owner revokes trust. The server must close the window, return the three diamonds and retain the other five in the chest after a click on the old window. The owner then abandons the claim and the guest regains access. These are headless protocol clients in an offline test environment. They do not verify public login services, graphical clients or all protection events.

| Runtime | CraftBukkit builds that passed the two-player test |
| --- | --- |
| Pre-annotation | Beta 1.7.3 b1092, Beta 1.8.1 b1325, b1337 and b1463, 1.0 b1529, 1.0.1 b1597 and b1712, 1.1 b1818 |
| Classic | 1.1 R6 b1988, 1.2.2 `bff540b`, 1.2.3 `e60705a`, 1.2.4 b2117, 1.2.5 b2222 |

In Beta 1.8.1 the cursor getter moved and the old close method began sending a cursor update. In 1.0 the inventory field type also changed. GP3D checks for a known combination of cursor and close methods before accepting players on pre-annotation servers. The first Classic build dropped cursor items on the ground during revocation on all five hosts. The corrected implementation returns what fits to the player's inventory before closing and leaves any overflow to the server.

On these 13 builds the test also checks the actual block and held stack after attempted placement and breaking without trust, with container trust, with build trust and after revocation. The stick must send four glowstone corners and eight gold nibs on a floating one-block floor, with no change to the world or packets to the other player. After restart the kit shovel must create another 10×10 claim. Live pistons and water must stop at the boundary and work in the control lane.

### Classic physics and entity tests

[mid.py](mid.py) compiles disposable [world](src/mid/) and [entity](src/entity/) fixtures against each supplied CraftBukkit server. Use the combined Bukkit JAR and JDK 8 on an isolated test host. The default test uses two adjacent claims. It compares event cancellation with the final blocks and dispenser contents. The controls exercise same-claim and wilderness actions.

```sh
python3 platforms/poseidon/mid.py /path/to/jdk8 /path/to/craftbukkit-1.6.4.jar /path/to/GriefPrevention3D.jar 78
python3 platforms/poseidon/mid.py /path/to/jdk8 /path/to/craftbukkit-1.2.4.jar /path/to/GriefPrevention3D.jar 29 --entities
python3 platforms/poseidon/mid.py /path/to/jdk8 /path/to/craftbukkit-b2649.jar /path/to/GriefPrevention3D.jar 60 --hopper-refusal
```

| Protocol | Tested builds for physics and entities |
| --- | --- |
| 39 | 1.3.1 b2340 and 1.3.2 b2396, b2403 |
| 47, 49 | 1.4.2 b2455 and 1.4.5 b2488 respectively |
| 51 | 1.4.6 b2561, b2586 and 1.4.7 b2624, b2634 |
| 60, 61 | 1.5.1 b2754, b2755 and 1.5.2 b2788 respectively |
| 74, 78 | 1.6.2 b2879 and 1.6.4 b2918 respectively |

The 14 servers each passed 12 blocked and 12 allowed cases covering piston pushes, sticky pulls, dispenser buckets, water, lava, wool burning and TNT. The separate 1.5.0 b2649 control has hoppers but lacks the inventory transfer event. It must refuse a player before world entry. This build remains excluded.

The entity suite also runs on 1.1 R6 and 1.2.2–1.2.5 using the early protocols above and on 1.7.2 and 1.7.5 using [classic.py](classic.py). Across these 21 builds, five thrown potions per build hit two players across a claim boundary. The test checks intensity and actual poison or speed effects for both players, including self-effects, an unattributed projectile and re-enabling PvP. Melee, combustion, animal interactions, mob block changes, trampling and vehicle checks dispatch Bukkit events on live entities. These controls exercise plugin decisions without simulating the whole game action.

### Shaped subdivision tests

Use a local EULA file from a server where you have already accepted the Minecraft EULA.

```sh
python3 platforms/poseidon/classic.py /path/to/jdk8 /path/to/craftbukkit-1.7.9.jar /path/to/GriefPrevention3D.jar 1.7.9 --eula /path/to/eula.txt --downward
python3 platforms/poseidon/classic.py /path/to/jdk8 /path/to/craftbukkit-1.7.5.jar /path/to/GriefPrevention3D.jar 1.7.5 --eula /path/to/eula.txt --entities
```

The geometry test on 1.7.2 b3020, 1.7.5 b3042 and 1.7.9 b3096 starts a claim immediately after equipping the kit shovel. The delayed equip hint must preserve the first corner. The owner creates an L with `/3dssc`, closes it and selects the opposite height. Omit `--downward` to build upward. The guest gets container trust only in the child. Chests at both inclusive faces must open, while chests in the notch and one block above or below must stay closed. The test checks trust again after restart and revocation. On 1.7.9 the runner enables `AllowShapedClaims` and `AllowShapedSubClaims` in its disposable world.

### Incompatible CraftBukkit controls

The original compatibility survey covered 15 archived server builds from Beta 1.2_01 through 1.8.1. Builds through Beta 1.6.6 received static checks only. Four builds remain negative controls.

| Beta releases | Builds | Expected refusal |
| --- | --- | --- |
| 1.7, 1.7_01, 1.7.2 | b945, b950, b958 | Missing piston events. These builds also lack the permission method used by the adapter. |
| 1.8 | b1102 | Lacks the inventory close method required by the Beta 1.8.1 adapter. |

The opt-in negative check omits the fixture, verifies the specific initialization error and requires a real disconnect packet with `Claim protection unavailable`. It fails on a successful login, a timeout or a protocol mismatch. Use protocol 14 for the first row and 17 for the second.

```sh
./gradlew -PlegacyPlatforms=true -Pjitpack=true :poseidon:smokePoseidon \
  -PposeidonServerJar=/path/to/craftbukkit-b1102.jar -PposeidonRejectProtocol=17
```

### Positive test details

The harness requests disconnects through the server console, waits for both clients to receive the expected disconnect packet and drains queued data before sending `stop`. This avoids a race in the original CraftBukkit writer when a client quits during a chunk transfer. CraftBukkit still logs `Connection reset` at info level for the kicks. Each launch checks for zero online players at plugin disable, a chunk save and exit code zero. A socket exception fails the run.

**UberBukkit shutdown warning.** On 2.0.2 the [main loop](https://github.com/Moresteck/uberbukkit/blob/3a5552bf7f30360abf261529f9daf328b0a84574/src/main/java/net/minecraft/server/MinecraftServer.java#L450-L458) stops the server, then the [JVM shutdown hook](https://github.com/Moresteck/uberbukkit/blob/3a5552bf7f30360abf261529f9daf328b0a84574/src/main/java/org/bukkit/craftbukkit/util/ServerShutdownThread.java#L12-L15) calls `stop()` again. [PoseidonServer.shutdownServer()](https://github.com/Moresteck/uberbukkit/blob/3a5552bf7f30360abf261529f9daf328b0a84574/src/main/java/com/legacyminecraft/poseidon/PoseidonServer.java#L104-L119) throws on this second call. The log may end with a truncated `Thread-2` exception. An independent run with no plugins and an uncaught exception handler recorded `UnsupportedOperationException: Server not initialized` at line 106, after the chunk save. The process exited with code zero. The harness flags that specific post-save sequence as a warning. Review the log even after a pass.

- **Claim tools** use the actual kit slots and protocol 14 hotbar and block-click packets. The fixture checks the selected slot, cancellation on switching away, an immediate click after re-equipping, a 5×5 claim, resize to 6×5 and stick feedback inside and outside the new boundary.
- **Wire interactions** cover login, claim creation, trust changes, resize, extension, deletion, reconnect after restart, chest access, torch placement and digging, cross-boundary flint and steel, stick marker packets and restoration. Water bucket tests check both the held item and the destination block after filling and emptying.
- **Commands and trust** check that the retired root is absent, all commands and their aliases belong to the plugin, and the help and listing commands reply. A temporary denial of `griefprevention.containertrust` keeps the chest closed after both `/ct` and `/claim trust GuestTest container`. Removing the denial lets the owner grant access again.
- **Shovel drawings** use actual hotbar and right-click packets for all six modes. The test closes an L-shaped outline, removes the 3D permission before confirmation and checks the denial. The owner then draws upward from Y 99 to 102 and later downward from Y 102 to 99. In the downward test the intervening corners are at ground level, yet the outline closes at the original Y 102. Both tests set the second height from the excluded notch. The trusted player can break blocks on both faces but cannot build at Y 98, Y 103 or in the notch. The owner's balance stays at 70 blocks and deleting each subdivision revokes access. Separate tests reload a downward selection from Y 64 to 60 with custom messages and reject the combined mode when either required option is disabled.
- **Scroll resize** uses the server's actual item switch event. While looking up, the owner scrolls from hotbar slot 1 (shovel) to slot 9 (stone) to preview a ceiling change from Y 102 to 103. The other player's build access stays denied at Y 103 during preview and after manual cancellation. Revoking `griefprevention.scrollresize` during another preview cancels it automatically, preserves access at Y 102, denies Y 103 and blocks `/claim sr`. After permission is restored, a fresh one-step edit confirmed by right-click grants access at Y 103 and leaves Y 104 protected. The test verifies that the stone remains in the hotbar and the target stays air after revocation and confirmation.
- **Hotbar and inventory** checks use protocol 14 drop, inventory click and transaction packets. Q cancels the edit with exactly one shovel retained. Moving the shovel from slot 1 to slot 3 cancels the preview without a stale slot hint. Starting another edit in slot 3 and jumping to slot 7 produces the correct return hint. On original CraftBukkit `26bd45c2`, dragging seven lapis blocks out of the inventory during an edit previously returned one block and lost six. The regression checks that all seven drop, the cursor clears and the shovel and stone remain in the inventory.
- **Staff sessions** exercise the server console's `op` and `deop`, action-specific denials, confirmation of a transfer and persistence of the resulting claim block balance. Removing operator status while viewing a chest through ignore mode or administrative access closed both menus. Attempts to use the old window left all three diamonds in the chest.
- **Same-tick permission removal** uses a real client window. The fixture denies a Bukkit permission and calls the server's shift-click handler in the same callback. On unpatched b1092 the guest took three diamonds before the scheduler could close the window. On the five tested hosts the three remained in the chest, furnace or dispenser, with an empty player inventory and cursor. Ordinary container trust permitted the transfer even after staff access ended. The reverse change from ordinary to staff-only access blocked the transfer on revocation. A non-operator opened the wilderness half of a double chest using a temporary permission and picked up three diamonds. Revocation returned those three from the cursor, left the other five in the chest and rejected stale client clicks. A separate plugin cancelling at High priority prevented both staff chest and cart opens.
- **Investigation** checks a target 31 blocks ahead, a nearer obstruction, two nearby squares from the gap between them, and an upward miss. Both sneaking air clicks and block clicks must return 24 exact positions, and a second player must receive none. The restart uses item 352 and a locale file with a separate colored override.
- **Uneven ground** on b1092 originally left only one marker visible on the surface. On all five Beta builds the stick and `/claim show` now send the exact four glowstone corners and eight gold nibs across five elevations. The second player receives none. The test checks unchanged terrain, replacement with original IDs and metadata, no early restoration at tick 175 and all 12 markers cleared by tick 205. Blue wool checks color restoration. After restart the clients check 56 positions on a 7×4×7 volume, 18 on a concave L and 15 on an L with short edges. These checks inspect client packets. Graphical rendering remains unverified.
- **Double chests** use real placement and open-window packets after a resize and restart. A guest placing a chest in wilderness next to a claimed chest must keep the item and leave the block empty. The owner can place both halves. Clicking the wilderness half must open 54 slots for the owner and a guest with container trust, deny access after revocation and allow it again after claim deletion. A separate single chest opens 27 slots. A change from container to build trust leaves the open window usable.
- **Open-window transfers** use protocol 14 slot clicks and transaction acknowledgements. Before the fix, an original CraftBukkit guest moved three diamonds with trust and took the remaining five after revocation. The regression retries the transfer on the old window and checks both chest halves, the player's inventory and cursor. [UberBukkit closes windows on chat](https://github.com/Moresteck/uberbukkit/blob/3a5552bf7f30360abf261529f9daf328b0a84574/src/main/java/net/minecraft/server/NetServerHandler.java#L1123-L1130), so the owner checks the guest's inventory during the transfer. The guest must receive the server close packet before sending another command. It also verifies a new 3D claim with three diamonds on the cursor, a shaped claim covering the opposite half, and revocation with single chests, furnaces and dispensers open.
- **Moving storage minecarts** travel along rails from wilderness at X=104 into a claim at X=103. Before the fix on Poseidon V2, an untrusted guest took three diamonds in wilderness and another five through the same window inside the claim. The regression checks the server close, three diamonds returned from the cursor, 12 still in the cart after stale clicks, a denied reopen and a successful owner open. The cart rolls back out, then in again with container trust. The guest transfers five diamonds and loses access on revocation, with seven left in the cart and eight in the guest inventory.
- **Teleported storage** uses a client opening a wilderness cart with 15 diamonds. The fixture teleports the cart one block into the claim and handles a shift-click before the next movement tick. Poseidon V1 previously allowed the guest to take three. With the fix the menu closes, the cart keeps all 15, the guest holds none and a stale click changes nothing. The cart rolls back out for the normal rail test.
- **Cart reach and worlds** start with a permitted shift-click after a nearby move in wilderness. On b1092 and Poseidon V2, moving the cart to the same X and Z in the Nether previously let the viewer take five more diamonds. On Poseidon V1 a distant cart in the same world had the same problem. Both moves now close the window and leave 12 diamonds in the cart and three with the guest, including after stale client clicks. The fixture restores the cart before the next tick because Beta's teleport API changes its world reference without moving the chunk entry.
- **Viewer teleports** move the guest into the Nether with five diamonds on the cursor. The cart keeps seven and the cursor clears. On both original CraftBukkit builds and Poseidon V2, the guest keeps eight. On Poseidon V1 and UberBukkit, the fixture observes a closed window before GP3D runs, three diamonds in the guest's inventory and five on the ground. The owner collects all five and the fixture verifies no diamonds remain on the ground. Reopening and removing the cart before a click also blocks transfer of the remaining seven.
- **Chest access across worlds** uses ordinary container trust. Both original builds previously allowed a three-diamond transfer from an overworld chest after the viewer changed worlds. All three now stay in the chest. A nearby same-world teleport preserves access on all hosts. A cancelled Nether teleport preserves it on the three hosts that let plugins handle the close.
- **Powered slopes** use a redstone torch to launch a stationary cart west from X=104. The fixture checks the menu and all 15 diamonds on the first claimed rail at X=103. It then checks the powered rail orientation and arrival at X=102, one block higher on ascent or one block lower on descent. On Poseidon V1 and UberBukkit, removing the support first left a loose powered rail that stopped the next cart in wilderness. The fixture now removes the slope first and checks for dropped powered rails before the next run.
- **Switched junction** starts with a push from the west into a T at (103, 100, 104). The cart must reach the switch with the menu open. With the torch powered the track curves north into the claim at Z=103. Removing the torch routes the cart south to Z=105 in wilderness. The fixture checks the host's rail shape, actual movement and menu state on both exits.
- **Item accounting on these routes** starts with three diamonds on the guest's cursor and 12 in the cart. Entering a claim without trust returns the three to the guest, rejects clicks on the old window and denies a fresh open. Container trust allows the guest to transfer five more before revocation closes the window. The untrusted wilderness control allows the same transfer. The client checks the final coordinates, both inventories, an empty cursor and zero dropped diamonds. Each of the five hosts passed all seven slope and junction cases.
- **Combat** uses a client to strike a boat and a player with a diamond sword, then fire a bow across a claim edge with PvP disabled. The same actions are repeated in wilderness. The fixture checks actual hits and shooter attribution, cancellation, boat destruction and player health after spawn immunity expires.
- **Cursor overflow** starts with a guest holding three diamonds from the first chest half when the owner revokes trust. With all 36 inventory slots full, the host drops three diamonds. With space for one more diamond, it stores one and drops two. The test checks the guest's inventory, cursor, chest halves and dropped items, then matches the item spawn and pickup packets by entity ID. After the owner collects the drops, five diamonds remain in the second chest half, the guest carries 2,304 and no diamonds remain on the ground.
- **Dispensers** fire through Bukkit's `dispense()` API. The fixture checks event cancellation and arrow retention at a claim edge, then verifies a longer shot by checking the actual damage event, missing shooter and target health. Both paths have wilderness controls.
- **Eggs** come from real client throws and a dispenser firing from two blocks outside the claim. The fixture forces a successful player hatch roll and gives the dispensed egg its own seeded random generator at impact. It checks spawn events and the world's entity list ten ticks later. Owner throws work in the claim. The guest and dispenser each hatch one chicken in wilderness and none in the claim.
- **World checks** compare powered pistons, water and lava flow, and explosions crossing the boundary with unprotected controls. A second powered sticky piston extends into wilderness, then attempts to pull a stone block out of a claim when power is removed. The fixture checks retraction cancellation and the final head and stone positions. The client acknowledges the Nether position packet before the fixture checks the landing and places both halves of each bed. Real clicks verify that a wilderness bed near a claim stays intact and a distant bed explodes, leaving air or fire. The fixture also runs the host's fire tick with controlled random choices, checking both adjacent wool burning and spread across an air gap. A separate scheduled test lets the host tick the fire itself. The fixture temporarily raises bookshelf fire odds in its disposable world. A claimed shelf survives and claimed air remains empty while the wilderness shelf burns and wilderness air catches fire. The test records burn, ignite and spread events, checks final blocks and restores the odds.
- **Fire in rain** uses the [weather fixture](src/test/java/com/griefprevention/poseidon/BetaFixtureWeather.java) to start a storm and verify rain exposure at both test sites. The host's fire tick runs with controlled random choices. Rain extinguishes ordinary fire on stone and prevents exposed netherrack fire from spreading. Adding a roof while it rains allows fire to spread across an air gap and burn adjacent wool in wilderness. The same attempts leave the claimed air and wool unchanged.
- **Tundra and desert storms** use the same sites without a roof. The fixture temporarily changes the biome lookup at the test sites and drives the host's chunk tick with controlled precipitation rolls. During both storms the host reports no rain at the fire. Fire on stone survives its first tick. Netherrack fire spreads into air and burns adjacent wool in wilderness, while both attempts at the claim edge are cancelled.
- **Snow, ice and meltwater** compare the claim edge with the same local column in the next chunk. The desert stays clear and its water stays liquid. In tundra the host places snow on stone and freezes still water on both sides. Snow and ice survive a low-light tick and thaw after glowstone lights the site. A second pair of sources freezes and thaws one block farther out. Opening a channel lets the meltwater flow in wilderness while the claimed destination stays dry. The fixture checks block states and the host's formation, fade and flow events, then restores the original biome provider and random state.
- **Lightning** uses actual server bolts in the rain. The fixture briefly sets the world's difficulty field to 2 to exercise ignition at strike time, then restores it. It clears the wilderness fire and checks again after 38 ticks. Both the initial strike and later flashes ignite the wilderness site and leave the claimed site empty. On unpatched b1092 and Poseidon V2, lightning transformed both pigs into zombie pigmen. The regression checks that bolts inside and outside the boundary leave the claimed pig alive, while the wilderness pig becomes a zombie pigman.
- **Event probes** check break authorization across 3D and nested subdivisions and an L-shaped claim, sticky piston retraction and incendiary explosion priming. Unit tests cover defaults, invalid or missing account IDs, broken account providers, unmarked imports and mode changes.
- **Still unverified** are plugins that cancel or redirect overflow drops, permanent cart migration between worlds, natural portal traversal, changing a switch while a cart is on it, cart collisions, plugin-defined inventories, live account authentication, a graphical client, other combat and vehicle types, random lightning strikes, storms in naturally generated desert and tundra terrain, asynchronous permission providers, every redstone and terrain update, and plugins or mods bypassing Bukkit events. The suite does not establish full protection coverage or production readiness.
