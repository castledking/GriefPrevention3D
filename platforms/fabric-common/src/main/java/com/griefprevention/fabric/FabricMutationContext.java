package com.griefprevention.fabric;

import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

/** Nested mutation scopes are restored even when a vanilla operation throws. */
public final class FabricMutationContext {
    public static final class Context
    {
        private final BlockPos growthOrigin;
        private final Entity actor;
        private final boolean portal;
        private final boolean silverfish;
        private final boolean rabbit;
        private final boolean death;

        public Context(
                BlockPos growthOrigin,
                Entity actor,
                boolean portal,
                boolean silverfish,
                boolean rabbit,
                boolean death)
        {
            this.growthOrigin = growthOrigin;
            this.actor = actor;
            this.portal = portal;
            this.silverfish = silverfish;
            this.rabbit = rabbit;
            this.death = death;
        }

        public BlockPos growthOrigin()
        {
            return this.growthOrigin;
        }

        public Entity actor()
        {
            return this.actor;
        }

        public boolean portal()
        {
            return this.portal;
        }

        public boolean silverfish()
        {
            return this.silverfish;
        }

        public boolean rabbit()
        {
            return this.rabbit;
        }

        public boolean death()
        {
            return this.death;
        }
    }

    private static final ThreadLocal<Context> CURRENT = new ThreadLocal<>();
    public static Context current() { return CURRENT.get(); }
    public static <T> T during(Context context, Supplier<T> action) {
        Context previous = CURRENT.get();
        CURRENT.set(context);
        try { return action.get(); }
        finally { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); }
    }
    private FabricMutationContext() {}
}
