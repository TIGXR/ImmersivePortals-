package qouteall.imm_ptl.core.compat.iris_compatibility;

import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4fc;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Everything Immersive Portals needs from Iris.
 * <p>
 * This class must not reference any Iris class: it is loaded without Iris. The default {@link Invoker} is a no-op
 * used when Iris is absent; {@link IrisInterfaceOnPresent} (and through it {@code compat.iris_portal_view}) is
 * instantiated reflectively by {@code IPModEntryClient} only when the {@code iris} mod is loaded.
 * <p>
 * Portal views with an active shader pack (see PORTING.md, section B): every portal view owns an Iris camera
 * pipeline (own uniforms, previous-frame matrices, G-buffers, temporal targets, shadow resources), selected while
 * the destination's LevelRenderer renders the view. Adapted from the Immersive Portals 26.3 fork (Apache-2.0).
 */
public class IrisInterface {

    public static class Invoker {
        public boolean isIrisPresent() {
            return false;
        }

        /**
         * Whether a shader pack is loaded and enabled.
         */
        public boolean isShaders() {
            return false;
        }

        public boolean isRenderingShadowMap() {
            return false;
        }

        public void reloadPipelines() {}

        @Nullable
        public String getShaderpackName() {
            return null;
        }

        /**
         * @return null when portal views can be rendered through Iris camera pipelines with the active shader pack,
         * otherwise the reason why not (the optional Iris mixins did not apply, unsupported Iris version, ...)
         */
        @Nullable
        public String getPortalViewUnsupportedReason() {
            return "Iris is not present";
        }

        /**
         * Incremented whenever Iris destroys its pipelines (shader reload, pack change, dimension change).
         * A failure of the Iris portal views is remembered until this changes.
         */
        public int getPipelineGeneration() {
            return 0;
        }

        /**
         * Saves Iris' singleton scratch state (captured matrices, fog, shadow statics). Run the result in finally.
         */
        public Runnable preserveCameraState() {
            return () -> {};
        }

        /**
         * Acquires the persistent offscreen {@link TextureTarget} paired with the pooled Iris camera
         * pipeline for {@code portalId} / {@code destWorld} on {@code currentFrame}. Reuses an idle
         * warm same-dimension slot's paired target when available so Iris never triggers
         * {@code RenderTargets.resizeIfNeeded()} on pipeline reassignment.
         */
        public @Nullable TextureTarget acquirePortalViewTarget(
            UUID portalId, @Nullable ClientLevel destWorld, int width, int height, long currentFrame
        ) {
            return null;
        }

        /**
         * Selects (reusing a warm same-dimension slot or compiling a new one if needed) the camera
         * pipeline for {@code portalId} paired with {@code target} on {@code currentFrame} as Iris'
         * current pipeline. Always run the returned restoration in finally.
         */
        public Runnable beginPortalView(UUID portalId, TextureTarget target, long currentFrame) {
            return () -> {};
        }

        /**
         * Pins {@code target}'s pooled Iris slot as in-flight so neither reuse nor eviction can
         * touch it while an enclosing ancestor portal still needs to sample it in {@code drawViews}.
         */
        public void pinPortalViewTarget(@Nullable TextureTarget target) {}

        /** Releases the in-flight pin on {@code target}'s pooled Iris slot. */
        public void unpinPortalViewTarget(@Nullable TextureTarget target) {}

        /**
         * Returns {@code true} if the most recent {@link #beginPortalView} compiled a brand-new
         * Iris camera pipeline (and clears the flag).
         */
        public boolean consumeDidCompileNewPipeline() {
            return false;
        }

        /**
         * Sets the clip plane of the shader pack's G-buffer programs (clip-space coefficients, see
         * {@code ShaderClipCoefficients}), or disables clipping with null.
         */
        public void setShaderClipping(@Nullable Vector4fc coefficients) {}

        /** Releases idle extra simultaneous-view pipelines while keeping 1 warm slot per dimension. */
        public void onFrameStart(long frame) {}

        /**
         * Whether an already-compiled Iris camera pipeline can immediately serve {@code portalId}
         * looking into {@code destWorld} on {@code currentFrame} (either an exact-UUID match or an
         * idle warm pipeline for the same destination dimension) with 0 ms shader compile cost.
         */
        public boolean hasReusablePortalViewPipeline(
            UUID portalId, @Nullable ClientLevel destWorld, long currentFrame
        ) {
            return false;
        }

        /**
         * Whether Iris' active main-world pipeline has already been prepared for the player's
         * current physical dimension (used by Voxy compat so Voxy does not bind a new dimension's
         * {@code VoxyRenderSystem} to the outgoing dimension's {@code IrisVoxyRenderPipelineData}).
         */
        public boolean isMainPipelineReadyForCurrentDimension() {
            return true;
        }

        /** Releases all cached portal-view pipelines and targets for a dynamically removed dimension. */
        public void releaseDimensionPortalViews(ResourceKey<Level> dimension) {}

        public void releaseAllPortalViews() {}

        /**
         * Ensures a {@link LevelExtractor} is not left holding a stale {@code ChunkVertexType} (which
         * would crash Sodium's {@code GlBufferArena} on stride mismatch during {@code extract()}) or,
         * when shaders are disabled, stale Iris-only chunk settings after shaders were toggled OFF.
         */
        public void syncExtractorBeforeExtract(LevelExtractor extractor) {}
    }

    public static Invoker invoker = new Invoker();

    /**
     * Immutable snapshot of all {@code WorldRenderingSettings} fields that trigger a Sodium/chunk
     * renderer reload when changed. Map and vertex-format references are compared by identity
     * because Iris' {@code WorldRenderingSettings} retains the existing reference whenever a new
     * map equals the previous one.
     */
    public static final class WorldSettingsSnapshot {
        private final @Nullable Object blockStateIds;
        private final @Nullable Object blockTypeIds;
        private final @Nullable Object vertexFormat;
        private final int ambientOcclusionBits;
        private final boolean disableDirectionalShading;
        private final boolean useSeparateAo;
        private final boolean voxelizeLightBlocks;

        public WorldSettingsSnapshot(
            @Nullable Object blockStateIds,
            @Nullable Object blockTypeIds,
            @Nullable Object vertexFormat,
            float ambientOcclusionLevel,
            boolean disableDirectionalShading,
            boolean useSeparateAo,
            boolean voxelizeLightBlocks
        ) {
            this.blockStateIds = blockStateIds;
            this.blockTypeIds = blockTypeIds;
            this.vertexFormat = vertexFormat;
            this.ambientOcclusionBits = Float.floatToIntBits(ambientOcclusionLevel);
            this.disableDirectionalShading = disableDirectionalShading;
            this.useSeparateAo = useSeparateAo;
            this.voxelizeLightBlocks = voxelizeLightBlocks;
        }

        public boolean hasShaderMaterialMaps() {
            return blockStateIds != null && blockTypeIds != null;
        }

        public boolean matchesAll(@Nullable WorldSettingsSnapshot other) {
            return other != null
                && blockStateIds == other.blockStateIds
                && matchesNonBlockStateSettings(other);
        }

        public boolean matchesVertexFormat(@Nullable WorldSettingsSnapshot other) {
            return other != null && vertexFormat == other.vertexFormat;
        }

        public boolean matchesNonBlockStateSettings(@Nullable WorldSettingsSnapshot other) {
            return other != null
                && blockTypeIds == other.blockTypeIds
                && vertexFormat == other.vertexFormat
                && ambientOcclusionBits == other.ambientOcclusionBits
                && disableDirectionalShading == other.disableDirectionalShading
                && useSeparateAo == other.useSeparateAo
                && voxelizeLightBlocks == other.voxelizeLightBlocks;
        }
    }

    /**
     * Tracks the last {@link WorldSettingsSnapshot} each {@code LevelExtractor} (and its bound
     * Sodium {@code RenderSectionManager}) was initialized or reloaded with.
     */
    public static final class WorldSettingsTracker {
        private final Map<Object, WorldSettingsSnapshot> syncedByExtractor = new WeakHashMap<>();

        public void recordSynced(@Nullable Object extractor, @Nullable WorldSettingsSnapshot snapshot) {
            if (extractor == null) {
                return;
            }
            if (snapshot == null) {
                syncedByExtractor.remove(extractor);
            }
            else {
                syncedByExtractor.put(extractor, snapshot);
            }
        }

        public void clearExtractor(@Nullable Object extractor) {
            if (extractor != null) {
                syncedByExtractor.remove(extractor);
            }
        }

        public void clearAll() {
            syncedByExtractor.clear();
        }

        /**
         * Whether {@code IrisRenderingPipeline.beginLevelRendering()} may skip
         * {@code LevelExtractor.allChanged()} because this exact extractor is already synced to the
         * current complete shader {@link WorldSettingsSnapshot}. Applies to both portal views and
         * main-world renders (e.g. after crossing a portal into a dimension whose extractor was
         * already initialized or reloaded with identical Iris settings).
         */
        public boolean shouldSkipAllChanged(
            @Nullable Object extractor,
            @Nullable WorldSettingsSnapshot current
        ) {
            if (extractor == null || current == null || !current.hasShaderMaterialMaps()) {
                return false;
            }
            WorldSettingsSnapshot synced = syncedByExtractor.get(extractor);
            return synced != null && current.matchesAll(synced);
        }

        /**
         * Whether a {@code LevelExtractor} about to run {@code extract()} needs an upfront
         * {@code allChanged()} before Sodium's {@code setupTerrain()} / {@code GlBufferArena.upload()}:
         * <ul>
         *   <li>When shaders are OFF ({@code !shadersActive}): any non-block-state setting mismatch
         *       (vertex format, blockTypeIds, AO, directional shading, light voxelization) must resync,
         *       because {@code VanillaRenderingPipeline} will not call {@code allChanged()}.</li>
         *   <li>When shaders are ON ({@code shadersActive}): any {@code ChunkVertexType} mismatch must
         *       resync before {@code extract()} runs, because Sodium's {@code RenderRegion$DeviceResources}
         *       reads global {@code ChunkMeshFormats.getCurrent()} while the stale {@code ChunkBuilder}
         *       still builds vertices in the old stride (crashing {@code GpuBuffer.slice}).</li>
         * </ul>
         */
        public boolean needsPreExtractResync(
            boolean shadersActive,
            @Nullable Object extractor,
            @Nullable WorldSettingsSnapshot current
        ) {
            if (extractor == null || current == null) {
                return false;
            }
            WorldSettingsSnapshot synced = syncedByExtractor.get(extractor);
            if (synced == null) {
                return false;
            }
            if (!shadersActive) {
                return !current.matchesNonBlockStateSettings(synced);
            }
            return !current.matchesVertexFormat(synced);
        }
    }
}
