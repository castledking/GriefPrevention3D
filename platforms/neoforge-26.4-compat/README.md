# NeoForge 26.4 vanilla login experiment

Keep **26.4 and 26.4.1 on hold**. The ordinary GP3D build still exhibits the intermittent login failure. Three opt-in dedicated-server builds test the same filter change. The Universal JAR, split JARs and release metadata remain unchanged.

- The small companion in `build/experimental/` has no GP3D dependency. Use it alone for a login control or alongside the split NeoForge JAR for protection tests.
- The standalone build in `build/standalone/` combines the 26.x adapter, filter and runtime dependencies in one JAR. Use it by itself. It shares GP3D’s mod ID and explicitly rejects the companion.
- The ranged build in `build/ranged/` carries all four NeoForge adapters. Use it by itself. Its [version check](src/ranged/java/com/griefprevention/neocompat/FilterVersionGate.java) enables the filter only on the three tested game and loader combinations.

## Failure and scope

With an empty mods directory the tested NeoForge servers intermittently failed during the transition from configuration to play. Logs showed a duplicate `neoforge:vanilla_filter` or a missing filter on removal. In the inspected beta code, `Connection.setupOutboundProtocol` schedules filter installation on the Netty event loop. The server thread can also install filters via `NetworkRegistry.initializeNeoForgeConnection`. Both call `NetworkFilters.injectIfNecessary`, which removes and adds handlers in separate steps.

[FilterRegistrationMixin](src/main/java/com/griefprevention/neocompat/mixin/FilterRegistrationMixin.java) serializes those calls on a private attribute of the individual channel when the connection type is `OTHER`. It preserves both invocations on their original threads and propagates exceptions. Other connection types take the original path directly. In the companion and standalone JARs the loader dependency restricts the experiment to the three builds below. The adjacent 26.4.0.33-beta was rejected at dependency resolution. Recheck the upstream implementation before considering any other version.

## Local evidence

Each entry is the number of completed **pairs** of vanilla protocol clients. The empty control stops on failure or ten pairs. All modded runs request 30 pairs. The two rightmost transport variations use both GP3D and the companion. Every attempt checks that two players joined and then both left. A failure ends that run without a retry.

| Minecraft | NeoForge | Empty | GP3D alone | Companion alone | Both | Java NIO | Compression off |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 26.4 | 26.4.0.4-beta | 3, failed | 1, failed | 30 | 30 | 30 | 30 |
| 26.4 | 26.4.0.34-beta | 0, failed | 1, failed | 30 | 30 | 30 | 30 |
| 26.4.1 | 26.4.1.5-beta | 3, failed | 1, failed | 30 | 30 | 30 | 30 |

The companion completed 360 pairs (720 logins) across these configurations. Both registration paths logged completion on every tested boot. All three servers also passed the [two-player protection and restart test](../legacy-tests/modern/README.md#two-player-protection) with both JARs. These offline loopback tests used Java 25. They do not cover authenticated clients, other networking mods, modpacks or sustained public-server load. A finite run cannot establish that the race is eliminated in all environments.

The login runs used companion SHA-256 `8275b8ecd95dafb77918bb7f6f9d2316a3db6d262b8a4038f262f0f4c739b15f` and, when installed, split NeoForge SHA-256 `98970e8c6d894181addf532c972bf81eeab248730165d27d5bb1c07750a69e3c`. After rebuilding GP3D for the open-chest fix, the three configurations with both JARs passed another 270 pairs (540 logins) across the same three servers. The rebuilt split JAR had SHA-256 `d34269029e68c8c563c280c685ae672e853438ac459fb6a03cfe5ed2f55f5bcb`.

## Standalone test results

On 2026-12-26 the single JAR completed 30 pairs on each of the three servers with each of the default settings, Java NIO and compression disabled. All 270 pairs (540 logins) passed without retries. On each server the standalone build and the split build with the companion separately passed the protection and restart suite, including moving storage, hopper pickups and trust changes. The loader rejected a standalone install on 26.4.0.33-beta and rejected the simultaneous companion on 26.4.1.5-beta.

The initial standalone assembly lacked FastStats and failed class loading. The corrected 1,307,616-byte JAR had SHA-256 `a9c6c29ad70502f1b009905509b8a9d1bb7ef6b8d2133c203a528902a86256da`. The [packaging check](verify.py) verifies the filter and adapter byte for byte, runtime classes, required Mixins, loader allowlist and companion conflict. It writes a non-publishable report to `build/reports/login.json` under this module.

## Ranged build and simultaneous logins

The ranged JAR preserves the ordinary split JAR’s adapter index, classes and legacy descriptor. The modern descriptor adds a dedicated-server Mixin configuration and rejects the separate companion. The gate targets Java 17 so it can load with the oldest adapter. It checks the game before calling the newer loader API. Only the allowlisted versions activate the Java 21 filter. The packaging check compares the original files byte for byte, checks the three exact loader versions and requires the identical filter from the companion.

On 2026-12-26 each batch started **ten vanilla clients at once**. The runner required all ten players online together, then ten disconnects and an empty player list before the next batch. Each transport column below is a separate 60-login run. No retries were allowed within a run.

| Minecraft | NeoForge | Empty server | Ordinary split JAR | Ranged | Ranged NIO | Ranged compression off | Ranged NIO and compression off |
| --- | --- | --- | --- | ---: | ---: | ---: | ---: |
| 26.4 | 26.4.0.4-beta | Failed first batch | Failed first batch | 60 | 60 | 60 | 60 |
| 26.4 | 26.4.0.34-beta | Failed first batch | Passed 20, failed first batch of a separate 60-login run | 60 | 60 | 60 | 60 |
| 26.4.1 | 26.4.1.5-beta | Failed first batch | Failed second batch | 60 | 60 | 60 | 60 |

All failing controls logged duplicate `neoforge:vanilla_filter` handlers. The ranged JAR completed all **720 logins**. On each of the three betas it also passed the two-player protection and restart test. NeoForge rejected the simultaneous companion on 26.4.1.5-beta. The adjacent 26.4.0.33-beta booted with an explicit negative filter decision. That boot does not establish login stability there.

The same JAR passed claim creation and restart on the [20 earlier NeoForge versions](../legacy-tests/modern/results.csv) from 1.20.2 through 26.3, including Java 17 on 1.20.2 and the two-player protection suite on 26.2 and 26.3. None logged a filter registration. The tested JAR was 2,542,749 bytes with SHA-256 `b3c2d32baba2ca28df419247b55f07bcc2fc44acb8aece2b64213a9442e01b57`. These local runs do not establish compatibility with other networking mods, authenticated sessions or public-server load.

## Reproduce

From the repository root, use a matching installed server with an existing accepted EULA. The runner copies the server libraries into a temporary directory. The first two calls to `run_login_test` run the unsuccessful controls. Run the remaining commands independently.

```sh
./gradlew -PlegacyPlatforms=true :neoforge-26.4-compat:check :checkSplitJars
test=platforms/legacy-tests/modern/smoke.py
server=/path/to/26.4.1-26.4.1.5-beta
java=/path/to/jdk25/bin/java
compat=platforms/neoforge-26.4-compat/build/experimental/GriefPrevention3D-NeoForge-LoginCompat-26.4-19.3.9.jar
single=platforms/neoforge-26.4-compat/build/standalone/GriefPrevention3D-NeoForge-26.4-LoginCompat-19.3.9.jar
ranged=platforms/neoforge-26.4-compat/build/ranged/GriefPrevention3D-NeoForge-LoginCompat-19.3.9.jar
gp=build/experimental/split/GriefPrevention3D-NeoForge-19.3.9.jar

run_login_test() {
    python3 -B "$test" 26.4.1 --platform neoforge --server-dir "$server" --java "$java" "$@"
}
run_login_test --login-control
run_login_test "$gp" --login-pairs 30
run_login_test --neo-compat "$compat" --login-pairs 30
run_login_test "$gp" --neo-compat "$compat" --login-pairs 30
run_login_test "$gp" --neo-compat "$compat" --login-pairs 30 --nio
run_login_test "$gp" --neo-compat "$compat" --login-pairs 30 --no-compression
run_login_test "$gp" --neo-compat "$compat" --protection
run_login_test "$single" --neo-standalone --login-pairs 30
run_login_test "$single" --neo-standalone --login-pairs 30 --nio
run_login_test "$single" --neo-standalone --login-pairs 30 --no-compression
run_login_test "$single" --neo-standalone --protection
run_login_test --login-control --concurrent-pairs 5
run_login_test "$gp" --login-pairs 30 --concurrent-pairs 5
run_login_test "$ranged" --neo-ranged --login-pairs 30 --concurrent-pairs 5
run_login_test "$ranged" --neo-ranged --login-pairs 30 --concurrent-pairs 5 --nio
run_login_test "$ranged" --neo-ranged --login-pairs 30 --concurrent-pairs 5 --no-compression
run_login_test "$ranged" --neo-ranged --login-pairs 30 --concurrent-pairs 5 --nio --no-compression
run_login_test "$ranged" --neo-ranged --protection
```

For the other two installations substitute `26.4` and the corresponding server directory. The Gradle check verifies the isolated JAR contents, size and loader ranges. The runner requires registration evidence from both threads on client runs where the filter should be active. For an excluded build use `--neo-ranged --boot-only` to inspect the decision without connecting clients.
