package com.griefprevention.fabric;

import com.griefprevention.protection.CombatBorderSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shared by Fabric and NeoForge. Only players with a successful PvP hit need tracking. */
public final class FabricCombatBorder {
    private static volatile FabricSettings settings;
    private static final Map<UUID, Tag> tags = new HashMap<>();

    private static final class Tag {
        long hit;
        long nextFeedback;
        int remainingTicks;
        ServerLevel level;
        final List<BlockPos> glass = new ArrayList<>();
    }

    static void install(FabricSettings config) {
        settings = config;
        tags.clear();
        ModPlatform.current().onPlayerDisconnect((player, server) -> tags.remove(player.getUUID()));
    }

    public static void hit(ServerPlayer victim, ServerPlayer attacker) {
        if (settings == null || !settings.combatBorder.enabled || victim == attacker) return;
        long now = System.nanoTime() / 1_000_000L;
        tags.computeIfAbsent(attacker.getUUID(), key -> new Tag()).hit = now;
        if (victim.isAlive()) tags.computeIfAbsent(victim.getUUID(), key -> new Tag()).hit = now;
    }

    private static Tag active(ServerPlayer player) {
        Tag tag = tags.get(player.getUUID());
        if (tag == null) return null;
        CombatBorderSettings config = settings.combatBorder;
        if (config.enabled && System.nanoTime() / 1_000_000L - tag.hit < config.timeoutMillis) return tag;
        clear(player);
        return null;
    }

    public static void clear(ServerPlayer player) {
        Tag tag = tags.remove(player.getUUID());
        if (tag != null) restore(player, tag);
    }

    public static void tick(ServerPlayer player) {
        if (tags.isEmpty()) return;
        Tag tag = active(player);
        if (tag != null && tag.remainingTicks > 0 && --tag.remainingTicks == 0) restore(player, tag);
    }

    private static void restore(ServerPlayer player, Tag tag) {
        if (tag.level != null && tag.level == FabricVersionCompat.level(player)) {
            for (BlockPos pos : tag.glass) {
                if (tag.level.hasChunkAt(pos)) player.connection.send(new ClientboundBlockUpdatePacket(pos, tag.level.getBlockState(pos)));
            }
        }
        tag.glass.clear();
        tag.level = null;
        tag.remainingTicks = 0;
    }

    private static boolean entering(ServerPlayer player, ServerLevel level, BlockPos to) {
        ServerLevel from = FabricVersionCompat.level(player);
        return (level != from || !to.equals(player.blockPosition()))
                && FabricWorldProtection.combatSafe(level, to)
                && !FabricWorldProtection.combatSafe(from, player.blockPosition());
    }

    public static boolean denyTeleport(ServerPlayer player, TeleportTransition transition) {
        if (active(player) == null || !settings.combatBorder.blockTeleports) return false;
        Vec3 pos = transition.position();
        var relative = transition.relatives();
        return entering(player, transition.newLevel(), BlockPos.containing(
                pos.x + (relative.contains(Relative.X) ? player.getX() : 0),
                pos.y + (relative.contains(Relative.Y) ? player.getY() : 0),
                pos.z + (relative.contains(Relative.Z) ? player.getZ() : 0)));
    }

    public static boolean denyTeleport(ServerPlayer player, double x, double y, double z) {
        return active(player) != null && settings.combatBorder.blockTeleports
                && entering(player, FabricVersionCompat.level(player), BlockPos.containing(x, y, z));
    }

    public static boolean beforeMove(ServerPlayer player, double x, double y, double z) {
        if (settings == null || !settings.combatBorder.enabled) return false;
        ServerLevel level = FabricVersionCompat.level(player);
        // Packet handlers can first be called on the network thread. Leave validation to vanilla.
        if (!level.getServer().isSameThread() || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || player.isPassenger() || player.isSleeping() || !player.isAlive()) return false;
        Tag tag = active(player);
        if (tag == null) return false;
        BlockPos to = BlockPos.containing(x, y, z);
        if (!entering(player, level, to)) return false;
        Vec3 back = new Vec3(player.getX() - x, 0, player.getZ() - z);
        player.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
        long now = System.nanoTime() / 1_000_000L;
        if (tag.nextFeedback > now) return true;
        tag.nextFeedback = now + 500;
        CombatBorderSettings config = settings.combatBorder;
        if (config.pushBackForce > 0 && back.lengthSqr() > 0) {
            player.setDeltaMovement(back.normalize().scale(config.pushBackForce).add(0, player.getDeltaMovement().y, 0));
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
        }
        if (config.showBarrier && player.distanceToSqr(x, y, z) <= 16) show(player, level, to, tag);
        return true;
    }

    private static void show(ServerPlayer player, ServerLevel level, BlockPos to, Tag tag) {
        restore(player, tag);
        tag.level = level;
        tag.remainingTicks = 8;
        var glass = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("red_stained_glass")).defaultBlockState();
        boolean x = player.blockPosition().getX() != to.getX();
        boolean vertical = !x && player.blockPosition().getZ() == to.getZ();
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                BlockPos cell = to.offset(x ? 0 : i, vertical ? 0 : j + 1, vertical ? j : x ? i : 0);
                if (!level.hasChunkAt(cell) || !level.getBlockState(cell).isAir()
                        || !FabricWorldProtection.combatSafe(level, cell)) continue;
                player.connection.send(new ClientboundBlockUpdatePacket(cell, glass));
                tag.glass.add(cell);
            }
        }
    }
}
