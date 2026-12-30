package qouteall.imm_ptl.core.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.entity.state.EntityRenderState.ShadowPiece;

import java.util.AbstractList;
import java.util.List;

/** Carry the plane with a deferred vanilla shadow submission, independently of the active camera. */
public final class CrossingShadow extends AbstractList<ShadowPiece> {
    private final List<ShadowPiece> pieces;
    private final ModelClipPlane plane;
    private VertexConsumer target;
    private VertexConsumer clipped;

    public CrossingShadow(List<ShadowPiece> pieces, ModelClipPlane plane) {
        this.pieces = pieces;
        this.plane = plane;
    }

    @Override public ShadowPiece get(int index) { return pieces.get(index); }
    @Override public int size() { return pieces.size(); }

    public VertexConsumer clip(VertexConsumer buffer) {
        // 26.1 emits one vertex per call with no per-shadow helper. Keep the
        // four calls in the same submission on a single quad consumer.
        if (buffer != target) {
            target = buffer;
            clipped = plane.clip(buffer);
        }
        return clipped;
    }
}
