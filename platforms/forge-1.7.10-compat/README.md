# FML 1.7.10 simultaneous login experiment

**Dedicated server experiment. Keep it out of releases.** This separate Java 8 coremod only addresses overlapping FML handshake completions. It provides no claim protection. The [native Forge or hybrid installation](../forge-1.7.10/README.md) remains responsible for claims. The [earlier activation and pending-set issues](../bukkit-1.7.10/README.md#hybrid-login-timing) remain open.

## What failed

Two loopback clients stopped just before acknowledging the registry and then sent their acknowledgements together. A clean Forge 1614 server and each of the three clean hybrids handled sequential joins. All four failed the simultaneous test with an FML decoder exception in `FMLMessage$OpenGui.fromBytes`.

A trace on Thermos showed both network threads returning both of the same packet objects from `FMLNetworkHandler.forwardHandshake`. A second test serialized that method on Thermos and Crucible. Each call returned one packet, yet only one player received an initial position. The shared channel still held a single dispatcher for two pending completions.

[LoginTransformer](src/main/java/com/griefprevention/login/bootstrap/LoginTransformer.java) redirects one call inside the server path of `NetworkDispatcher`. The [local marker](src/main/java/com/griefprevention/login/DeferredCompletion.java) keeps FML's completion event and its dispatcher together in the connection's existing inbound queue. On the server tick, it checks that the channel remains open and the handler still matches. It then runs FML's original forwarding and packet handling together. No wire format, client installation, authentication setting or mod-list check changes.

The transformer checks the SHA-256 of the dispatcher bytecode after FML remapping. Unrecognized bytecode is left unchanged and logs an inactive warning. The tests require the active marker exactly once per boot when the companion is requested. This check identifies the dispatcher only. Other coremods can change other classes or run later.

## Reproduce

From the repository root, use a disposable server, its libraries and an existing accepted EULA. The build writes the companion to this module's `build/experimental` directory and checks its Java 8 payload and separation from the two protection JARs.

```sh
./gradlew -PlegacyPlatforms=true :forge-1.7.10-compat:check
compat=platforms/forge-1.7.10-compat/build/experimental/GriefPrevention3D-FML-LoginCompat-1.7.10-19.3.9.jar
probe=platforms/bukkit-1.7.10/hybrid_logins.py
run_pair() {
    python3 -B "$probe" /path/to/java8 /path/to/server.jar /path/to/libraries /path/to/eula.txt "$@"
}
run_pair
run_pair --sync-registry
run_pair --compat "$compat" --sync-registry --rounds 10
run_pair --compat "$compat" --parallel --rounds 5
run_pair --compat "$compat" --interrupt --rounds 3
```

For native Forge, use the Forge universal JAR as the server and add `--minecraft /path/to/minecraft_server.1.7.10.jar` to the function's command. The second invocation is the failing control. For integrated tests, append `--login-compat /absolute/path/to/companion.jar` to the normal [Forge](../forge-1.7.10/smoke.py) or [hybrid](../bukkit-1.7.10/smoke.py) gameplay command. That option synchronizes the two initial FML logins on both boots.

## Results on 2026-12-26

Each passing round checked both initial positions, both names in the server list, both server-initiated disconnects and an empty list. Native Forge logged its existing missing-signature message with and without the companion. The interruption test closed one client before its registry acknowledgement, let its peer join and established a fresh connection for the interrupted name.

| Host | Clean synchronized pair | Synchronized pairs with companion | Parallel starts | Interrupted and rejoined | Protection and restart with and without companion |
| --- | --- | ---: | ---: | ---: | --- |
| Forge 10.13.4.1614 | Failed | 10/10 | 5/5 | 3/3 | Passed |
| Crucible 5.4 | Failed | 10/10 | 5/5 | 3/3 | Passed |
| Thermos 57 | Failed | 10/10 | 5/5 | 3/3 | Passed |
| Thermos 58 alpha | Failed | 10/10 | 5/5 | 3/3 | Passed |

These were offline protocol 5 clients with a minimal FML handshake and an empty mod list. Online authentication, full modded clients, proxies, other coremods, disconnects after queueing a completion and larger simultaneous groups remain unverified.
