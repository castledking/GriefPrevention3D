# Experimental Quilt server adapter

This build targets Minecraft **26.4 and 26.4.1** with Java 25. Both were tested with Quilt Loader 0.31.0-beta.9. Use the standalone JAR by itself in the test server's `mods` directory. It shares the Universal mod ID. Installing both would load conflicting implementations. No GP3D client mod is required.

On these two releases the matching Fabric API requires Fabric Loader 0.20.0. The tested Quilt Loader reports Fabric compatibility at 0.19.5. As a result, the normal Universal plus Fabric API installation stops during dependency resolution. Earlier working Quilt profiles continue to use Universal and their matching Fabric API.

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
