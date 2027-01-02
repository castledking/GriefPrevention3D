package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.protection.BlockPoint;
import com.griefprevention.protection.CombatBarrier;
import com.griefprevention.protection.CombatBorderSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Shared by Fabric and NeoForge. Only players with a successful PvP hit need tracking. */
public final class FabricCombatBorder {
    private static volatile FabricSettings settings;
    private static final Map<UUID, Tag> tags = new HashMap<>();

    private static final class Tag {
        long hit;
        long nextFeedback;
        int ticksUntilUpdate;
        ServerLevel level;
        final CombatBarrier barrier = new CombatBarrier();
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
        if (tag == null) return;
        CombatBorderSettings config = settings.combatBorder;
        if (!config.showBarrier) {
            if (tag.level != null) restore(player, tag);
            return;
        }

        ServerLevel level = FabricVersionCompat.level(player);
        if (tag.level != level) {
            // The client discarded the old dimension. Never send its blocks in the new one.
            tag.barrier.forget();
            tag.level = level;
        } else if (--tag.ticksUntilUpdate > 0) {
            return;
        }
        tag.ticksUntilUpdate = CombatBarrier.UPDATE_TICKS;
        BlockPos pos = player.blockPosition();
        ClaimBounds area = CombatBarrier.area(pos.getX(), pos.getY(), pos.getZ(), config.barrierRadius);
        FabricWorldProtection.updateCombatBarrier(level, area, tag.barrier, new BarrierView(player, level));
    }

    private static void restore(ServerPlayer player, Tag tag) {
        if (!tag.barrier.isEmpty() && tag.level == FabricVersionCompat.level(player)) {
            tag.barrier.clear(new BarrierView(player, tag.level));
        } else {
            tag.barrier.forget();
        }
        tag.level = null;
    }

    private static boolean entering(ServerPlayer player, ServerLevel level, BlockPos to) {
        ServerLevel from = FabricVersionCompat.level(player);
        return (level != from || !to.equals(player.blockPosition()))
                && FabricWorldProtection.combatSafe(level, to)
                && !FabricWorldProtection.combatSafe(from, player.blockPosition());
    }

    /** Whether the player is fighting, so that where a teleport leads has to be known. */
    public static boolean guardsTeleports(ServerPlayer player) {
        return active(player) != null && settings.combatBorder.blockTeleports;
    }

    /** @param level the world the player would arrive in */
    public static boolean denyTeleport(ServerPlayer player, ServerLevel level, double x, double y, double z) {
        return guardsTeleports(player) && entering(player, level, BlockPos.containing(x, y, z));
    }
    public static boolean denyTeleport(ServerPlayer player, double x, double y, double z) {
        return denyTeleport(player, FabricVersionCompat.level(player), x, y, z);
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
        return true;
    }

    private static final class BarrierView implements CombatBarrier.View {
        private final ServerPlayer player;
        private final ServerLevel level;
        private BlockState glass;

        BarrierView(ServerPlayer player, ServerLevel level) {
            this.player = player;
            this.level = level;
        }

        private boolean loaded(BlockPos pos) {
            return pos.getY() >= level.getMinY() && pos.getY() <= level.getMaxY() && level.hasChunkAt(pos);
        }

        @Override public boolean isAir(BlockPoint point) {
            BlockPos pos = new BlockPos(point.x(), point.y(), point.z());
            return loaded(pos) && level.getBlockState(pos).isAir();
        }

        @Override public void show(BlockPoint point) {
            if (glass == null) glass = FabricRegistries.block("red_stained_glass").defaultBlockState();
            BlockPos pos = new BlockPos(point.x(), point.y(), point.z());
            player.connection.send(new ClientboundBlockUpdatePacket(pos, glass));
        }

        @Override public void restore(BlockPoint point) {
            BlockPos pos = new BlockPos(point.x(), point.y(), point.z());
            if (loaded(pos)) player.connection.send(new ClientboundBlockUpdatePacket(pos, level.getBlockState(pos)));
        }
    }
}
