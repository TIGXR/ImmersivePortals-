package qouteall.imm_ptl.core.ducks;

public interface IELevelExtractorPortal {
    /**
     * Forces the next {@code LevelExtractor.extract} call to re-apply the current camera's cull
     * frustum against {@code SectionOcclusionGraph}'s octree even when pitch/yaw happen to match
     * the previous view rendered through this extractor.
     */
    void ip_invalidateFrustumCache();

    void ip_markPortalSectionDirty(int x, int y, int z, boolean fromPlayer);
}
