package qouteall.imm_ptl.core.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.caffeinemc.mods.sodium.api.util.ColorARGB;
import net.caffeinemc.mods.sodium.api.util.NormI8;
import net.caffeinemc.mods.sodium.api.vertex.attributes.common.ColorAttribute;
import net.caffeinemc.mods.sodium.api.vertex.attributes.common.LightAttribute;
import net.caffeinemc.mods.sodium.api.vertex.attributes.common.NormalAttribute;
import net.caffeinemc.mods.sodium.api.vertex.attributes.common.OverlayAttribute;
import net.caffeinemc.mods.sodium.api.vertex.attributes.common.PositionAttribute;
import net.caffeinemc.mods.sodium.api.vertex.attributes.common.TextureAttribute;
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter;
import net.caffeinemc.mods.sodium.api.vertex.format.common.EntityVertex;
import org.lwjgl.system.MemoryStack;

/** Keep Sodium's bulk writer for intact faces. Only cut faces need to be unpacked. */
final class SodiumClippedModelQuads extends ClippedModelQuads implements VertexBufferWriter {
    private final VertexBufferWriter writer;

    static VertexConsumer create(VertexConsumer target, ModelClipPlane plane) {
        VertexBufferWriter writer = VertexBufferWriter.sodium$tryOf(target);
        if (writer == null) return new ClippedModelQuads(target, plane);
        return new SodiumClippedModelQuads(target, plane, writer);
    }

    private SodiumClippedModelQuads(VertexConsumer target, ModelClipPlane plane, VertexBufferWriter writer) {
        super(target, plane);
        this.writer = writer;
    }

    @Override
    public void sodium$push(MemoryStack stack, long start, int count, VertexFormat format) {
        // This layout is specific to Sodium's EntityVertex. Pass other layouts
        // through untouched, just like custom models using incremental attributes.
        if (format != EntityVertex.FORMAT || EntityVertex.STRIDE != 36 || (count & 3) != 0) {
            writer.sodium$push(stack, start, count, format);
            return;
        }
        int first = 0;
        for (int i = 0; i < count; i += 4) {
            long quad = start + (long) i * EntityVertex.STRIDE;
            int inside = 0;
            for (int corner = 0; corner < 4; corner++) {
                long pos = quad + corner * EntityVertex.STRIDE;
                if (plane.distance(
                    PositionAttribute.getX(pos), PositionAttribute.getY(pos), PositionAttribute.getZ(pos)
                ) >= 0) inside++;
            }
            if (inside == 4) continue;
            if (first < i) {
                writer.sodium$push(stack, start + (long) first * EntityVertex.STRIDE, i - first, format);
            }
            if (inside != 0) {
                for (int corner = 0; corner < 4; corner++) {
                    addPackedVertex(quad + corner * EntityVertex.STRIDE);
                }
            }
            first = i + 4;
        }
        if (first < count) {
            writer.sodium$push(stack, start + (long) first * EntityVertex.STRIDE, count - first, format);
        }
    }

    private void addPackedVertex(long ptr) {
        int normal = NormalAttribute.get(ptr + 32);
        // ABGR <-> ARGB is the same red/blue swap in both directions.
        addVertex(
            PositionAttribute.getX(ptr), PositionAttribute.getY(ptr), PositionAttribute.getZ(ptr),
            ColorARGB.toABGR(ColorAttribute.get(ptr + 12)),
            TextureAttribute.getU(ptr + 16), TextureAttribute.getV(ptr + 16),
            OverlayAttribute.get(ptr + 24), LightAttribute.get(ptr + 28),
            NormI8.unpackX(normal), NormI8.unpackY(normal), NormI8.unpackZ(normal)
        );
    }
}
