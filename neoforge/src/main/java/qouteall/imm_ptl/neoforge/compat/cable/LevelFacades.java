package qouteall.imm_ptl.neoforge.compat.cable;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Cable Facades normally has one pair of static maps. Portals can keep several levels live. */
public final class LevelFacades {
    public interface Holder {
        LevelFacades ip_facades();
    }

    public final Map<BlockPos, Object> blocks = new ConcurrentHashMap<>();
    public final Map<ChunkPos, List<BlockPos>> loaded = new ConcurrentHashMap<>();
    private static final ThreadLocal<LevelFacades> rendering = new ThreadLocal<>();

    public static @Nullable LevelFacades current() {
        LevelFacades scoped = rendering.get();
        if (scoped != null) return scoped;
        // Redirected packets already run with their level installed.
        // The block registry also probes collision shapes before client construction.
        Minecraft client = Minecraft.getInstance();
        return client != null && client.level instanceof Holder holder ? holder.ip_facades() : null;
    }

    /** Section workers must use their own region, even if the main camera has switched back. */
    public <T> T withContext(Supplier<T> body) {
        LevelFacades previous = rendering.get();
        rendering.set(this);
        try {
            return body.get();
        }
        finally {
            if (previous == null) rendering.remove();
            else rendering.set(previous);
        }
    }

    // Both the position list and unloading are owned by the client thread.
    public void track(BlockPos pos) {
        List<BlockPos> positions = loaded.computeIfAbsent(ChunkPos.containing(pos), key -> new ArrayList<>());
        if (!positions.contains(pos)) positions.add(pos.immutable());
    }

    public void unload(ChunkPos pos) {
        List<BlockPos> positions = loaded.remove(pos);
        if (positions != null) positions.forEach(blocks::remove);
    }
}
