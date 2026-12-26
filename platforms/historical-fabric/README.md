# Historical Fabric and Quilt servers

Experimental dedicated-server adapters. Pick exactly one JAR matching both the Minecraft version and the server's **intermediary mappings**. Each file in `build/libs` starts with `GriefPrevention3D-`. No GP3D client install is required.

| Minecraft | Server profile | Loader tested | JAR suffix | Evidence |
| --- | --- | --- | --- | --- |
| Beta 1.7.3 | [Ornithe Gen2](https://meta.ornithemc.net/v3/versions/gen2/fabric-loader/b1.7.3/0.19.3/server/json) | Fabric 0.19.3 | `Ornithe-b1.7.3.jar` | Functional tests and restart |
| Beta 1.7.3 | [Ornithe Gen1 server](https://meta.ornithemc.net/v3/versions/gen1/quilt-loader/b1.7.3/0.31.0-beta.9/server/json) | Quilt 0.31.0-beta.9 | `OrnitheGen1-b1.7.3.jar` | Functional tests and restart |
| Beta 1.7.3 | [Babric upstream intermediary](https://meta.babric.glass-launcher.net/v2/versions/loader/b1.7.3/0.19.3/server/json) | Fabric 0.19.3 | `Babric-b1.7.3.jar` | Functional tests and restart |
| 1.7.10 | [Ornithe Gen2](https://meta.ornithemc.net/v3/versions/gen2/fabric-loader/1.7.10/0.19.3/server/json) | Fabric 0.19.3 | `Ornithe-1.7.10.jar` | Functional tests and restart |
| 1.7.10 | [Ornithe Gen2](https://meta.ornithemc.net/v3/versions/gen2/quilt-loader/1.7.10/0.31.0-beta.9/server/json) | Quilt 0.31.0-beta.9 | `Ornithe-1.7.10.jar` | Functional tests and restart |
| 1.7.10 | [Legacy Fabric](https://meta.legacyfabric.net/v2/versions/loader/1.7.10/0.19.3) | Fabric 0.19.3 | `LegacyFabric-1.7.10.jar` | Functional tests and restart |

**Known startup failure** — Quilt 0.31.0-beta.9 with the [Gen2 Beta profile](https://meta.ornithemc.net/v3/versions/gen2/quilt-loader/b1.7.3/0.31.0-beta.9/server/json) requests the `official` mapping namespace before loading the mod. Beta Gen2 supplies `clientOfficial` and `serverOfficial`. The Gen1 **server** profile supplies `official` and needs its own remap. Both working Quilt profiles load the Fabric metadata directly.

## Reproduce the checks

From the repository root with JDK 21 for Gradle, a discoverable JDK 8 toolchain for servers and clients, and Python 3.

```sh
./gradlew -Pjitpack=true -PlegacyPlatforms=true :historical-fabric:build
./gradlew -Pjitpack=true -PlegacyPlatforms=true -PlegacyEula=/path/to/eula.txt :historical-fabric:checkHistoricalServers
```

The second task runs real dedicated servers. Supply your existing accepted [Minecraft EULA](https://www.minecraft.net/eula) file with `-PlegacyEula`. The runner copies it into each disposable 1.7.10 server. Beta-only probes need no such file. First use downloads pinned servers, mappings and loader dependencies. Subsequent runs can use `--offline` with a populated cache. The [Beta version manifest](https://ornithemc.net/mc-versions/gen2/version/b1.7.3.json) identifies the archived server. Minecraft classes remain in local build output.

Each row runs twice in the same disposable directory under `build/`, with a new loopback port per boot. See `server-0.log` and `server-1.log` in the printed directory. To repeat one row after preparing the matrix, run from this module, for example `python3 -B matrix.py /path/to/jdk8/bin/java --target quilt-OrnitheGen1-b1.7.3 --offline`.

* The runner checks server-only metadata, Minecraft version, Java 8 bytecode and packaging exclusions. The shipped mod loads required Mixin targets during server startup.
* Two offline protocol clients (14 or 5) join, issue commands, click chests and use a stick. They check claim creation, resize, container and build trust, trust persistence across restart, revocation, deletion, 3D claims and subdivisions, concave claims, and gold block marker packets. These are headless protocol clients. Rendering is unverified.
* A separate test mod in `build/fixtures` stages the world and calls game methods. It checks placement, mining on both sides of 3D floors and ceilings, both arms and the notch of an L shape, boat attacks, explosion damage to boats and blocks, flowing water and fire. A non-network player copying the owner’s name or profile must fail to mine and place blocks. Never install the test mod on a shared server.
* Real arrow ticks exercise ownerless, untrusted, container-trusted and build-trusted attacks on boats, plus player damage with PvP off and on. Release 1.7.10 also checks that blocked arrows cannot ignite boats. Both versions exercise powered dispensers, piston extension, sticky pulls and ordinary retraction. A sticky piston with only its pull target inside a claim must leave the stone, head and base state intact. The ordinary piston in the same arrangement must retract.
* The 1.7.10 fixture checks hopper extraction below a 3D floor and insertion above its ceiling, access to a double chest spanning the boundary, dropper insertion, and minecarts overlapping the boundary. Each case has a permitted control. The minecart checks cover a chest cart within reach and a hopper cart collecting a specific loose item. The latter calls the game’s pickup method directly and verifies the original item and destination slot. It does not test selection among multiple nearby drops.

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

| Extra mod | Server profile | Observation |
| --- | --- | --- |
| [Legacy Fabric API 1.13.5](https://modrinth.com/mod/legacy-fabric-api/version/Znk9CSGQ) | Legacy Fabric 1.7.10 | Two-client suite and restart passed. The API’s permissions module warns about missing command and sign Mixin targets. Its permissions features remain unverified. |
| [Ornithe Standard Libraries 0.28.0](https://modrinth.com/mod/osl/version/k2srwhb5) | Ornithe Gen2 Fabric 1.7.10 | Two-client suite and restart passed. |
| OSL 0.28.0 | Ornithe Gen2 Fabric Beta | Two-client suite and restart passed with a test client that reads OSL’s packet 250 envelope. The plain protocol 14 decoder rejects that packet during login. |
| OSL 0.28.0 | Ornithe Gen2 Quilt 1.7.10 | Startup stopped in OSL when resolving Fabric Loader’s internal `McVersionLookup`. |
| OSL 0.28.0 plus [Legacy Fabric API 1.25.0 for Ornithe](https://modrinth.com/mod/legacy-fabric-api/version/mawrqsGF) | Ornithe Gen2 Fabric 1.7.10 | Startup stopped in the API’s registry mapping injection. |
| [StationAPI 2.0.0-alpha.6.5](https://maven.glass-launcher.net/releases/net/modificationstation/StationAPI/2.0.0-alpha.6.5/) | Babric Beta, Java 17 | Two-client suite and restart passed using StationAPI packet codecs. A standalone vanilla protocol 14 decoder rejects packet 254 during login. |

StationAPI assigns packet types at runtime. For this probe only, two protocol clients run on a worker thread in the fixture JVM to use its loaded packet registry. Both connect over loopback TCP, submit ordinary offline logins and perform the same assertions as the baseline. This exercises server behavior with StationAPI installed. It does not establish compatibility with an unmodified client, online authentication or an independent modpack.

### Additional classpath for the probes

* All OSL and StationAPI runs included Log4j API and Core 2.25.3. For OSL on Fabric add FastUtil 8.5.19, Brigadier 1.3.10 and jopt-simple 5.0.4.
* Both Beta API runs added Gson 2.13.2, Guava 33.5.0-jre and failureaccess 1.0.3. OSL Beta also used Netty Buffer and Common 4.1.138.Final. StationAPI used Commons Lang 3.12.0, Commons IO 2.11.0 and SLF4J API 2.0.17.
* Use the bundled Legacy Fabric API 1.13.5 distribution for Legacy Fabric. The Maven parent JAR alone contains no implementation. The 1.25.0 distribution targets Ornithe.

## Operational limits

Data lives in `config/GriefPrevention3D`. Beta uses Y 0–127 and validated case-sensitive names. Release uses Y 0–255 and online-mode profile UUIDs, rejecting absent or non-v4 profiles. Offline-mode release uses names. The identity marker prevents silent changes between these schemes. A name alone provides no authentication. The loopback setup is unsuitable for public servers. A separate 1.7.10 Ornithe Fabric startup check, without the fixture, refused an existing name-mode marker after switching to online mode and left the marker unchanged. The two-client tests exclude online authentication and identity migrations.

Use `/gp3d` commands or right-click a block with a stick. Preview packets expire after about ten seconds and only cover loaded chunks. Empty-hand interactions support separate container and access trust. Holding an item that can fall through to placement requires build trust. Unknown player objects receive no owner identity. Arrows check the connected shooter’s build trust at non-player targets and both players’ PvP settings at player targets. An ownerless arrow cannot damage a claimed target. Normal hostile mob attacks on players remain possible.

Only the vanilla regular piston skips the second-block permission check during retraction. Unknown pistons using the same game method receive the stricter sticky-piston check. Mods implementing their own movement logic still need individual tests.

These checks establish partial functional coverage. They do not establish production readiness, complete protection, or compatibility with arbitrary modded blocks, inventories, direct world writes, custom dimensions, third-party fake players or machines. Remaining cases include long piston chains, lava ignition, projectiles other than arrows, unattended entity changes, custom automation and interactions with additional Mixins. Keep all five artifacts out of public release metadata until those gaps have been evaluated.
