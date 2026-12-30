package qouteall.imm_ptl.core.render.context_management;

/**
 * Remember the source when a particle is created, even if the portal was not visible at that time.
 * Never infer ownership from distance, as a nearby mob or another player may emit the same particles.
 */
public final class LocalPlayerParticles {
    private static final ScopedValue<Boolean> LOCAL = ScopedValue.newInstance();

    private LocalPlayerParticles() {}

    public interface Source {
        boolean ip_isFromLocalPlayer();
    }

    public static void duringTick(boolean local, Runnable tick) {
        ScopedValue.where(LOCAL, local).run(tick);
    }

    public static boolean isLocalSource() {
        return LOCAL.orElse(false);
    }

    public static boolean isNonLocal(Object particle) {
        return !(particle instanceof Source source && source.ip_isFromLocalPlayer());
    }
}
