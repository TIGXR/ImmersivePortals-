package qouteall.imm_ptl.peripheral.wand;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.imm_ptl.core.portal.util.PortalLocalXYNormalized;
import qouteall.q_misc_util.my_util.DQuaternion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortalWandGeometryTest {
    private static final Vec3 WIDTH = new Vec3(2, 0, 0);
    private static final Vec3 HEIGHT = new Vec3(0, 2, 0);

    private static ProtoPortalSide side(Vec3 corner, Vec3 width, Vec3 height) {
        var side = new ProtoPortalSide(
            ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("test", "first")), corner
        );
        side.placeCursor(corner.add(width));
        side.placeCursor(corner.add(height));
        return side;
    }

    @Test
    void coincidentSidesOverlapAfterQuarterTurnOrFlip() {
        var first = side(Vec3.ZERO, WIDTH, HEIGHT);
        var rotated = side(WIDTH, HEIGHT, WIDTH.scale(-1));
        var flipped = side(WIDTH, WIDTH.scale(-1), HEIGHT);
        assertTrue(PortalWandInteraction.sidesOverlap(first, rotated));
        assertTrue(PortalWandInteraction.sidesOverlap(first, flipped));
    }

    @Test
    void diagonalSeparationMustBeCheckedAlongBothRectanglesAxes() {
        var first = side(Vec3.ZERO, WIDTH, HEIGHT);
        Vec3 diagonal = new Vec3(1, 1, 0);
        Vec3 otherDiagonal = new Vec3(-1, 1, 0);
        // This diamond's bounding box overlaps the square, but the diamond itself misses it.
        var outside = side(new Vec3(2.75, 1.75, 0), diagonal, otherDiagonal);
        var inside = side(new Vec3(2.25, 1.25, 0), diagonal, otherDiagonal);
        assertFalse(PortalWandInteraction.sidesOverlap(first, outside));
        assertFalse(PortalWandInteraction.sidesOverlap(outside, first));
        assertTrue(PortalWandInteraction.sidesOverlap(first, inside));
    }

    @Test
    void touchingEdgesAndSeparatePlanesOrDimensionsDoNotOverlap() {
        var first = side(Vec3.ZERO, WIDTH, HEIGHT);
        assertFalse(PortalWandInteraction.sidesOverlap(first, side(WIDTH, WIDTH, HEIGHT)));
        assertFalse(PortalWandInteraction.sidesOverlap(first, side(new Vec3(0, 0, 1), WIDTH, HEIGHT)));
        assertFalse(PortalWandInteraction.sidesOverlap(first, side(Vec3.ZERO, WIDTH, new Vec3(0, 0, 2))));
        var otherWorld = side(Vec3.ZERO, WIDTH, HEIGHT);
        otherWorld.dimension = ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("test", "second"));
        assertFalse(PortalWandInteraction.sidesOverlap(first, otherWorld));
    }

    @Test
    void tiltedSidesSharingOneEdgeStayDistinctForEitherAnchorOrder() {
        double angle = Math.toRadians(5);
        Vec3 tilted = new Vec3(0, 2 * Math.cos(angle), 2 * Math.sin(angle));
        var first = side(Vec3.ZERO, WIDTH, HEIGHT);
        var second = side(Vec3.ZERO, WIDTH, tilted);
        assertFalse(PortalWandInteraction.sidesOverlap(first, second));
        assertFalse(PortalWandInteraction.sidesOverlap(second, first));
        assertFalse(PortalWandInteraction.sidesOverlap(
            side(WIDTH.add(HEIGHT), WIDTH.scale(-1), HEIGHT.scale(-1)),
            side(WIDTH.add(tilted), WIDTH.scale(-1), tilted.scale(-1))
        ));
        assertTrue(PortalWandInteraction.sidesOverlap(first, side(new Vec3(0, 0, 0.0001), WIDTH, HEIGHT)));
    }

    @Test
    void verySmallValidSidesStillHaveDistinctPlanes() {
        Vec3 width = new Vec3(0.002, 0, 0);
        Vec3 height = new Vec3(0, 0.002, 0);
        var first = side(Vec3.ZERO, width, height);
        assertTrue(PortalWandInteraction.sidesOverlap(first, side(Vec3.ZERO, width, height)));
        assertFalse(PortalWandInteraction.sidesOverlap(first, side(new Vec3(0, 0, 1), width, height)));
        assertFalse(PortalWandInteraction.sidesOverlap(first, side(Vec3.ZERO, width, new Vec3(0, 0.002, 0.0002))));
    }

    @Test
    void anchoredBoxDragScalesDepthOnlyDuringUniformResize() {
        var box = new UnilateralPortalState(
            side(Vec3.ZERO, WIDTH, HEIGHT).dimension, Vec3.ZERO, DQuaternion.identity, 2, 2, 3
        );
        var center = new PortalLocalXYNormalized(0.5, 0.5);
        var edge = new PortalLocalXYNormalized(1, 0.5);
        var rotated = PortalWandInteraction.performDragWithOneLockedAnchor(
            box, center, edge, new Vec3(0, 1, 0), null, false, false
        );
        var scaled = PortalWandInteraction.performDragWithOneLockedAnchor(
            box, center, edge, new Vec3(2, 0, 0), null, false, false
        );
        var stretched = PortalWandInteraction.performDragWithOneLockedAnchor(
            box, center, edge, new Vec3(2, 0, 0), null, false, true
        );
        assertEquals(3, rotated.newState().thickness(), 1e-8);
        assertEquals(6, scaled.newState().thickness(), 1e-8);
        assertEquals(3, stretched.newState().thickness(), 1e-8);
    }

    @Test
    void copyPlacementIncludesTheRangeBoundaryButRejectsInvalidOrMoreDistantCenters() {
        Vec3 player = new Vec3(24, 70, -12);
        assertTrue(PortalWandInteraction.isCopyPlacementInRange(player, player.add(0, 0, -64)));
        assertFalse(PortalWandInteraction.isCopyPlacementInRange(player, player.add(0, 0, -64.001)));
        assertFalse(PortalWandInteraction.isCopyPlacementInRange(player, player.add(Double.NaN, 0, 0)));
    }

    @Test
    void copyPlacementUsesFinalPortalCenterAfterHeightOffset() {
        Vec3 player = new Vec3(-25, 80, 4);
        Vec3 cursor = player.add(63, 1.62, 0);
        assertTrue(PortalWandInteraction.isCopyPlacementInRange(player, cursor));
        assertFalse(PortalWandInteraction.isCopyPlacementInRange(player, cursor.add(0, 12, 0)));
        assertTrue(PortalWandInteraction.isCopyPlacementInRange(player, cursor.add(0, 2, 0)));
    }

    @Test
    void perpendicularityRejectsSkewInEitherDirection() {
        Vec3 horizontal = WIDTH.normalize();
        assertTrue(PortalWandInteraction.arePerpendicular(horizontal, HEIGHT.normalize()));
        assertTrue(PortalWandInteraction.arePerpendicular(horizontal, new Vec3(-0.0005, 1, 0).normalize()));
        assertFalse(PortalWandInteraction.arePerpendicular(horizontal, new Vec3(1, 1, 0).normalize()));
        assertFalse(PortalWandInteraction.arePerpendicular(horizontal, new Vec3(-1, 1, 0).normalize()));
        assertFalse(PortalWandInteraction.arePerpendicular(horizontal, horizontal.scale(-1)));
    }
}
