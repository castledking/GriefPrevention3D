# FML 1.7.10 login timing experiment

**Dedicated server experiment. Keep it out of releases.** This separate Java 8 coremod handles early TCP registration and overlapping FML handshake completions. It provides no claim protection. The [native Forge or hybrid installation](../forge-1.7.10/README.md) remains responsible for claims.

## TCP activation

Delaying `NetworkManager.channelActive` by 150 ms reproduced a lost connection on Forge 1614, Crucible 5.4 and both Thermos builds, even with the original handshake-only companion. The network tick treated the uninitialized channel as closed. On hybrids, a [previous prototype](../bukkit-1.7.10/README.md#hybrid-login-timing) also lost connections registered between copying and clearing the pending set.

[ConnectionTransformer](src/main/java/com/griefprevention/login/bootstrap/ConnectionTransformer.java) redirects TCP registration to a [one-shot Netty handler](src/main/java/com/griefprevention/login/Activation.java) just before the packet handler. The packet handler propagates activation before assigning the channel. The hook waits for that call to return on the same event loop and queues only an active, open manager. Each server drains its own queue at the start of the next network tick. A connection arriving during the drain waits for the following tick. The hook leaves the hybrid's pending set and its transfer code intact.

The transformer checks the post-remapping SHA-256 of the server network class and its matching TCP initializer. It redirects registration only if both match in order. An unmatched initializer retains its original registration path, even if the server already has an empty queue. The FML dispatcher has an independent bytecode check. Both hooks must log once per boot in the companion tests. These checks cannot account for later transformers or changes to other classes.

## Overlapping handshakes

Two loopback clients stopped just before acknowledging the registry and then sent their acknowledgements together. A clean Forge 1614 server and each of the three clean hybrids handled sequential joins. All four failed the simultaneous test with an FML decoder exception in `FMLMessage$OpenGui.fromBytes`.

A trace on Thermos showed both network threads returning both of the same packet objects from `FMLNetworkHandler.forwardHandshake`. A second test serialized that method on Thermos and Crucible. Each call returned one packet, yet only one player received an initial position. The shared channel still held a single dispatcher for two pending completions.

[LoginTransformer](src/main/java/com/griefprevention/login/bootstrap/LoginTransformer.java) redirects one call inside the server path of `NetworkDispatcher`. The [local marker](src/main/java/com/griefprevention/login/DeferredCompletion.java) keeps FML's completion event and its dispatcher together in the connection's existing inbound queue. On the server tick, it checks that the channel remains open and the handler still matches. It then runs FML's original forwarding and packet handling together. No wire format, client installation, authentication setting or mod-list check changes.

## Reproduce

From the repository root, use a disposable server, its libraries and an existing accepted EULA. The build writes the companion to this module's `build/experimental` directory and checks its Java 8 payload and separation from the two protection JARs.

```sh
./gradlew -PlegacyPlatforms=true :forge-1.7.10-compat:check
compat=platforms/forge-1.7.10-compat/build/experimental/GriefPrevention3D-FML-LoginCompat-1.7.10-19.3.9.jar
timing=platforms/forge-1.7.10-compat/build/probes/activation-probe.jar
probe=platforms/bukkit-1.7.10/hybrid_logins.py
run_pair() {
    python3 -B "$probe" /path/to/java8 /path/to/server.jar /path/to/libraries /path/to/eula.txt "$@"
}
run_pair
run_pair --sync-registry
run_pair --activation-probe "$timing"
run_pair --compat "$compat" --activation-probe "$timing" --sync-registry --rounds 10
run_pair --compat "$compat" --activation-probe "$timing" --parallel --rounds 5
run_pair --compat "$compat" --activation-probe "$timing" --interrupt --rounds 3
# Hybrid servers only
for phase in before after; do
    run_pair --compat "$compat" --activation-probe "$timing" --timing "$phase" --sync-registry --rounds 2
done
```

For native Forge, use the Forge universal JAR as the server and add `--minecraft /path/to/minecraft_server.1.7.10.jar` to the function's command. The second and third invocations are failing controls for overlapping completions and delayed activation respectively. Run them individually. For integrated tests, append `--login-compat /absolute/path/to/companion.jar` to the normal [Forge](../forge-1.7.10/smoke.py) or [hybrid](../bukkit-1.7.10/smoke.py) gameplay command. That option synchronizes the two initial FML logins on both boots.

[ActivationProbe](src/probe/java/ActivationProbe.java) is a test JVM agent. Leave it in the build tree so its manifest can find the verified ASM dependency. Its default mode delays every TCP activation by 150 ms. The hybrid modes hold one activation until just before or just after the server copies its pending set and wait for publication before continuing. The runner checks for the timing markers as well as the client outcomes. All waits belong to the test agent. Neither the agent nor its dependencies are bundled in the companion.

## Results on 2026-12-26

The three multi-round columns below used delayed activation. Each passing round checked both initial positions, both names in the server list, both server-initiated disconnects and an empty list. The probe counts the status request, every player and each deliberate reconnection. Native Forge logged its existing missing-signature message with and without the companion. The interruption test closed one client before its registry acknowledgement, let its peer join and established a fresh connection for the interrupted name.

| Host | Clean synchronized pair | Synchronized pairs with companion | Parallel starts | Interrupted and rejoined | Protection and restart with and without companion |
| --- | --- | ---: | ---: | ---: | --- |
| Forge 10.13.4.1614 | Failed | 10/10 | 5/5 | 3/3 | Passed |
| Crucible 5.4 | Failed | 10/10 | 5/5 | 3/3 | Passed |
| Thermos 57 | Failed | 10/10 | 5/5 | 3/3 | Passed |
| Thermos 58 alpha | Failed | 10/10 | 5/5 | 3/3 | Passed |

An earlier Forge gameplay run passed its claim checks but logged a broken pipe while the runner closed client sockets. The Forge and hybrid gameplay runners now request a server kick, verify its reason and wait for each departure before closing the socket. The hybrid siege test still drops the attacker mid-siege and checks that the defender wins. A dispatcher exception, broken pipe or closed-channel error fails the run.

All three hybrids also passed two synchronized pairs on each side of the pending-set copy. A separate trace forced initialization while the hybrid was processing connections. In all six runs the connection was absent from both host collections at the clear and present on the main list at the next tick.

These were offline protocol 5 clients with a minimal FML handshake and an empty mod list. Online authentication, full modded clients, proxies, other coremods, disconnects after queueing a completion and larger simultaneous groups remain unverified.
