# GP3D on Beta 1.7.3 Bukkit servers

**Experimental, functionally tested.** This server-only plugin targets the 2011 Bukkit event API. Its separate Java 8 JAR embeds the shared legacy command layer and GP3D core. It doesn't bundle a server or require a client mod. Never install it alongside the modern Bukkit plugin. Modern Bukkit addon APIs are unavailable on this target.

## Build and install

From the repository root with a Gradle-compatible JDK and a Java 8 test toolchain installed, run

```sh
./gradlew -PlegacyPlatforms=true -Pjitpack=true :poseidon:jar :poseidon:test
```

Copy only `platforms/poseidon/build/libs/GriefPrevention3D-Poseidon-b1.7.3.jar` to the server's `plugins/` directory. Verify the log includes `[GP3D] Beta protection active` before admitting players. A bad identity mode, unreadable store or missing required event during initialization triggers login refusal. Keep backups and test against a copy of the world.

The adapter uses unique Bukkit world names as keys and limits Y to 0–127. Keep world names stable across restarts and dimension changes. All platform data lives under `plugins/GriefPrevention3D-Beta/`. The `data/` directory holds the identity marker, shared claim and player files, claim block settings in `config.yml` and optional UTF-8 overrides in `messages.properties`. See [default messages](../legacy-common/src/main/resources/gp3d-legacy.properties). Claim block delivery uses online minutes.

## Identity and migration

**Authenticate every player before allowing play.** In the default `mode=name` setting in `identity.properties`, the exact case-sensitive username owns land, trust and balances. Names must match `[A-Za-z0-9_]{1,16}`. A name change creates a different identity. Anyone who can reuse the old name can access the old claims. Offline servers require a trusted authentication layer that also prevents bypass, name reuse and impersonation. The plugin logs a warning in name mode. It never transfers ownership on login.

Use `mode=authenticated-uuid` only when the host verifies online accounts and returns permanent account UUIDs with no offline or random fallback. Set it before first launch on a new store. Original CraftBukkit exposes only an entity UUID and cannot use this mode. The adapter requires online mode and a player account API. It rejects the player if the API fails, returns no UUID or supplies an invalid UUID version or variant. A syntactically valid UUID alone cannot prove authentication.

The adapter refuses mode changes against an existing store and refuses to guess the identity mode of unmarked data. To migrate a name-mode store, stop the server, back it up and independently verify an exact `Name=UUID` mapping for every owner, trust entry and player record. Put one pair per line in a UTF-8 file. Export into a **new** directory outside the source.

```sh
./gradlew -PlegacyPlatforms=true -Pjitpack=true :legacy-common:migrateIdentities \
  --args='/srv/beta/plugins/GriefPrevention3D-Beta/data /srv/beta/export /srv/beta/verified.txt'
```

Review the export, retain the old store separately, install the verified export as `data/` and set `mode=authenticated-uuid` before restarting. Never edit `data/identity.mode` to bypass migration.

## Commands and hooks

`griefprevention.claims` defaults to everyone. `griefprevention.adminclaims` defaults to operators. Use `/gp3d` in game and supply an exact connected name for trust changes.

- `/gp3d claim [radius]`, `3d <radius> <height>`, `admin [radius]`, `sub <radius> [height]`
- `/gp3d shape <x,z> ...` and `subshape <x,z> ...` for orthogonal outlines
- `/gp3d resize <radius> [height]`, `extend <direction> <amount>`, `merge <id>`, `delete`
- `/gp3d trust <name> [access|container|build|manage]`, `untrust <name>`, `pvp`, `blocks`, `show`

Right-click with a stick (280) to inspect a claim. Gold block changes (41) are sent only to that player in loaded chunks. The adapter restores the actual blocks on the next preview or after 200 ticks.

The listener uses `Event.Type` and explicit executors. It checks both halves of double chests, beds and doors, every moved piston position, the liquid destination, ignition and burning, inventory access, interactions, projectiles, paintings and vehicles. Unknown actors cannot build or use containers in claims. Beta hosts may ignore edits to an explosion's block list, so a blast that would damage protected blocks is cancelled as a whole. Incendiary explosions can place fire before the block damage event. The adapter clears the fire flag near claims at prime time and blocks explosive bed use near claims outside the normal dimension.

## Reproduce the compatibility tests

```sh
./gradlew -PlegacyPlatforms=true -Pjitpack=true :poseidon:smokePoseidon
./gradlew -PlegacyPlatforms=true -Pjitpack=true :poseidon:smokePoseidon \
  -PposeidonServerJar=/absolute/path/to/server.jar -PposeidonJava=/absolute/path/to/java
```

The default uses the pinned Poseidon server from its [Maven repository](https://repository.johnymuffin.com/repository/maven-public/). The smoke task creates fresh offline loopback worlds, a local profile lookup stub and a test-only fixture under `build/smoke/`. **Never deploy the fixture.** It can place blocks, grant items and teleport players. The harness drives two protocol 14 clients through two name-mode launches. A third launch intentionally tries authenticated UUIDs on the offline host. The expected refusal in `pass-2.log` must match the actual disconnect packet, and the original identity marker must remain intact.

| Server | Tested JVM | Evidence |
| --- | --- | --- |
| [Project Poseidon 1.1.12-261108-0541-6943873](https://github.com/retromcorg/Project-Poseidon/releases/tag/1.1.12-261108-0541-6943873) | 8 | Default compile API, loopback suite |
| [Project Poseidon V2 2.0.0-rc-5](https://github.com/legacyminecraft/Project-Poseidon-V2/releases/tag/2.0.0-rc-5) | 25 | Same plugin, loopback suite |
| [UberBukkit 2.0.2-241217-1442-3a5552b](https://github.com/Moresteck/uberbukkit/releases/tag/2.0.2-241217-1442-3a5552b) | 8 | Same plugin, loopback suite |
| [CraftBukkit 26bd45c2](https://hub.spigotmc.org/stash/projects/SPIGOT/repos/craftbukkit/commits/26bd45c2336259d1499b7038ecdeafe34992029b) with [Bukkit 79ac053e](https://github.com/Bukkit/Bukkit/commit/79ac053ef657886be7c0e1520310f91546aad198) | 8 | Original 2011-08-15 source compiled locally, loopback suite |

The original server was assembled from both revisions' unchanged Java sources with the Beta 1.7.3 mapped Minecraft server dependency, Guava r03, Ebean 2.7.3, jopt-simple 3.2, JLine 0.9.94, JSON.simple 1.1 and SnakeYAML 1.7. Earlier Bukkit builds that lack the required event or permissions API remain unverified.

Review the server logs even after a pass. The original CraftBukkit network writer sometimes logged a closed socket at disconnect. UberBukkit logged a truncated `Thread-2` exception after saving chunks and starting a second shutdown. Both processes exited successfully and reloaded the saved claim on restart.

- **Wire interactions** cover login, claim creation, trust changes, resize, extension, deletion, reconnect after restart, chest access, torch placement and digging, cross-boundary flint and steel, stick marker packets and restoration.
- **Combat** uses a client to strike a boat and a player with a diamond sword, then fire a bow across a claim edge with PvP disabled. The same actions are repeated in wilderness. The fixture checks actual hits and shooter attribution, cancellation, boat destruction and player health after spawn immunity expires.
- **World checks** compare powered pistons, water flow and explosions crossing the boundary with unprotected controls. Real client clicks on Nether beds verify that a wilderness bed near a claim stays intact and a distant bed explodes. The fixture also runs the host's fire tick with controlled random choices, checking both adjacent wool burning and spread across an air gap. Only the test fixture links the internal fire routine.
- **Event probes** check break authorization across 3D and nested subdivisions and an L-shaped claim, sticky piston retraction and incendiary explosion priming. Unit tests cover defaults, invalid or missing account IDs, broken account providers, unmarked imports and mode changes.
- **Still unverified** are live account authentication, a graphical client, other combat and vehicle types, weather-dependent or unattended fire spread, every redstone and terrain update, and plugins or mods bypassing Bukkit events. The suite does not establish full protection coverage or production readiness.
