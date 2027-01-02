<p align="center">
<img alt="GriefPrevention3D" width=100% height=auto src="https://repository-images.githubusercontent.com/1022939485/9479cc6a-2fd9-43b4-80bb-f5cc3984e0a4">
</p>

<p align="center">
    <a href="https://modrinth.com/plugin/griefprevention-3d"><img alt="Download on Modrinth" src="https://img.shields.io/badge/Download%20on-Modrinth-1bd96a?style=for-the-badge&logo=modrinth&logoColor=white"></a>
    <a href="https://discord.com/invite/pCKdCX6nYr"><img src="https://img.shields.io/badge/Discord-Community-5865F2?style=for-the-badge&logo=discord&logoColor=white" alt="Discord Community" /></a>
    <a href="https://github.com/castledking/GriefPrevention3D/issues"><img src="https://img.shields.io/badge/GitHub-Issues-181717?style=for-the-badge&logo=github" alt="GitHub Issues"></a>
    <a href="https://github.com/castledking/GriefPrevention3D/wiki"><img src="https://img.shields.io/badge/GitHub-Wiki-181717?style=for-the-badge&logo=github" alt="GitHub Wiki"></a>
</p>

Stop _responding_ to grief and prevent it instead. GriefPrevention stops grief before it starts automatically without any effort from administrators, and with very little (self service) effort from players.

**GriefPrevention3D** is a fork of the popular **GriefPrevention** plugin that adds full 3D subdivision support to land claims. Players can now create subdivisions with precise height boundaries for more complex builds.

##### [Watch this video](https://www.youtube.com/watch?v=hKrA6NXn7Sc) to learn more how GriefPrevention works in-game.
[![GriefPrevention Youtube Tutorial](https://img.youtube.com/vi/hKrA6NXn7Sc/0.jpg)](https://www.youtube.com/watch?v=hKrA6NXn7Sc)

---

## Combat borders (Bukkit, Fabric and NeoForge)

To stop combat-tagged players from retreating into PvP-safe claims, set `AntiBorderHopping.Enabled` to `true` in the existing PvP section of `config.yml`. On existing Fabric and NeoForge installations, add the missing keys under the existing `GriefPrevention.PvP` section. The defaults are shown below.

```yaml
GriefPrevention:
  PvP:
    CombatTimeoutSeconds: 15
    AntiBorderHopping:
      Enabled: false
      BlockTeleports: true
      ShowBarrier: true
      BarrierRadius: 4
      PushBackForce: 0.6
```

Keep GP3D's combat timeout above zero. Both combatants use that timer, even when entering their own claims. On Fabric and NeoForge, successful PvP hits start or refresh the timer and death or disconnect clears it. The border follows existing PvP protection settings and 3D subdivision heights. Players already in a protected area can move around or leave.

- `BlockTeleports` blocks player teleports into safe claims, including pearls and command teleports.
- `ShowBarrier` shows each tagged player a red glass wall as they approach a safe claim. The wall stays visible while they stand still or press against it. It follows the boundary as they move and disappears when they leave range or combat ends. Only air blocks appear as glass, and the world stays unchanged. Turning off the wall leaves entry protection active.
- `BarrierRadius` sets the preview distance in blocks, from 1 to 8. The default is 4. Every three ticks, GP3D checks nearby boundaries and updates only the blocks that changed.
- `PushBackForce` controls horizontal knockback from 0 to 4. Set it to 0 to block entry without knockback.

## Key Features

### Player-owned 3D main claims

Starting in 20.0.2, different players can own claims at the same X and Z coordinates at separate heights. This works on Bukkit (including Beta), Fabric, Quilt, NeoForge, Forge 1.7.10, Babric, Legacy Fabric, Ornithe and [Endstone](platforms/endstone/README.md). Existing claims keep their boundaries.

In `plugins/GriefPreventionData/config.yml`, add or edit these keys under the existing `GriefPrevention.Claims` section. Restart the server after editing. Modern Bukkit, Fabric, Quilt and NeoForge also support `/gpreload`.

```yaml
GriefPrevention:
  Claims:
    AllowBasicClaims: true   # Set to false to require 3D player claims
    Allow3DClaims: true      # Defaults to false when basic claims are allowed
    Maximum3DClaimHeight: 0  # Set to 64 to allow up to 64 layers
    Minimum3DClaimSize: 5    # Minimum on each of the three axes
    Use2DClaimBlockCostFor3DClaims: true
```

To require 3D player claims, set `AllowBasicClaims: false`. This enables 3D mode even if `Allow3DClaims` is off. Players still need the usual permissions. The shovel starts in 3D mode and `/basicclaims` returns to it. Players cannot create new full-height claims, including shaped ones. Admin claims and subdivisions keep their own rules.

With 3D required, `/claim`, a radius and a width × length use `Minimum3DClaimSize` for the height. The claim starts at the player's feet and shifts down near the build limit. Bukkit's automatic first-chest claim centers that height on the chest and fits it within the world's limits. The configured radius must fit the minimum width and length. With the defaults, the first chest can protect a 9 × 9 × 5 area.

`Maximum3DClaimHeight` limits player-owned 3D main claims on creation and resize. Both the floor and ceiling count. A limit of 64 allows Y 0–63. Leave it at `0` for unlimited height, or set it at least as high as `Minimum3DClaimSize`. Existing columns and taller claims stay protected. Players can shrink them within the old boundaries. Growth must meet the current limits.

By default, a player pays for width × length. Set `Use2DClaimBlockCostFor3DClaims` to `false` to charge for width × length × height. A 5 × 5 × 5 claim costs 25 blocks by default or 125 with volume pricing. Each extra layer costs 25 blocks with volume pricing. Ordinary 2D claims keep their usual cost. Subdivisions and admin claims stay free.

Changing this setting recalculates the cost of existing 3D main claims on reload or restart. It leaves their boundaries, trust and earned blocks intact. Players who go over budget can still shrink or abandon claims. Use `/claimslist` to check the balance.

Use `/claim mode basic3d` or `/3dc` and right-click opposite corners with a golden shovel. Both clicked blocks count. The other shortcuts are `/3dbasicclaims`, `/3dclaims` and `/basicclaims3d`. When basic claims are enabled, use `/basicclaims` to return to full-height claims. The existing `/claim mode 3d` command still creates subdivisions.

| Command | Result with basic claims allowed |
| --- | --- |
| `/claim create 12 10` | A centered 12 × 10 full-height claim costing 120 claim blocks |
| `/claim create 5 5 5` | A 5 × 5 claim from your feet through four blocks above you, costing 25 claim blocks by default |
| `/claim create 5` | The existing square radius command |

For example, a tunnel at Y 55–59 and a shop at Y 60–64 can have different owners and trust lists. Ordinary main claims still reserve the whole column. To resize a 3D claim, select a corner in `/3dc` mode and click its new position. Scroll resizing also works on modern Bukkit, Fabric, Quilt and NeoForge. Height-limited player claims cannot be merged.

The `griefprevention.3dclaims` permission defaults to true under `griefprevention.claims` on servers with permission trees. Native Forge 1.7.10, Babric and historical servers without a permissions provider use the player default. On those servers, the claim settings apply server-wide. The usual creation limits and shovel requirements still apply.

With basic claims allowed, turning off `Allow3DClaims` prevents new personal 3D claims and resizing while keeping existing protections. On historical servers and Endstone, the older `/claim 3d <radius> <height>` player command now follows this switch and the three-axis minimum too.

### Vehicle damage

On Bukkit and modern Fabric, Quilt and NeoForge servers, set `GriefPrevention.Claims.VehiclesRequireBuildTrust` to `true` to require build trust for damaging boats, minecarts and protected mounts. Container trust still opens chest minecarts. New configs default to `true`. If you are upgrading, check for an existing `false` value, which keeps the old behavior.

### Other claim types

- **3D Subdivisions**
  Create subdivisions with exact Y-level boundaries.
  ```
  /3dsubdivideclaims
  ```
  Use this command to switch to 3D subdivision mode.
####
- **3D Admin Claims**
  Create free, height-bounded administrative claims with exact Y coordinates.
  ```
  /3dadminclaims
  ```
  Use this command or `/aclaim mode admin3d` to switch to 3D admin claim mode.
  Requires the `griefprevention.adminclaims` permission.
####
- **Shaped Claims / SubClaims**
  ```
  AllowShapedClaims: false
  AllowShapedSubClaims: false
  ```
  Enable `AllowShapedClaims` for `/shapedclaims` and `AllowShapedSubClaims` for shaped subdivisions.
  Use `/ssc` for an ordinary shaped subdivision. To give it a floor and ceiling, enable
  `Allow3DSubdivisions` as well and use `/3dssc`, `/3dshapedsubdivideclaims` or `/claim mode 3dshaped`.

  1. Right-click the first corner inside your claim with a golden shovel. Its Y sets the starting level.
  2. Trace the outline along X and Z, then click the first column again. The outline stays flat on uneven terrain.
  3. Click any block at the other height in the same world. For example, starting at Y=70 and ending at
     Y=66 includes all five layers from 66 through 70. The same Y creates a single layer.

  Both heights must fit the parent claim. Volumes can stack in the same columns if they share no layers.
  The Paper permission is `griefprevention.3dshapedsubdivideclaims`. The ordinary 3D and shaped subdivision
  permissions must also be available. Use `/bc` to return to basic mode.
####
- **Merge Claims**
  Merge two of your claims into a single larger claim.
  ```
  /mergeclaims
  ```
  Stand in the first claim and run `/mergeclaims`, then go to the second claim and run `/mergeclaims` again or right-click with your golden shovel. Both claims and the area between them become one claim.
  Can also be done with `/shapedclaims` — shape a path that overlaps another claim you own and they merge automatically.
####
- **Nested Subclaims**
  ```
  AllowNestedSubClaims: false
  ```
  Set to **true** to allow subdivisions inside other subdivisions.
####
- **Visualization Glow**
  ```
  VisualizationGlow: false
  ```
  Set to **true** to enable glowing claim boundary visualization. (Requires 1.19.4+)
####
- **Unified Command Handler**
  In **GriefPreventionData/alias.yml**:
  ```
  enabled: true
  ```
  Provides unified commands like:
  `/claim create`
  `/claim trust`
  `/claim abandon`
  [View Docs](https://github.com/castledking/GriefPrevention3D/blob/master/src/main/resources/alias.yml)
####
- **Neighbor Trust & Minimum Distance**
  ```
  GriefPrevention:
    Claims:
      MinimumDistance: 0
  ```
  Enforce a minimum distance between top-level claims to prevent claim spam and overcrowding. When set, players cannot create claims within the configured distance of another player's claim.
  - `/claim trust <player> neighbor` — Grant a player neighbor trust so they can bypass minimum distance checks for your claims.
  - `/neighbortrust <player>` (alias: `/distancetrust <player>`) — Standalone command for the same purpose.
  - `/claim distance check` — Show the configured minimum distance and list nearby claims.
  - `/claim distance toggle` — While standing in your own claim, toggle whether ALL players can bypass minimum distance for that claim.
  - Existing nearby claims auto-grant neighbor trust to each other, cleaned up automatically when claims are abandoned.
####
- **Scroll Resize**
  Hold the shovel and use `/scrollresize` or `/sr`. Aim at a wall and scroll to preview a change.
  At a corner, face the wall you want to move. The tool selects one adjoining edge automatically.
  Look straight up or down through the footprint to move a 3D ceiling or floor. Scroll up to push the
  selected face away and down to pull it closer. Right-click to apply. On Paper, left-click, drop
  or swap hands to cancel.
####
- **Wither Explosion Toggle**
  `/witherexplosions`
  Use this command to toggle wither explosions inside your claim.
####
- **Claim kit**
  Use `/claimkit` or `/claim kit` to receive a golden shovel and a stick once per day by default. Administrators can [change the items and delay](platforms/LEGACY-PLATFORMS.md#claim-kits).
####
- **Server downloads**
  When upgrading from the 19.x Universal JAR, back up your claims and replace that JAR with [one 20.x build](#server-downloads) matching your server. Players do not need GP3D on their clients.
- **Bedrock testing**
  The [experimental Endstone plugin](platforms/endstone/README.md) is a GitHub-only wheel labeled `20.0.6+bedrock`. Install the `.whl` in `plugins/` and keep online authentication enabled. Natural fire can still spread into claims by default.
####
### Subtle Changes
  - **Per-Player Locale**: Enabled by default. Players receive messages in their client language when a translation is available, falling back to English. See [Supported Languages](#supported-languages) for the full list. Disable with `PerPlayerLocale: false` in config.yml.
  - **Action Bar Messages**: You can now define a list of message keys that should be chosen to be shown in the action bar instead of chat.
  - **Rate Limited Messages**: Denials that repeat on their own — an arrow bouncing off a claimed decorated pot, a swing at a claimed animal, a piston placed outside a claim — are sent at most once per 10 seconds, counted separately for each message so one denial never hides another.
  - **Prevent climbing on rejected blocks**: Set `GriefPrevention.Claims.PreventBlockPlaceClimbing: true` and run
    `/gpreload` to return players to a recent supported position when they try to jump on or climb blocks GP3D
    refuses to place, including ladders and vines outside their collision shapes. The option is off by default
    and is available on Bukkit/Paper and Fabric. It checks real support, respects claim bypass, and allows
    ordinary jumping and climbing on real ladders.
  - Resizing a claim now selects it and is accessible using common commands like `/claim abandon` or `/claim trust` during that resize session
  - `/restrictsubclaim` while standing in main claims now instantly restricts all subdivisions inside
  - `/trustlist` now shows inherited permissions
  - Manage trust uses `/managetrust` and `griefprevention.managetrust`. Permission-node trust uses
    `/permissiontrust <permission> <access|container|build|manage>` or
    `/aclaim trust permission <permission> <type>`. It requires `griefprevention.permissiontrust`, inherited
    by `griefprevention.adminclaims`; bare dotted nodes and bracketed `[permission.node]` targets are accepted.
  - Split the `griefprevention.eavesdrop` permission to `griefprevention.eavesdrop.pm` & `griefprevention.eavesdrop.softmute` for more granular permission control
  - Various bug fixes and quality-of-life improvements
  - Full compatibility with original GriefPrevention features
  - Works with Spigot, Paper, Purpur, Folia, Fabric, and NeoForge
  - Maintains all anti-grief protections

## Supported Languages

GriefPrevention3D ships with translations for every language below. Set one for the whole server with
`Locale:` in `config.yml`, or leave `PerPlayerLocale: true` and each player is served their own client language,
falling back to English.

| Code | Language |
|------|----------|
| `en` | English |
| `cs_CZ` | Czech |
| `de_DE` | German |
| `es` | Spanish |
| `fr_FR` | French |
| `id_ID` | Indonesian (Bahasa Indonesia) |
| `ja_JP` | Japanese |
| `ms_MY` | Malay |
| `pl_PL` | Polish |
| `pt_BR` | Portuguese (Brazil) |
| `ru_RU` | Russian |
| `tr_TR` | Turkish |
| `uk_UA` | Ukrainian |
| `zh_CN` | Chinese (Simplified) |
| `en_PT` | Pirate Speak |

See the [Locale guide](https://github.com/castledking/GriefPrevention3D/wiki/Locale) for how to customise messages or
add a language of your own.

Tutorial links are editable separately from the surrounding help text. In the active
`Lang/messages_<locale>.yml` (or Fabric's `messages.yml`), change these entries and run `/gpreload`:

```yaml
Messages:
  SurvivalVideoURL: '&3&nbit.ly/mcgpuser&r'
  CreativeVideoURL: '&3&nbit.ly/mcgpcrea&r'
  SubdivisionVideoURL: '&3&nbit.ly/mcgpsub&r'
```

Keep `{0}` in `SurvivalBasicsVideo2`, `CreativeBasicsVideo2`, `SubdivisionVideo2` and `BookLink`
where the corresponding link should appear. With per-player locales enabled, each player receives
the link from their own language file.

<a id="server-downloads-for-2000"></a>

## Server downloads

Choose the loader and Minecraft version on [Modrinth](https://modrinth.com/plugin/griefprevention-3d#download). Every Java Edition download there is named `GriefPrevention3D.jar`. [GitHub releases](https://github.com/castledking/GriefPrevention3D/releases) include the platform in each filename.

| Version suffix | Server and Minecraft versions |
| --- | --- |
| `+bukkit` | [CraftBukkit Beta 1.7.3, Beta 1.8.1 and 18 releases from 1.0 to 1.7.9](platforms/LEGACY-PLATFORMS.md#combined-bukkit-download), plus Bukkit, Spigot, Paper, Purpur and Folia from 1.7.10 through 26.4.1 where available |
| `+fabric` | Fabric 1.14–26.4.1 with matching Fabric API |
| `+neoforge` | NeoForge 1.20.2–1.21.11, 26.1.2, 26.2 and 26.3. The 26.4.x builds remain on hold. |
| `+quilt` | [14 Quilt versions](platforms/quilt-26.4/README.md#ranged-quilt-candidate). Install matching Fabric API through 26.3. Omit it for 26.4 and 26.4.1. |
| `+babric` | Beta 1.7.3 with Babric mappings |
| `+forge` | Native Forge 1.7.10 |
| `+legacy-fabric` | Legacy Fabric 1.7.6–1.7.10 |
| `+ornithe` | Beta 1.7, 1.7.2, 1.7.3 and releases 1.7.6–1.7.10 on Fabric or Quilt. One JAR selects Gen1 or Gen2. [Beta Gen2 Quilt](platforms/historical-fabric/README.md#ornithe-gen2-beta-on-quilt) requires a server mappings overlay. |

Project Poseidon and UberBukkit use the same `+bukkit` file. Stop the server and back up the data folder before replacing an older Beta JAR. Install only one copy.

The historical and Quilt builds are experimental. Check the [tested server builds and known limits](platforms/LEGACY-PLATFORMS.md#packaging-and-release-policy) before upgrading. Forge/Bukkit hybrid builds remain outside this release.

## Documentation
For usage instructions, see the official [GriefPrevention documentation](https://r.griefprevention.com/docs).

## Addons
### [Addons](https://r.griefprevention.com/addons) provide additional features to GriefPrevention. Some of these addons are listed in [GitHub Discussions](https://r.griefprevention.com/addons)

### GPSend bonus transfers

The Bukkit build provides the `BonusTransfers` API used by the Folia-compatible GPSend 3.0.2 build. Use GP3D flat-file storage and set `claimblocks_type: 4` in GPSend. The sender can spend up to the smaller of their remaining claim blocks and their bonus balance. GPSend is optional. Database-backed accounts cannot use this transfer API.

GP3D records a payment in `plugins/GriefPreventionData/PlayerData/.gpsend.pending` before updating each player's file. If a write is interrupted, GP3D replays the saved balances. If recovery fails, keep the journal with the entire player data directory when making a backup. Deleting it can leave a payment only partly applied.

## Support
- [📖 Documentation](https://r.griefprevention.com/docs) - Learn how GriefPrevention works. Contains answers to most questions.
- [Issue Tracker](https://github.com/castledking/GriefPrevention3D/issues) - Report problems or bugs on the issue tracker. Check if someone else reported your issue before posting.
- [GitHub Discussions](https://github.com/castledking/GriefPrevention3D/discussions) - New ideas, feature requests, or other general discussions.
- [Discord Community](https://discord.gg/D6CeVTtJpF)

## Original Plugin
This is a fork of [GriefPrevention](https://www.spigotmc.org/resources/griefprevention.1884/) by RoboMWM.

## GriefPrevention Legacy

GriefPrevention Legacy is the "friendly" name of GriefPrevention version 16. GriefPrevention version 16 will continue to be officially supported with new updates and releases, and is currently the version we recommend for use on production servers.

GriefPrevention Legacy's development exists in the `legacy/v16` branch; be sure to target this branch if you intend to create any pull requests for GriefPrevention Legacy.

## Version 17 and above

Newer major versions of GriefPrevention are developed on the `master` branch. These new versions contain **breaking changes.** Please **do not** use these versions of GriefPrevention on production servers!

---

[GriefPrevention3D on FastStats](https://faststats.dev/project/griefprevention3d) · [GriefPrevention3D on bStats](https://bstats.org/plugin/bukkit/GriefPrevention3D/36062) · [Metrics and opt-out](https://github.com/castledking/GriefPrevention3D/wiki/Metrics)
