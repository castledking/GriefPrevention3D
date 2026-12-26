# Bukkit 1.7.10 compatibility tests

This target uses the existing Bukkit implementation in the normal plugin and universal JARs.
It requires Java 8 on the server. Claim files, UUIDs, public claim APIs, and the shared
geometry and accounting code stay unchanged. A client needs no GP3D installation.
These tests cover selected features. Production readiness and full protection coverage
remain unverified.

## Findings

| Local fixture | Observed result |
| --- | --- |
| Bukkit API 1.7.10-R0.1, build 20140817.175650-8 | Java 8 link checks and test plugin compilation passed. |
| CraftBukkit b3108jnks, Minecraft 1.7.10 | Dedicated startup, two clients, event checks and restart passed. |
| [Spigot 1649](https://www.spigotmc.org/threads/our-dmca-response.28772/), Minecraft 1.7.10 | Dedicated startup, two clients, event checks and restart passed. |
| [Crucible 5.4](https://github.com/CrucibleMC/Crucible/releases/tag/v5.4) | Two FML connections, Bukkit checks and Forge fake-player block events passed on a clean server. Modpack compatibility is open. |
| [Thermos 57](https://github.com/CyberdyneCC/Thermos/releases/tag/57) and [58 alpha](https://github.com/CyberdyneCC/Thermos/releases/tag/58), Forge 1614 | Both stock distributions rejected GP3D before enable. The bundled SpecialSource 1.7-SNAPSHOT remapper failed at ASM `FieldVisitor.visitTypeAnnotation`. |
| Original Cauldron | Untested. The original repository was unavailable and no original binary was verified. Both hybrids above identify themselves as Cauldron in their Bukkit banner. |

For diagnosis, a disposable Thermos 58 instance used SpecialSource 1.7.4 from Crucible in
place of its bundled remapper. This configuration passed the client, restart and fake-player
checks. The stock distribution remains incompatible. No replacement library is distributed.
Disabling the custom class loader for the plugin and its probe on 57 and 58 also failed.
The loader returned before instantiating the plugin and CraftServer stopped in `loadPlugins`.
Removing type-use annotations alone still failed on Java 8 static interface calls.

On 1.7.10 the server supplies Guava 10. The name cache uses its expiring `MapMaker` on
that version. The plugin registers the ordinary player listeners without resolving the
1.8 armor-stand event and sends numeric block changes through Bukkit. Legacy sticky
retractions report a facing and no moved-block list. The handler checks the single source
two blocks ahead. Pre-1.13 chests join automatically, so placing across ownership boundaries
is rejected. Opening an existing double chest checks both halves, as do hopper transfers
when `GriefPrevention.Claims.HoppersRequireBuildTrust` is enabled.

## Reproduce locally

Use a trusted local 1.7.10 API, a server distribution you are authorized to run, an existing
accepted Minecraft server `eula.txt`, the project's Gradle JDK, a Java 8 toolchain and
Python 3. Run from the repository root. The verification tasks are opt-in. They do not
fetch servers, accept the EULA, or include the test plugin in release artifacts.

```sh
./gradlew -Pjitpack=true :checkBukkit1710 \
  -Pbukkit1710Jar=/path/to/bukkit-api-1.7.10.jar

./gradlew -Pjitpack=true :testBukkit1710Server \
  -Pbukkit1710Jar=/path/to/bukkit-api-1.7.10.jar \
  -Pbukkit1710Server=/path/to/server.jar \
  -Pbukkit1710Eula=/path/to/accepted/eula.txt
```

The server test defaults to the local `:jar` output. To test the universal artifact,
build `:universalJar` first and append `-Pbukkit1710Plugin=/path/to/universal.jar`.
For hybrids, also supply `-Pbukkit1710Libraries=/path/to/unpacked/libraries` pointing
at the directory containing `net/`, `com/` and the remaining libraries. This selects
the FML handshake and extra Forge checks. Use the standalone Bukkit API for the link check.

The runner copies its inputs into a disposable directory and binds the offline server and
both clients to loopback. Use an isolated test environment with external networking disabled.
The recorded runs used a private network namespace and Java 8u502. Old server update
checkers may log failed outbound lookups. Never install the probe on a live server.

## What the checks establish

* Two non-operator protocol-5 clients run claim creation, trust, extension, revocation
  and abandonment commands. The guest attempts real chest opens. The owner receives
  glowstone and gold block-change packets and the guest is checked for marker leakage.
  Restart reuses the same flat files, players and world.
* The test plugin creates a 3D subdivision, a shaped subdivision with a nested child
  and an L-shaped top-level claim. It checks their edges, floors, ceilings and cutouts
  before and after restart.
* The probe dispatches Bukkit events through the server plugin manager for placement,
  breaking, cow damage, player combat, explosions, fire, fluids, sticky piston movement,
  double chests and hoppers. These checks verify listener decisions. A complete in-world
  physics test, graphical client rendering, database migration and a modpack run remain open.
* The hybrid probe posts Forge break and place events for vanilla stone with
  `FakePlayerFactory.getMinecraft`. It requires cancellation inside a claim and allows
  wilderness actions. [Crucible](https://github.com/CrucibleMC/Crucible/blob/v5.4/patches/net/minecraftforge/event/world/BlockEvent.java.patch)
  and [Thermos](https://github.com/CyberdyneCC/Thermos/blob/57/patches/net/minecraftforge/event/world/BlockEvent.java.patch)
  bridge these events into Bukkit. Their interaction bridges have special cases for
  `[CoFH]` in [Crucible](https://github.com/CrucibleMC/Crucible/blob/v5.4/patches/net/minecraftforge/event/ForgeEventFactory.java.patch)
  and [Thermos](https://github.com/CyberdyneCC/Thermos/blob/57/patches/net/minecraftforge/event/ForgeEventFactory.java.patch).
  Custom machines, inventories, mod-specific fake players and direct world writes can use
  other paths. Require separate protection tests for those before enabling a modpack.

## Crucible machine test

The extra mod registers a block and ticks a custom tile just outside a live claim. It tries to change stone to gold at two locations and count the diamonds in two chests. The test validates both target claims and the unclaimed control before dispatch. It deliberately fails when the claimed operations succeed.

| Crucible 5.4 with Universal | Claimed block after tick | Claimed chest | Unclaimed control |
| --- | --- | --- | --- |
| Plugin alone | Gold, **failed** | Read three diamonds, **failed** | Gold and one diamond |
| Plugin plus GP3D Crucible companion | Stone, passed | No tile returned, passed | Gold and one diamond |

Only the companion configuration passed this machine test. Both loaded the plugin and passed the vanilla stone fake-player events. Reproduce the positive case with the same inputs as above and the additional flags below. Omit `-Pbukkit1710Bridge=true` while retaining `-Pbukkit1710Machine=true` to reproduce the expected failing control.

```sh
./gradlew -Pjitpack=true -PlegacyPlatforms=true :testBukkit1710Server \
  -Pbukkit1710Jar=/path/to/bukkit-api-1.7.10.jar \
  -Pbukkit1710Server=/path/to/Crucible-1.7.10-5.4.jar \
  -Pbukkit1710Libraries=/path/to/libraries -PlegacyEula=/path/to/accepted/eula.txt \
  -Pbukkit1710Machine=true -Pbukkit1710Bridge=true
```

The [companion](../forge-1.7.10/README.md) shares the native Forge tile hooks and uses Bukkit for the actual claim lookup. Never install the native Forge protection mod at the same time. The companion remains experimental. More machines, inventory wrappers and modpacks need individual tests.
