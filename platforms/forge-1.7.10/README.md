# Forge 1.7.10 and the Crucible companion

**Experimental, dedicated server only.** Use a disposable copy of the world. These builds cover selected Forge operations. A successful startup or one machine test cannot establish compatibility with a modpack.

| Host | Installation | Claim authority |
| --- | --- | --- |
| [Forge 10.13.4.1614](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.7.10.html) | Put `GriefPrevention3D-Forge-1.7.10-<version>.jar` in `mods/` | Shared file store in `config/GriefPrevention3D/`, [legacy commands](../LEGACY-PLATFORMS.md#commands-and-data) |
| [Crucible 5.4](https://github.com/CrucibleMC/Crucible/releases/tag/v5.4) | Put the normal Bukkit or Universal JAR in `plugins/` and `GriefPrevention3D-Crucible-1.7.10-<version>.jar` in `mods/` | The running Bukkit plugin, including its normal configuration and commands |

Use **one** of these installations. Never run the native Forge protection mod alongside the Bukkit plugin or the Crucible companion. The companion needs Crucible's Bukkit world lookup. It has no commands, second copy of the core or separate player data. Restart for plugin changes. Hot reload is unverified.

## Build and reproduce

Use JDK 21 to run Gradle, a Java 8 server toolchain and Python 3. Run from the repository root. The verification task requires the path to an existing accepted EULA file.

```sh
./gradlew -Pjitpack=true -PlegacyPlatforms=true :forge-1.7.10:jar :forge-1.7.10:crucibleJar
./gradlew -Pjitpack=true -PlegacyPlatforms=true :forge-1.7.10:checkForgeServer \
  -PlegacyEula=/path/to/accepted/eula.txt
```

The build pins the server, Forge, MCP SRG, SpecialSource, LaunchWrapper and ASM inputs and checks their SHA-256 values. Gradle maps only the compilation classpath into the SRG names FML loads. This avoids running ForgeGradle 1.2 in the modern Gradle process. The integration runner checks its additional runtime libraries against [libraries.sha256](libraries.sha256) and uses a fresh loopback-only server. After populating the cache the tasks can run with `--offline`.

## What runs on Forge

FML binds connected server players to authenticated UUIDs in online mode or exact names offline. Synthetic actors and unbound players have no trust inside claims. The integration suite uses offline mode. Never depend on unverified usernames on a public server. A stick or `/gp3d show` sends temporary block-change packets only to the viewer.

Forge events cover single and multi-block placement, breaking, use, buckets, direct tile inventory slots, damage, player combat, and explosion lists. Unknown modded blocks require build trust. A small loading plugin runs after the FML deobfuscator. It checks the number and signatures of required hooks and guards pistons, dispenser ticks, flowing liquids, burning, lava ignition and tile updates. A blocked flow stops the entire update at that source. Lava and piston checks can also reject harmless actions near a boundary.

The native build and Crucible companion share the tile hooks. During a tile tick a scoped actor tracks the source tile, including nested ticks and exceptions. The guards check vanilla World block and metadata mutations, lookup, insertion and removal of tile entities. The source and destination must be in the same claim or both unclaimed in the same world. Cross-world operations into claimed land are denied. The Crucible plugin compares real Bukkit claim objects at both coordinates, including height and subdivisions.

## Evidence and limits

* Two protocol-5 clients completed the FML handshake without GP3D installed, created and resized a claim, verified a private glowstone marker, tested chest denial and container trust, reconnected after restart, revoked trust and deleted the claim.
* The [fixture mod](src/fixture/java/com/griefprevention/fixture/ForgeFixture.java) registered a custom machine block and ran a real tile update. The machine could write a block and locate a chest in wilderness. Both operations failed across the claim border. Forge events covered fake players with the owner's profile, custom block use, multi-placement, a boat, PvP toggling, 3D floors and ceilings and the notch of a concave claim.
* Direct game updates compared a powered piston, bucket dispenser, flowing water, deterministic fire spread and a real explosion against wilderness controls. Those tests exercise specific updates, not every timing or redstone combination.
* A [separate Crucible fixture](../bukkit-1.7.10/probe/CrucibleMachine.java) checked actual chest contents and read the resulting block back through Bukkit. See [hybrid evidence](../bukkit-1.7.10/README.md#crucible-machine-test).

Unverified paths include cached inventory handles, direct chunk edits, asynchronous machines, entity-based automation, long-range item actions, alternate inventory wrappers, mod-specific fluid and energy networks, and coremods that replace these methods. Test each machine and both allowed and denied paths with the intended server configuration. The synthetic fixtures belong only in disposable tests. No modpack is marked supported.
