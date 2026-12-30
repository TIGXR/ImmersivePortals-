package qouteall.imm_ptl.core.render;

import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * Clips the packed quads emitted by ModelPart.Cube. Runs before upload, so it
 * works with both vanilla and shader packs without rewriting entity shaders.
 */
class ClippedModelQuads implements VertexConsumer {
    private final VertexConsumer target;
    final ModelClipPlane plane;
    private Vertex[] quad;
    private Vertex[] intersections;
    private Vertex[] polygon;
    private int count;

    ClippedModelQuads(VertexConsumer target, ModelClipPlane plane) {
        this.target = target;
        this.plane = plane;
    }

    @Override
    public void addVertex(
        float x, float y, float z, int color, float u, float v, int overlay, int light,
        float nx, float ny, float nz
    ) {
        // A bulk writer can discard or forward the entire model without
        // allocating any temporary vertices.
        if (quad == null) quad = new Vertex[]{new Vertex(), new Vertex(), new Vertex(), new Vertex()};
        Vertex vertex = quad[count++];
        vertex.x = x;
        vertex.y = y;
        vertex.z = z;
        vertex.distance = plane.distance(x, y, z);
        vertex.color = color;
        vertex.u = u;
        vertex.v = v;
        vertex.overlay = overlay;
        vertex.light = light;
        vertex.nx = nx;
        vertex.ny = ny;
        vertex.nz = nz;
        if (count == 4) {
            count = 0;
            emitClippedQuad();
        }
    }

    private void emitClippedQuad() {
        int inside = 0;
        for (Vertex vertex : quad) {
            if (vertex.distance >= 0) inside++;
        }
        if (inside == 0) return;
        if (inside == 4) {
            for (Vertex vertex : quad) vertex.emit(target);
            return;
        }

        if (polygon == null) {
            intersections = new Vertex[]{new Vertex(), new Vertex(), new Vertex(), new Vertex()};
            polygon = new Vertex[6];
        }
        int size = 0;
        int cuts = 0;
        Vertex previous = quad[3];
        for (Vertex vertex : quad) {
            // An endpoint on the plane is already part of the polygon.
            if (previous.distance * vertex.distance < 0) {
                Vertex cut = intersections[cuts++];
                cut.between(previous, vertex);
                polygon[size++] = cut;
            }
            if (vertex.distance >= 0) polygon[size++] = vertex;
            previous = vertex;
        }

        // Keep the original winding. A triangle uses a duplicated last corner
        // because the destination buffer still groups vertices into quads.
        for (int i = 1; i + 1 < size; i += 2) {
            polygon[0].emit(target);
            polygon[i].emit(target);
            polygon[i + 1].emit(target);
            polygon[Math.min(i + 2, size - 1)].emit(target);
        }
    }

    private static final class Vertex {
        float x, y, z, u, v, nx, ny, nz, distance;
        int color, overlay, light;

        void emit(VertexConsumer sink) {
            sink.addVertex(x, y, z, color, u, v, overlay, light, nx, ny, nz);
        }

        void between(Vertex a, Vertex b) {
            float t = a.distance / (a.distance - b.distance);
            x = a.x + t * (b.x - a.x);
            y = a.y + t * (b.y - a.y);
            z = a.z + t * (b.z - a.z);
            u = a.u + t * (b.u - a.u);
            v = a.v + t * (b.v - a.v);
            nx = a.nx + t * (b.nx - a.nx);
            ny = a.ny + t * (b.ny - a.ny);
            nz = a.nz + t * (b.nz - a.nz);
            color = interpolate(a.color, b.color, 8, t);
            overlay = interpolate(a.overlay, b.overlay, 16, t);
            light = interpolate(a.light, b.light, 16, t);
        }

        private static int interpolate(int a, int b, int bits, float t) {
            if (a == b) return a;
            int mask = (1 << bits) - 1;
            int result = 0;
            for (int shift = 0; shift < 32; shift += bits) {
                int first = a >>> shift & mask;
                int last = b >>> shift & mask;
                result |= Math.round(first + (last - first) * t) << shift;
            }
            return result;
        }
    }

    // Custom models can submit arbitrary attributes incrementally. Preserve that
    // stream instead of assuming a vertex layout or an end-of-vertex signal.
    @Override public VertexConsumer addVertex(float x, float y, float z) { return target.addVertex(x, y, z); }
    @Override public VertexConsumer setColor(int r, int g, int b, int a) { return target.setColor(r, g, b, a); }
    @Override public VertexConsumer setColor(int argb) { return target.setColor(argb); }
    @Override public VertexConsumer setUv(float u, float v) { return target.setUv(u, v); }
    @Override public VertexConsumer setUv1(int u, int v) { return target.setUv1(u, v); }
    @Override public VertexConsumer setUv2(int u, int v) { return target.setUv2(u, v); }
    @Override public VertexConsumer setUv3(float u, float v) { return target.setUv3(u, v); }
    @Override public VertexConsumer setNormal(float x, float y, float z) { return target.setNormal(x, y, z); }
    @Override public VertexConsumer setLineWidth(float width) { return target.setLineWidth(width); }
}
