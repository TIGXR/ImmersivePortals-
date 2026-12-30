package qouteall.imm_ptl.core;

import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

// Uses vanilla registries. Patched loader registries need a running mod loader,
// so those variants exercise the same attributes in the dedicated-server restart checks.
class ScaleAttributeRoundTripTest {
    @org.junit.jupiter.api.BeforeAll
    static void initializeAttributes() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void oldScaleOnlySavesGainMotionOnceWithoutChangingOtherScaleSources() {
        var defaults = AttributeSupplier.builder()
            .add(Attributes.SCALE, 1.25)
            .add(Attributes.MOVEMENT_SPEED, 0.25)
            .build();
        var legacy = new AttributeMap(defaults);
        ScaleUtils.restoreScaledMotion(legacy);
        assertEquals(0.25, legacy.getValue(Attributes.MOVEMENT_SPEED));
        assertFalse(legacy.hasModifier(Attributes.MOVEMENT_SPEED, ScaleUtils.SCALED_MOTION));

        ScaleUtils.setMultiplier(legacy.getInstance(Attributes.SCALE), ScaleUtils.IPORTAL_SCALING, 2);
        var loaded = new AttributeMap(defaults);
        loaded.apply(legacy.pack());
        ScaleUtils.restoreScaledMotion(loaded);
        assertEquals(2.5, loaded.getValue(Attributes.SCALE));
        assertEquals(0.5, loaded.getValue(Attributes.MOVEMENT_SPEED));
        var speed = loaded.getInstance(Attributes.MOVEMENT_SPEED);
        var motion = speed.getModifier(ScaleUtils.SCALED_MOTION);
        ScaleUtils.restoreScaledMotion(loaded);
        assertSame(motion, speed.getModifier(ScaleUtils.SCALED_MOTION));
        assertEquals(0.5, speed.getValue());
    }

    @Test
    void attributesSurviveSaveAndReloadAndReturnToTheirOriginalValues() {
        var defaults = AttributeSupplier.builder()
            .add(Attributes.SCALE, 1)
            .add(Attributes.MOVEMENT_SPEED, 0.25)
            .add(Attributes.JUMP_STRENGTH, 0.42)
            .add(Attributes.STEP_HEIGHT, 0.6)
            .add(Attributes.SAFE_FALL_DISTANCE, 3)
            .add(Attributes.FALL_DAMAGE_MULTIPLIER, 1)
            .build();
        var original = new AttributeMap(defaults);
        ScaleUtils.setMultiplier(original.getInstance(Attributes.SCALE), ScaleUtils.IPORTAL_SCALING, 2);
        ScaleUtils.setMotionModifiers(original, 2);
        var loaded = new AttributeMap(defaults);
        loaded.apply(original.pack());
        assertEquals(2, loaded.getValue(Attributes.SCALE));
        assertEquals(0.5, loaded.getValue(Attributes.MOVEMENT_SPEED));
        assertEquals(0.42 * Math.sqrt(2), loaded.getValue(Attributes.JUMP_STRENGTH), 1e-9);
        assertEquals(1.2, loaded.getValue(Attributes.STEP_HEIGHT), 1e-9);
        assertEquals(6, loaded.getValue(Attributes.SAFE_FALL_DISTANCE));
        assertEquals(0.5, loaded.getValue(Attributes.FALL_DAMAGE_MULTIPLIER));
        ScaleUtils.setMultiplier(loaded.getInstance(Attributes.SCALE), ScaleUtils.IPORTAL_SCALING, 1);
        ScaleUtils.setMotionModifiers(loaded, 1);
        for (var attr : java.util.List.of(Attributes.SCALE, Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH,
            Attributes.STEP_HEIGHT, Attributes.SAFE_FALL_DISTANCE, Attributes.FALL_DAMAGE_MULTIPLIER)) {
            assertEquals(loaded.getBaseValue(attr), loaded.getValue(attr));
            assertTrue(loaded.getInstance(attr).getPermanentModifiers().isEmpty());
        }
    }

    @Test
    void replacingAndRemovingPortalModifiersPreservesTheBaseAndOtherMods() {
        var speed = new AttributeInstance(Holder.direct(new RangedAttribute("speed", 0.25, 0, 1024)), a -> {});
        Identifier other = Identifier.fromNamespaceAndPath("other", "boots");
        speed.addPermanentModifier(new AttributeModifier(other, 0.125, AttributeModifier.Operation.ADD_VALUE));
        ScaleUtils.setMultiplier(speed, ScaleUtils.SCALED_MOTION, 2);
        assertEquals(0.75, speed.getValue());
        ScaleUtils.setMultiplier(speed, ScaleUtils.SCALED_MOTION, 2);
        assertEquals(0.75, speed.getValue());
        ScaleUtils.setMultiplier(speed, ScaleUtils.SCALED_MOTION, 0.5);
        assertEquals(0.1875, speed.getValue());
        ScaleUtils.setMultiplier(speed, ScaleUtils.SCALED_MOTION, 1);
        assertNull(speed.getModifier(ScaleUtils.SCALED_MOTION));
        assertNotNull(speed.getModifier(other));
        assertEquals(0.25, speed.getBaseValue());
        assertEquals(0.375, speed.getValue());
        assertDoesNotThrow(() -> ScaleUtils.setMultiplier(null, ScaleUtils.SCALED_MOTION, 2));
    }
}
