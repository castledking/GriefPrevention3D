# Experimental Quilt server adapters

## Ranged Quilt candidate

`./gradlew -PlegacyPlatforms=true :quilt-26.4:checkRangedQuilt` builds a single server JAR in this module’s `build/ranged/`. Its [packager](ranged.py) checks the [gameplay matrix](../legacy-tests/modern/results.csv) and emits `build/reports/ranged.json` with the exact game versions, SHA-256, size and publication disabled. Install only one GP3D JAR.

| Minecraft | Tested Quilt Loader | Fabric API |
| --- | --- | --- |
| 1.14.4, 1.15.2, 1.16.5, 1.17.1, 1.18.2, 1.19.4, 1.20.1, 1.21.1, 1.21.11, 26.1, 26.2, 26.3 | 0.30.2 | Required. Install the build for that Minecraft version. |
| 26.4, 26.4.1 | 0.31.0-beta.9 | Omit Fabric API. Use Java 25. |

The [Java 8 bootstrap](src/ranged/java/com/griefprevention/fabric/bootstrap/RangedQuiltBootstrap.java) and the mixin gate share the packaged adapter index. The earlier releases use the existing Fabric bootstrap including its API check. On 26.4.x it selects the relocated standalone implementation below and enforces the higher Quilt Loader minimum. The metadata lists only the exact tested Minecraft versions. The mod ID, alias file, translations and claim data are shared with the Fabric split.

To reproduce the checks, use the [modern client runner](../legacy-tests/modern/README.md) and the ranged JAR for each Minecraft version in the table. Select `--platform quilt` and the listed `--loader`. For 26.4 and 26.4.1, include `--quilt-standalone` to omit Fabric API and verify the standalone adapter inside the same JAR. On earlier releases, `/gpstatus` identifies the underlying Fabric adapter. The Quilt loader log identifies the mod as GriefPrevention3D for Quilt.

### 20.0.0 test results

On 2026-12-26 the same ranged JAR passed 28 dedicated server boots across all 14 versions above. The tests used cached libraries with QuiltServerLauncher. Each version verified adapter classes, Mixin targets, client claim creation and persistence after restart. Minecraft 1.14.4 through 1.16.5 used the menu tests. The seven profiles from 1.17.1 through 26.1 used the basic client tests. Several of these profiles logged a vanilla flat-world generator warning during setup.

The four profiles from 26.2 through 26.4.1 ran the two-client protection tests, including trust changes, containers, entities, pistons, water, TNT, hoppers and minecarts. These results cover the tested actions only. Third-party mod interactions, other automation and visual rendering remain unverified.

## Standalone 26.4 adapter

This build targets Minecraft **26.4 and 26.4.1** with Java 25. Both were tested with Quilt Loader 0.31.0-beta.9. Use the standalone JAR by itself in the test server's `mods` directory. It shares the Universal mod ID. Installing both would load conflicting implementations. No GP3D client mod is required.

On these two releases the matching Fabric API requires Fabric Loader 0.20.0. The tested Quilt Loader reports Fabric compatibility at 0.19.5. As a result, the normal Universal plus Fabric API installation stops during dependency resolution. Earlier profiles can use the ranged Quilt JAR or Universal with their matching Fabric API.

Quilt implements Fabric Loader's initializer and metadata APIs. The standalone JAR uses those entry points and five required server Mixins for command registration, lifecycle, player events, block and item actions, and entity interactions. It compiles the existing `fabric-common` sources against the official game names from the 26.x build. The shared runtime still handles claims, protections, configuration, translations, persistence and visualization. The package excludes the Universal initializer and has no runtime dependency on Fabric API callbacks. It does not supply a Fabric API addon bridge.

## Build and test

From the repository root, with JDK 25 and Python 3, run

```sh
./gradlew -PlegacyPlatforms=true :quilt-26.4:check
./gradlew -PlegacyPlatforms=true :quilt-26.4:checkQuiltServers
```

The first command checks the JAR in `platforms/quilt-26.4/build/libs/` for metadata, required Mixins and resources, binary dependencies, bytecode and the 5 MB limit. It writes local candidate metadata to `platforms/quilt-26.4/build/reports/quilt.json` with publication disabled. The module is excluded from regular and JitPack builds.

The server task uses the existing Fabric 0.20.1 test caches for the vanilla server files and previously accepted EULAs. It installs Quilt in disposable directories and skips Fabric API. The [modern runner](../legacy-tests/modern/README.md) also accepts a different cache with `--server-dir`. It checks GP3D's Quilt status, class loading and Mixin target loading during both boots.

On 2026-12-25 both versions loaded 143 adapter classes and 57 Mixin targets. Two clients verified chest access, torch breaking, cow damage, armor stand equipment, the difference between container and build trust, persistence after restart, trust revocation and claim block refunds. This covers those actions only. Unverified cases include other Quilt mods, addon integration, automation, graphical rendering and complete environmental protection. Keep this adapter experimental.
