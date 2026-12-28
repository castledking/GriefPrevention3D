# NeoForge 26.4 vanilla login compatibility

**Minecraft 26.4 and 26.4.1 remain on release hold.** The 20.0.0 development split now includes the login fix. Install only `GriefPrevention3D-NeoForge-20.0.0.jar` on a test server. The [version check](src/ranged/java/com/griefprevention/neocompat/FilterVersionGate.java) enables it only on the five game and loader pairs below. The Universal reference and older adapters remain unchanged.

## December 28 retest

The 2,610,651-byte NeoForge split (SHA-256 `7b98df159dadd37e2706764da2381de85b8350ce5fff59f1705bafe52427e22b`) passed two protection runs on each of the five builds in the December 27 table. One used GP3D alone and the other added the optional payload fixture below. Both used normal startup, default transport and compression. Each run verified 124 joins and departures by player name over two boots.

Across the ten runs, all 1,240 joins had matching departures without retries. The clients verified 300 payload exchanges, 40 offline trust swaps, 240 movement checks and the resident protection scenarios, including open chest revocation, water, pistons and TNT. No duplicate or missing filter errors or movement warnings occurred. The isolated Linux hosts logged offline service discovery failures and a debug appender error loading the macOS/BSD kqueue library.

Separate Java NIO checks with compression off recorded 50 more joins and matching departures. All five builds enabled the filter, with one server-thread and two event-loop registrations per connection. The excluded 26.4.0.33-beta booted with the filter off.

### Native NeoForge clients

The same split passed a separate test with the matching NeoForge game client on 26.4.0.4-beta, 26.4.0.34-beta and 26.4.1.5-beta through 26.4.1.7-beta. The installer processed each cached vanilla client. Java 25 ran the production client entry point with Quick Play, Xvfb and software Vulkan in an isolated network. No client had GP3D installed.

On each build a native owner created an 11 × 11 claim. A vanilla protocol guest opened the chest before creation and received a denial after creation. Container trust allowed access and revocation blocked it again. The owner received the expected balance of 879 from 1,000 blocks. The server's packet listener and NeoForge network registry both reported `NEOFORGE` for the owner and `OTHER` for the guest.

After restarting each saved world with only GP3D on the server and no client test mod, the native owner and guest joined again. The server loaded one claim, the saved claim file stayed byte-identical and the guest still could not open the chest.

A third run on each build launched two native clients together. Both APIs identified both players as NeoForge. The owner repeated the trust and chest checks while the second native client remained online alongside the vanilla guest. Across the 15 starts, 20 native game sessions and 15 protocol guest sessions joined and departed. See the [native test fixtures and procedure](tests/native/README.md).

An additional control on 26.4.1.7-beta launched two matching native clients together with empty mods directories against a server running GP3D alone. The server logged both joins and the vanilla guest's join in the same second. All three remained connected through the guest's chest denial and movement check. The saved claim matched the original file.

### Third-party mod checks

The December 28 split also passed the native owner and vanilla guest chest sequence with the following locally cached mods. Each pair of starts used the same world and claim data. On restart, both GP3D test fixtures were removed while the listed mods stayed installed. The guest remained denied, the chest persisted and the saved claim matched byte for byte.

| NeoForge beta | Native client | Dedicated server alongside GP3D | Third-party play channels negotiated by the native client |
| --- | --- | --- | --- |
| 26.4.0.4 | Swinging Lanterns 26.4-2.1.5 | Same | 4 |
| 26.4.0.34 | CrowBar 3.0.0 | None | 0 |
| 26.4.1.5, 26.4.1.6, 26.4.1.7 | All-in-One VeinMiner & TreeFelle 1.2.0 | Same | 5 |

The channel counts come from NeoForge's negotiated play setup at login. No packet contents were inspected. The CrowBar run covers a client-only mod. It provides no evidence of third-party server payloads on 26.4.0.34.

On all three 26.4.1 builds, two native clients with VeinMiner joined alongside the vanilla guest. A survival player mined coal just outside the claim while sneaking. The mod removed adjacent coal before claim creation and with build trust. The same coal inside the claim survived without trust and after revocation. The server verified both block positions after each attempt. In a separate 26.4.1.7-beta control without VeinMiner the adjacent coal remained through all four attempts. See the [ore test procedure](tests/native/README.md#exercise-adjacent-ore-with-veinminer).

After a restart with the owner offline on each of these builds, both the coal and the chest remained protected. The saved claim matched the previous file. The restart fixtures copied the world and claims but omitted `usercache.json`, so the denial messages showed the owner's UUID. A separate 26.4.1.7-beta test repeated a chest click and a torch break with two guests while the owner was offline. Both denials showed the owner's name when the cache was copied and the UUID when it was omitted. The torch and claim file survived both runs.

Two attempted combinations failed before play. Swinging Lanterns 26.4-2.1.5 on a 26.4.1.7-beta client failed during mod construction with a missing `RegisterGuiLayersEvent` class. On 26.4.0.34-beta the client with CrowBar alone rejected the server's unknown `swinginglanterns:lantern` block entity when Swinging Lanterns was installed only on the server. Neither combination counts as a successful connection.

**Release hold continues.** These tests used disposable offline names. Authenticated logins, larger native client populations and complete third-party modpacks remain unverified.

### Optional mod payloads

The [echo fixture](tests/echo/EchoMod.java) is a separate test mod for the [modern client runner](../legacy-tests/modern/smoke.py). It registers one optional play payload using NeoForge's public API. In each batch, half of the visitors register the channel and send a unique sequence number. The client must receive exactly one matching reply before the mod's chat confirmation. The others join without that channel. Each returning name switches roles on the next batch, including both visitors whose container trust changes while offline.

To repeat on Linux, supply JDK 25, an installed NeoForge server with an accepted EULA and the development split. Compile the fixture outside the project build. Keep it out of live servers and distribution files.

```bash
server=/path/to/26.4.1-26.4.1.7-beta
gp=build/experimental/split/GriefPrevention3D-NeoForge-20.0.0.jar
fixture=platforms/neoforge-26.4-compat/tests/echo
scratch=$(mktemp -d)
classpath=$(find "$server/libraries" -type f -name '*.jar' -printf '%p:' | sed 's/:$//')
javac -proc:none -classpath "$classpath" -d "$scratch/classes" "$fixture/EchoMod.java"
jar cf "$scratch/echo.jar" -C "$fixture" META-INF -C "$scratch/classes" test
python3 -B platforms/legacy-tests/modern/smoke.py 26.4.1 "$gp" \
  --server-dir "$server" --platform neoforge --normal-startup \
  --protection --churn-pairs 30 --concurrent-pairs 5 --rejoin-trust \
  --neo-echo-test-jar "$scratch/echo.jar"
```

Omit the final option to run the same protection checks with GP3D alone. Change both the Minecraft version and the server directory for 26.4.

## December 27 development build

The unmodified control reproduced the [upstream login race](https://github.com/neoforged/NeoForge/issues/3879) on all five builds. Two failed during simultaneous logins alone. Three completed those 60 logins and then failed with the same duplicate handler during gameplay. Each of the two split columns reports successful joins **and** matching departures across two boots, without retries.

| Minecraft | NeoForge | Unmodified control failed during | Split with diagnostics | Split with normal startup | Shaped subdivisions and restart |
| --- | --- | --- | ---: | ---: | --- |
| 26.4 | 26.4.0.4-beta | Simultaneous login | 124 | 124 | Passed |
| 26.4 | 26.4.0.34-beta | Gameplay | 124 | 124 | Passed |
| 26.4.1 | 26.4.1.5-beta | Simultaneous login | 124 | 124 | Passed |
| 26.4.1 | 26.4.1.6-beta | Gameplay | 124 | 124 | Passed |
| 26.4.1 | 26.4.1.7-beta | Gameplay | 124 | 124 | Passed |

Each boot kept two players active while six groups of ten joined. The tests verified container trust across reconnects, offline revocation, build denial, PvP, water, pistons and TNT. The separate shaped tests exercised double chests, 3D boundaries and resizing. These were isolated offline protocol clients. Authenticated logins, other networking mods and sustained public load remain unverified.

The same split passed client and restart checks on 20 earlier versions from 1.20.2 through 26.3, including two-player protection on 26.2 and 26.3. The filter stayed off on 26.4.0.33-beta during a boot-only check. On 26.4.1.7-beta the loader rejected a duplicate installation with the companion.

`:checkSplitJars` verifies the 2,608,910-byte split (SHA-256 `7b9b4d85bcd3a88e7d3704d958098d1be42c936967b30b2602295ffd0c62be34`) against the ranged output in `build/ranged/` and checks the unchanged base against Universal. The following files are test controls only.

- `:splitNeoForgeBaseJar` builds the unmodified control under `build/intermediates/split/neoforgebase/` at the repository root.
- The small companion in this module’s `build/experimental/` works alone or with that base. **Never pair it with the development split or standalone JAR.**
- The standalone in `build/standalone/` combines the 26.x adapter, filter and runtime dependencies for testing by itself.

### Sustained reconnects and inventory transfers

The December 27 split above also ran a [two-visitor test](../legacy-tests/modern/README.md#returning-players-and-trust-changes) on Java 25.0.5.1. Each boot kept a non-operator owner and guest online during 36 batches of ten logins. The runner waited for each visitor's departure before reconnecting that name. Every three batches the owner switched container trust between two offline visitors. The first had to keep three diamonds after reconnecting and lose chest access. Only the second could then take the remaining five. Each cycle checked both inventory totals and the empty chest.

Each row covers two boots in an isolated loopback network with two logical CPUs and a maximum of twelve connected players. Normal startup used the default transport and compression. The diagnostic run used Java NIO with compression disabled. The last two columns compare movement warnings before and after correcting the test client's spawn timing. All other counts describe the repeat runs.

| NeoForge | Startup | Joins | Departures | Trust swaps | Verified steps | Warnings before | Warnings after |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 26.4.0.34-beta | Normal | 724 | 724 | 24 | 144 | 670 | 0 |
| 26.4.0.34-beta | Diagnostic | 724 | 724 | 24 | 144 | 666 | 0 |
| 26.4.1.7-beta | Normal | 724 | 724 | 24 | 144 | 656 | 0 |
| 26.4.1.7-beta | Diagnostic | 724 | 724 | 24 | 144 | 680 | 0 |

All four runs completed without login retries or duplicate or missing filter errors. The resident checks also passed, including changes to open chest permissions, hopper and cart transfers, entity protection, water, pistons and TNT. Each diagnostic run recorded 724 server-thread and 1,448 event-loop registrations. Neither normal run emitted filter diagnostics.

The original runs produced 2,672 `moved too quickly` warnings. Every reported displacement matched the player's absolute spawn coordinates. When the loopback client acknowledged spawn before the server's first player tick, the movement check measured from the world origin. The [test client](../legacy-tests/modern/client26.py) now waits for the first health update, sent after the server initializes the player's position. The server JAR, movement checks and warning output are unchanged.

On each return, both visitors send an on-ground step of 0.125 blocks after the setup teleport. The runner verifies both endpoints on the server before testing chest access. Movement warnings now fail the reconnect test. Two negative controls on 26.4.1.7-beta confirmed that restoring the immediate reply reproduced the warning and omitting the move packet failed the destination check.

Shorter diagnostic runs with default networking on 26.4.0.4-beta, 26.4.1.5-beta and 26.4.1.6-beta each passed 124 joins and departures, 24 steps and four trust swaps across two boots without movement warnings. These offline checks cover short steps on level ground. They leave authenticated sessions, modded clients, more complex movement and public-server load open.

## Failure and scope

With an empty mods directory the tested NeoForge servers intermittently failed during the transition from configuration to play. Logs showed a duplicate `neoforge:vanilla_filter` or a missing filter on removal. In the inspected beta code, `Connection.setupOutboundProtocol` schedules filter installation on the Netty event loop. The server thread can also install filters via `NetworkRegistry.initializeNeoForgeConnection`. Both call `NetworkFilters.injectIfNecessary`, which removes and adds handlers in separate steps.

[FilterRegistrationMixin](src/main/java/com/griefprevention/neocompat/mixin/FilterRegistrationMixin.java) serializes those calls on a private attribute of the individual channel when the connection type is `OTHER`. It preserves both invocations on their original threads and propagates exceptions. Other connection types take the original path directly. In the companion and standalone JARs the loader dependency restricts the experiment to the five builds above. The adjacent 26.4.0.33-beta was rejected at dependency resolution. Recheck the upstream implementation before considering any other version.

## Earlier three-build controls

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

The ranged JAR preserves the base JAR’s adapter index, classes and legacy descriptor. The modern descriptor adds a dedicated-server Mixin configuration and rejects the separate companion. The gate targets Java 17 so it can load with the oldest adapter. It checks the game before calling the newer loader API. Only the allowlisted versions activate the Java 21 filter. The packaging check compares the original files byte for byte, checks the exact loader versions and requires the identical filter from the companion.

On 2026-12-26 each batch started **ten vanilla clients at once**. The runner required all ten players online together, then ten disconnects and an empty player list before the next batch. Each transport column below is a separate 60-login run. No retries were allowed within a run.

| Minecraft | NeoForge | Empty server | Ordinary split JAR | Ranged | Ranged NIO | Ranged compression off | Ranged NIO and compression off |
| --- | --- | --- | --- | ---: | ---: | ---: | ---: |
| 26.4 | 26.4.0.4-beta | Failed first batch | Failed first batch | 60 | 60 | 60 | 60 |
| 26.4 | 26.4.0.34-beta | Failed first batch | Passed 20, failed first batch of a separate 60-login run | 60 | 60 | 60 | 60 |
| 26.4.1 | 26.4.1.5-beta | Failed first batch | Failed second batch | 60 | 60 | 60 | 60 |

All failing controls logged duplicate `neoforge:vanilla_filter` handlers. The ranged JAR completed all **720 logins**. On each of the three betas it also passed the two-player protection and restart test. NeoForge rejected the simultaneous companion on 26.4.1.5-beta. The adjacent 26.4.0.33-beta booted with an explicit negative filter decision. That boot does not establish login stability there.

The same JAR passed claim creation and restart on the [20 earlier NeoForge versions](../legacy-tests/modern/results.csv) from 1.20.2 through 26.3, including Java 17 on 1.20.2 and the two-player protection suite on 26.2 and 26.3. None logged a filter registration. The tested JAR was 2,542,749 bytes with SHA-256 `b3c2d32baba2ca28df419247b55f07bcc2fc44acb8aece2b64213a9442e01b57`. These local runs do not establish compatibility with other networking mods, authenticated sessions or public-server load.

## Logins during protected gameplay

On 2026-12-26 the 20.0.0 test kept a non-operator owner and guest connected throughout the [protection suite](../legacy-tests/modern/README.md#two-player-protection). On each boot, six batches of ten vanilla protocol clients connect. A barrier starts each batch and a trust change together. The owner grants container trust, the guest opens a chest and tries to break a torch, then the owner revokes trust. The test checks that the torch survived and a second chest click receives an acknowledgement without opening a screen.

Each batch must reach twelve players. The harness waits for all ten visitors to leave and verifies that only the two residents remain before reusing names. Between batches the server advances 50 ticks to drain the vanilla command spam counter. An earlier unpaced test kicked the owner for spamming. Both residents must disconnect and the player count must reach zero before each shutdown. The companion must log at least 62 completed registrations on each of the two paths per boot.

The staged NeoForge 20.0.0 JAR had SHA-256 `f487ebc75b96dcaf7705877caed15ae99f64a0a1bbbffcb027fb320ca5a5b376`. The experimental 20.0.0 companion had SHA-256 `28f67bb81cbf9a52d21e03b11a44334c35c51bca366ec22672f970e0aab190fa`. Tests used Java 25.0.5.1 on two logical CPUs with default transport and compression in a loopback-only network namespace. The empty control runs two batches without residents or gameplay. The two GP3D columns use the same mixed workload with no login retries.

The extended fixture uses Peaceful difficulty in survival mode. In an earlier 26.4.0.34-beta run both stationary players were killed by slimes after the final batch, so the post-abandonment chest check timed out. The 26.4.1 runs and the 26.4.0.34-beta GP3D-only run predate that fixture adjustment. The summoned cow and armor stand remain in the test.

| NeoForge | Empty control | GP3D alone | GP3D and companion |
| --- | --- | --- | --- |
| 26.4.0.4-beta | 20 logins | Missing filter on initial guest login | Passed 124 logins and restart |
| 26.4.0.34-beta | 20 logins | Duplicate filter on initial guest login | Passed 124 logins and restart |
| 26.4.1.5-beta | 20 logins | Duplicate filter during batch 3 on first boot | Passed 124 logins and restart |

All three companion runs completed the full suite, including the post-abandonment checks. Across six boots the logs show 372 joins, 372 departures, 372 server-thread registrations and 744 event-loop registrations. The short empty controls passed this time. Earlier empty controls reproduced the same `neoforge:vanilla_filter` errors. The ordinary JAR still fails on all three builds, so both Minecraft versions remain on hold.

## Reconnecting visitors

The original December 26 [modern runner](../legacy-tests/modern/README.md#neoforge-login-control) tracked one returning visitor through three successive login batches during protected gameplay.

1. A visitor tries a claimed chest and must receive the permission denial. The owner grants container trust. The visitor opens the chest and disconnects.
2. The same visitor reconnects and opens the chest without a second grant. After all ten visitors leave, the owner removes that visitor's trust by name.
3. The visitor reconnects and must receive the chest denial again. In all three batches a block interaction must leave the protected torch intact.

Each boot repeats this sequence twice. The harness checks both non-operator residents and the number of joins and departures for each visitor by name. It advances 75 ticks between batches to account for the extra trust commands. Earlier fixtures timed out waiting for a chest after a visitor rejoined and when the guest returned after restart. Both logged a vanilla `build.tooHigh` response. The harness now waits for a fresh teleport to a distinct position for each player so a correction for the previous logout position cannot satisfy the check.

The diagnostic run forces early adapter linkage and logs filter registrations from both threads. To check whether these operations affect timing, the second run launches the same standalone JAR without the verification JVM property. It still requires the expected GP3D status before and after restart, checks all gameplay actions and rejects unexpected diagnostics.

The 20.0.0 standalone JAR under test was 1,322,194 bytes, SHA-256 `e23b2cbe6ab393d34543f4735f537735e71275d8534c5e67650c6a11a7adf61f`. The ordinary 20.0.0 control had SHA-256 `91375a660c3112c642dd74bd659f9880fc1385794b0fd1d72a8742fbbdd714cb`. The loader rejected the standalone build on 26.4.0.33-beta. On 26.4.1.5-beta it also rejected a second copy of the filter supplied by the companion. Both refusals occurred before world startup.

On 2026-12-26 the standalone build passed both launch modes on 26.4.0.4-beta, 26.4.0.34-beta and 26.4.1.5-beta. Each test completed 124 logins across two boots with default transport and packet compression. The six runs recorded 744 joins and 744 departures, 24 offline revocation cycles and 72 protected torch checks by the returning visitor. Each diagnostic run recorded 124 server-thread and 248 event-loop registrations. Each normal run recorded zero diagnostic messages. A separate 26.4.1.5-beta glow run verified all twelve private boundary markers through seven display states, including a restart.

With the same visitor workload and diagnostics disabled, the ordinary JAR logged duplicate `neoforge:vanilla_filter` handlers on all three betas. The 26.4.0.4-beta run failed during batch one, 26.4.0.34-beta during batch five and 26.4.1.5-beta during batch two. An earlier 26.4.1.5-beta run completed all 124 logins, illustrating why one green run cannot clear this issue. The ordinary JAR passed the full 124-login test on NeoForge 26.3.0.118.

These Java 25 tests used offline protocol clients in isolated loopback networks. They exercise the tested login paths, inventory transfers, claim boundaries and restart. They do not cover authenticated accounts, modded networking or long-running public servers. Both Minecraft versions remain on hold.

## Reproduce

From the repository root, use a matching installed server with an existing accepted EULA. The runner copies the server libraries into a temporary directory. Run each command independently because a control can fail intermittently.

```sh
./gradlew -PlegacyPlatforms=true :neoforge-26.4-compat:check :checkSplitJars
test=platforms/legacy-tests/modern/smoke.py
server=/path/to/26.4.1-26.4.1.5-beta
java=/path/to/jdk25/bin/java
compat=platforms/neoforge-26.4-compat/build/experimental/GriefPrevention3D-NeoForge-LoginCompat-26.4-20.0.0.jar
single=platforms/neoforge-26.4-compat/build/standalone/GriefPrevention3D-NeoForge-26.4-LoginCompat-20.0.0.jar
base=build/intermediates/split/neoforgebase/GriefPrevention3D-NeoForgeBase-20.0.0.jar
gp=build/experimental/split/GriefPrevention3D-NeoForge-20.0.0.jar

run_login_test() {
    python3 -B "$test" 26.4.1 --platform neoforge --server-dir "$server" --java "$java" "$@"
}
run_login_test --login-control
run_login_test "$base" --login-pairs 30
run_login_test --neo-compat "$compat" --login-pairs 30
run_login_test "$base" --neo-compat "$compat" --login-pairs 30
run_login_test "$base" --neo-compat "$compat" --login-pairs 30 --nio
run_login_test "$base" --neo-compat "$compat" --login-pairs 30 --no-compression
run_login_test "$base" --neo-compat "$compat" --protection
run_login_test "$single" --neo-standalone --login-pairs 30
run_login_test "$single" --neo-standalone --login-pairs 30 --nio
run_login_test "$single" --neo-standalone --login-pairs 30 --no-compression
run_login_test "$single" --neo-standalone --protection
run_login_test "$single" --neo-standalone --protection --churn-pairs 30 --concurrent-pairs 5 --rejoin-trust
run_login_test "$single" --normal-startup --protection --churn-pairs 30 --concurrent-pairs 5 --rejoin-trust
run_login_test "$base" --normal-startup --protection --churn-pairs 30 --concurrent-pairs 5 --rejoin-trust
run_login_test --login-control --concurrent-pairs 5
run_login_test "$base" --protection --churn-pairs 30 --concurrent-pairs 5
run_login_test "$base" --neo-compat "$compat" --protection --churn-pairs 30 --concurrent-pairs 5
run_login_test "$base" --login-pairs 30 --concurrent-pairs 5
run_login_test "$gp" --neo-ranged --login-pairs 30 --concurrent-pairs 5
run_login_test "$gp" --neo-ranged --login-pairs 30 --concurrent-pairs 5 --nio
run_login_test "$gp" --neo-ranged --login-pairs 30 --concurrent-pairs 5 --no-compression
run_login_test "$gp" --neo-ranged --login-pairs 30 --concurrent-pairs 5 --nio --no-compression
run_login_test "$gp" --neo-ranged --protection --churn-pairs 30 --concurrent-pairs 5 --rejoin-trust
run_login_test "$gp" --normal-startup --protection --churn-pairs 30 --concurrent-pairs 5 --rejoin-trust
run_login_test "$gp" --normal-startup --protection --churn-pairs 180 --concurrent-pairs 5 --rejoin-trust
run_login_test "$gp" --neo-ranged --nio --no-compression --protection --churn-pairs 180 --concurrent-pairs 5 --rejoin-trust
run_login_test "$gp" --neo-ranged --shaped-subdivisions
```

For other installations substitute the matching Minecraft version and server directory. The Gradle check verifies the isolated JAR contents, size and loader ranges. The runner requires registration evidence from both threads on client runs where the filter should be active. For an excluded build use `--neo-ranged --boot-only` to inspect the decision without connecting clients.
