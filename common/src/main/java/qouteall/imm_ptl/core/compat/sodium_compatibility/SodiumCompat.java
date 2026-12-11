package qouteall.imm_ptl.core.compat.sodium_compatibility;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Runtime helpers for Sodium compatibility.
 * Uses zero compile-time Sodium types so Immersive Portals builds and runs cleanly without Sodium.
 * <p>
 * Covers two critical interactions with Sodium 0.9.x:
 * <ol>
 *   <li>Skipping the redundant immediate {@code SodiumWorldRenderer.reload()} on the first {@code extract()}
 *       of a newly created secondary client world whose {@code SodiumWorldRenderer} was just initialized by
 *       {@code setLevel()}.</li>
 *   <li>Invalidating Sodium's {@code RenderSectionManager} async-cull cache ({@code pendingTask} +
 *       {@code cullResults}) whenever a {@code LevelRenderer} is shared across different cameras in the
 *       same frame (e.g. a nested return portal rendering into {@code mc.levelRenderer} before the main
 *       camera renders). Because Sodium's {@code SectionTree.isValidFor(Viewport, float)} only checks
 *       chunk-section distance within {@code bfsWidth} (not orientation or exact block occlusion), a
 *       nearby nested portal's {@code REGULAR}/{@code WIDE} tree can otherwise be reused for the main
 *       camera and aggressively cull main-world terrain directly in front of the player.</li>
 * </ol>
 */
public final class SodiumCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger(SodiumCompat.class);

    private static final Set<Object> SKIP_INITIAL_RELOAD =
        Collections.newSetFromMap(new WeakHashMap<>());

    // Lazily resolved reflective handles for Sodium 0.9.x public interfaces & RenderSectionManager
    private static boolean terrainHooksResolved = false;
    private static @Nullable Class<?> levelRendererExtensionClass;
    private static @Nullable Method sodiumGetWorldRendererMethod;
    private static @Nullable Method scheduleTerrainUpdateMethod;
    private static @Nullable Field renderSectionManagerField;
    private static @Nullable Method consumeCullTaskResultsMethod;
    private static @Nullable Field cullResultsField;
    private static @Nullable Method markGraphDirtyMethod;
    private static @Nullable Method notifyChangedCameraMethod;
    private static @Nullable Method invalidateRenderListsMethod;

    private SodiumCompat() {}

    public static void onSetLevel(
        @Nullable Object sodiumWorldRenderer,
        boolean hasLevel,
        boolean creatingSecondaryClientWorld
    ) {
        if (sodiumWorldRenderer == null) {
            return;
        }
        if (hasLevel && creatingSecondaryClientWorld) {
            SKIP_INITIAL_RELOAD.add(sodiumWorldRenderer);
        }
        else {
            SKIP_INITIAL_RELOAD.remove(sodiumWorldRenderer);
        }
    }

    public static boolean consumeSkipInitialReload(@Nullable Object sodiumWorldRenderer) {
        return sodiumWorldRenderer != null && SKIP_INITIAL_RELOAD.remove(sodiumWorldRenderer);
    }

    public static void onExplicitAllChanged(
        @Nullable Object sodiumWorldRenderer,
        boolean creatingSecondaryClientWorld
    ) {
        if (sodiumWorldRenderer != null && !creatingSecondaryClientWorld) {
            SKIP_INITIAL_RELOAD.remove(sodiumWorldRenderer);
        }
    }

    /**
     * Drains any in-flight Sodium async cull task, clears cached {@code SectionTree} entries in
     * {@code RenderSectionManager.cullResults}, and marks the terrain graph, camera state, and render
     * lists dirty so the next {@code LevelRenderer.update(camera)} computes fresh visibility for the
     * active camera instead of reusing a stale nearby portal's {@code REGULAR}/{@code WIDE} tree.
     * <p>
     * Safe no-op when Sodium is not installed or if internal fields differ in a future Sodium version.
     */
    public static void invalidateTerrainGraph(@Nullable Object levelRenderer) {
        if (levelRenderer == null) {
            return;
        }
        resolveTerrainHooksIfNeeded();
        if (levelRendererExtensionClass == null
            || sodiumGetWorldRendererMethod == null
            || !levelRendererExtensionClass.isInstance(levelRenderer)) {
            return;
        }
        try {
            Object swr = sodiumGetWorldRendererMethod.invoke(levelRenderer);
            if (swr == null) {
                return;
            }
            if (scheduleTerrainUpdateMethod != null) {
                scheduleTerrainUpdateMethod.invoke(swr);
            }
            if (renderSectionManagerField != null) {
                Object rsm = renderSectionManagerField.get(swr);
                if (rsm != null) {
                    if (consumeCullTaskResultsMethod != null) {
                        consumeCullTaskResultsMethod.invoke(rsm, Boolean.TRUE);
                    }
                    if (cullResultsField != null) {
                        Object mapObj = cullResultsField.get(rsm);
                        if (mapObj instanceof Map<?, ?> map) {
                            map.clear();
                        }
                    }
                    if (markGraphDirtyMethod != null) {
                        markGraphDirtyMethod.invoke(rsm);
                    }
                    if (notifyChangedCameraMethod != null) {
                        notifyChangedCameraMethod.invoke(rsm);
                    }
                    if (invalidateRenderListsMethod != null) {
                        invalidateRenderListsMethod.invoke(rsm);
                    }
                }
            }
        }
        catch (Throwable t) {
            LOGGER.debug("Failed to invalidate Sodium terrain graph cache", t);
        }
    }

    private static void resolveTerrainHooksIfNeeded() {
        if (terrainHooksResolved) {
            return;
        }
        terrainHooksResolved = true;
        try {
            Class<?> extClass = Class.forName("net.caffeinemc.mods.sodium.client.world.LevelRendererExtension");
            Method getSwr = extClass.getMethod("sodium$getWorldRenderer");
            Class<?> swrClass = Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
            Method sched = swrClass.getMethod("scheduleTerrainUpdate");
            levelRendererExtensionClass = extClass;
            sodiumGetWorldRendererMethod = getSwr;
            scheduleTerrainUpdateMethod = sched;

            try {
                Field rsmField = swrClass.getDeclaredField("renderSectionManager");
                rsmField.setAccessible(true);
                renderSectionManagerField = rsmField;
                Class<?> rsmClass = rsmField.getType();
                try {
                    Method consume = rsmClass.getDeclaredMethod("consumeCullTaskResults", boolean.class);
                    consume.setAccessible(true);
                    consumeCullTaskResultsMethod = consume;
                }
                catch (Throwable ignored) {}
                try {
                    Field cullResults = rsmClass.getDeclaredField("cullResults");
                    cullResults.setAccessible(true);
                    cullResultsField = cullResults;
                }
                catch (Throwable ignored) {}
                try {
                    markGraphDirtyMethod = rsmClass.getMethod("markGraphDirty");
                }
                catch (Throwable ignored) {}
                try {
                    notifyChangedCameraMethod = rsmClass.getMethod("notifyChangedCamera");
                }
                catch (Throwable ignored) {}
                try {
                    Method invLists = rsmClass.getDeclaredMethod("invalidateRenderLists");
                    invLists.setAccessible(true);
                    invalidateRenderListsMethod = invLists;
                }
                catch (Throwable ignored) {}
            }
            catch (Throwable t) {
                LOGGER.debug("Sodium RenderSectionManager cull cache handles unavailable: {}", t.toString());
            }
        }
        catch (ClassNotFoundException ignored) {
            // Sodium not present
        }
        catch (Throwable t) {
            LOGGER.debug("Sodium terrain invalidation hooks unavailable: {}", t.toString());
        }
    }

    static void clearForTesting() {
        SKIP_INITIAL_RELOAD.clear();
    }
}
