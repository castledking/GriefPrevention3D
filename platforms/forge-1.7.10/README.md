# Forge 1.7.10 and the Crucible and Thermos companion

**Experimental, dedicated server only.** Use a disposable copy of the world. These builds cover selected Forge operations. A successful startup or one machine test cannot establish compatibility with a modpack.

| Host | Installation | Claim authority |
| --- | --- | --- |
| [Forge 10.13.4.1614](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.7.10.html) | Put `GriefPrevention3D-Forge-1.7.10-<version>.jar` in `mods/` | Shared file store in `config/GriefPrevention3D/`, [legacy commands](../LEGACY-PLATFORMS.md#commands-and-data) |
| [Crucible 5.4](https://github.com/CrucibleMC/Crucible/releases/tag/v5.4) | Put the normal Bukkit or Universal JAR in `plugins/` and `GriefPrevention3D-Crucible-1.7.10-<version>.jar` in `mods/` | The running Bukkit plugin, including its normal configuration and commands |
| [Thermos 57 and 58 alpha](../bukkit-1.7.10/README.md#stock-thermos) | Put the Thermos plugin in `plugins/` and the same Crucible companion in `mods/` | The running Bukkit plugin, using the same datastore |

Use **one** of these installations. Never run the native Forge protection mod alongside the Bukkit plugin or the Crucible companion. The companion needs the hybrid’s Bukkit world lookup. It has no commands, second copy of the core or separate player data. Restart for plugin changes. Hot reload is unverified.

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

The native build and Crucible companion share the tile hooks. During a tile tick a scoped actor tracks the source tile, including nested ticks and exceptions. The guards check vanilla World and Chunk block and metadata mutations, lookup, insertion and removal of tile entities. The chunk checks translate local offsets to absolute coordinates. Cached inventory references are checked on reads, extraction, closing-slot removal and writes in vanilla chests, hoppers, dispensers, furnaces, brewing stands and beacons. The integration test exercises chests specifically. The source and destination must be in the same claim or both unclaimed in the same world. Cross-world operations into claimed land are denied. The companion compares real Bukkit claim objects at both coordinates, including height and subdivisions. Shared [event checks](src/main/java/com/griefprevention/forge/runtime/BlockGuards.java) cover breaking, all snapshots of multi-block placement, bucket endpoints, bonemeal and hoe use. On the hybrids a Forge fake player receives no ownership through a copied profile. Connected players continue through Bukkit’s normal trust checks.

On native Forge, [hopper checks](src/main/java/com/griefprevention/forge/runtime/HopperHooks.java) also run during direct updates and hopper minecart transfers outside the tile tick. They check the source, the block being queried, both halves of a joined chest and the actual location of a returned chest cart. Loose items are filtered by position before vanilla selects its first drop. A machine using the hopper insertion helper on a protected chest gets its original input stack back. The companion leaves these native hopper hooks out because the hybrids have different transfer code.

## Evidence and limits

* Two protocol-5 clients completed the FML handshake without GP3D installed, created and resized a claim, verified a private glowstone marker, tested chest denial and container trust, reconnected after restart, revoked trust and deleted the claim.
* The [fixture mod](src/fixture/java/com/griefprevention/fixture/ForgeFixture.java) registered a custom machine block and ran a real tile update. The machine could write a block and locate a chest in wilderness. Both operations failed across the claim border. The [shared machine fixture](src/machineProbe/java/com/griefprevention/fixture/MachineProbe.java) initially reproduced unauthorized direct chunk and cached inventory operations on Forge. It now verifies both outcomes at negative coordinates. A separate server command checks the blocks and slots outside the machine tick and after restart. Forge events covered fake players with the owner's profile, custom block use, multi-placement, a boat, PvP toggling, 3D floors and ceilings and the notch of a concave claim.
* The [native hopper fixture](src/fixture/java/com/griefprevention/fixture/HopperProbe.java) reproduced a direct push into a claimed chest, a hopper cart pulling through a 3D floor and a rejected cached chest insertion consuming its input. On Forge 1614 the corrected build preserved the contents of the blocked hopper and both test chests across restart. Once the claim was deleted, the same hopper resumed transferring. Same-claim and wilderness transfers succeeded. Additional checks covered a double chest with only its far half claimed, a chest cart overlapping the search box, stationary and minecart pulls, and permitted and protected drops spawned in either order. Direct pickup calls also succeeded for local drops and left protected drops intact.
* Direct game updates compared a powered piston, bucket dispenser, flowing water, deterministic fire spread and a real explosion against wilderness controls. Those tests exercise specific updates, not every timing or redstone combination.
* A [separate hybrid fixture](../bukkit-1.7.10/probe/CrucibleMachine.java) checked actual chest contents and read the resulting block back through Bukkit. See [hybrid evidence](../bukkit-1.7.10/README.md#crucible-machine-test).

Unverified paths include raw chunk storage, retained stack objects, custom inventory implementations, asynchronous machines, entity automation beyond the tested cart paths, long-range item actions, cached combined-chest wrappers and other alternate inventories, mod-specific fluid and energy networks, and coremods that replace these methods. Test each machine and both allowed and denied paths with the intended server configuration. The synthetic fixtures belong only in disposable tests. No modpack is marked supported.
