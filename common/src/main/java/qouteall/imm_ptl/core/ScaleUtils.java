package qouteall.imm_ptl.core;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;

@SuppressWarnings({"resource", "JavadocReference", "DanglingJavadoc"})
public class ScaleUtils {
    
    /**
     * It's the id of attribute modifier of scale.
     */
    public static final Identifier IPORTAL_SCALING =
        Identifier.fromNamespaceAndPath("iportal", "scaling");
    static final Identifier SCALED_MOTION =
        Identifier.fromNamespaceAndPath("iportal", "scaled_motion");
    
    public static void onClientPlayerTeleported(Portal portal) {
        if (portal.hasScaling() && portal.isTeleportChangesScale()) {
            ClientOnly.onClientPlayerTeleported(portal);
        }
    }

    private static final class ClientOnly {
        private static void onClientPlayerTeleported(Portal portal) {
            net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
            
            net.minecraft.client.player.LocalPlayer player = client.player;
            
            Validate.notNull(player, "Player is null");
            
            double oldScale = getScale(player);
            doScalingForEntity(player, portal);
            double cameraRatio = oldScale > 0 ? getScale(player) / oldScale : 1.0;
            
            qouteall.imm_ptl.core.ducks.IECamera camera =
                (qouteall.imm_ptl.core.ducks.IECamera) client.gameRenderer.mainCamera();
            camera.ip_setCameraY(
                ((float) (camera.ip_getCameraY() * cameraRatio)),
                ((float) (camera.ip_getLastCameraY() * cameraRatio))
            );
        }
    }
    
    public static void onServerEntityTeleported(Entity entity, Portal portal) {
        if (!portal.hasScaling() || !portal.isTeleportChangesScale()) {
            return;
        }
        doScalingForEntity(entity, portal);
        Entity vehicle = entity.getVehicle();
        if (vehicle != null) {
            // A mounted player is transferred separately together with its mount.
            doScalingForEntity(vehicle, portal);
        }
        else {
            // A regular entity transfer moves the whole passenger tree in one operation.
            scalePassengers(entity, portal);
        }
    }

    private static void scalePassengers(Entity vehicle, Portal portal) {
        for (Entity rider : vehicle.getPassengers()) {
            doScalingForEntity(rider, portal);
            vehicle.positionRider(rider);
            scalePassengers(rider, portal);
        }
    }
    
    public static @Nullable AttributeInstance getScaleAttr(Entity entity) {
        if (entity instanceof LivingEntity livingEntity) {
            return livingEntity.getAttributes().getInstance(Attributes.SCALE);
        }
        return null;
    }
    
    public static double getScale(Entity entity) {
        if (entity instanceof LivingEntity livingEntity) {
            return livingEntity.getScale();
        }
        return 1.0;
    }
    
    public static double getBaseScale(Entity entity) {
        AttributeInstance scaleAttr = getScaleAttr(entity);
        if (scaleAttr != null) {
            return scaleAttr.getBaseValue();
        }
        return 1.0;
    }
    
    public static double getIPortalScaling(Entity entity) {
        AttributeInstance scaleAttr = getScaleAttr(entity);
        if (scaleAttr == null) {
            return 1;
        }
        
        AttributeModifier modifier = scaleAttr.getModifier(IPORTAL_SCALING);
        if (modifier == null) {
            return 1;
        }
        
        /**
         * {@link AttributeInstance#calculateValue()}
         */
        return modifier.amount() + 1.0;
    }
    
    public static void setIPortalScaling(Entity entity, double newScale) {
        AttributeInstance scaleAttr = getScaleAttr(entity);
        if (scaleAttr == null || !(entity instanceof LivingEntity living)) {
            return;
        }

        double previous = motionScale(getIPortalScaling(entity));
        newScale = normalizedScale(newScale);
        setMultiplier(scaleAttr, IPORTAL_SCALING, newScale);

        double factor = motionScale(newScale);
        setMotionModifiers(living.getAttributes(), factor);
        // Express the part of a fall already travelled in the new body's units.
        entity.fallDistance *= factor / previous;
        entity.refreshDimensions();
    }

    /**
     * Old saves have only the IPC scale modifier. Reconcile its movement attributes once
     * on load, without instantiating attributes on every unscaled mob or changing fall distance.
     */
    public static void restoreScaledMotion(AttributeMap attributes) {
        if (!attributes.hasModifier(Attributes.SCALE, IPORTAL_SCALING)) {
            return;
        }
        double savedScale = 1.0 + attributes.getModifierValue(Attributes.SCALE, IPORTAL_SCALING);
        setMotionModifiers(attributes, motionScale(savedScale));
    }

    // Keep IPC's contributions independent of equipment, potion effects and other mods.
    // The modifiers persist with SCALE. An inverse crossing removes only our entries.
    static void setMotionModifiers(AttributeMap attributes, double factor) {
        setMultiplier(attributes.getInstance(Attributes.MOVEMENT_SPEED), SCALED_MOTION, factor);
        setMultiplier(attributes.getInstance(Attributes.STEP_HEIGHT), SCALED_MOTION, factor);
        // Jump height is approximately proportional to impulse squared at fixed gravity.
        setMultiplier(attributes.getInstance(Attributes.JUMP_STRENGTH), SCALED_MOTION, Math.sqrt(factor));
        setMultiplier(attributes.getInstance(Attributes.SAFE_FALL_DISTANCE), SCALED_MOTION, factor);
        setMultiplier(attributes.getInstance(Attributes.FALL_DAMAGE_MULTIPLIER), SCALED_MOTION, 1 / factor);
    }

    static void setMultiplier(@Nullable AttributeInstance attribute, Identifier id, double factor) {
        if (attribute == null) {
            return;
        }
        AttributeModifier existing = attribute.getModifier(id);
        if (factor == 1.0) {
            if (existing != null) {
                attribute.removeModifier(id);
            }
            return;
        }
        if (existing != null && existing.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
            && existing.amount() == factor - 1.0) {
            return;
        }
        attribute.addOrReplacePermanentModifier(new AttributeModifier(
            id, factor - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
        ));
    }

    // Keep the original IPC scale for the return trip even if vanilla capped the body size.
    static double motionScale(double scale) {
        return Math.clamp(normalizedScale(scale), 1.0 / 16, 16.0);
    }

    static double normalizedScale(double scale) {
        return !Double.isFinite(scale) || scale <= 0 || Math.abs(scale - 1.0) < 0.0001 ? 1.0 : scale;
    }

    public static void setBaseScale(Entity entity, double scale) {
        AttributeInstance scaleAttr = getScaleAttr(entity);
        if (scaleAttr != null) {
            scaleAttr.setBaseValue(scale);
            
            // it updates cached eyeHeight field, which is important in feet pos calculation
            entity.refreshDimensions();
        }
    }
    
    public static double computeThirdPersonScale(Entity entity) {
        return getScale(entity);
    }
    
    public static double computeBlockReachScale(Entity entity) {
        return getScale(entity);
    }
    
    public static double computeMotionScale(Entity entity) {
        return getScale(entity);
    }
    
    private static void doScalingForEntity(Entity entity, Portal portal) {
        if (!(entity instanceof LivingEntity)) {
            return;
        }
        Vec3 eyePos = McHelper.getEyePos(entity);
        Vec3 lastTickEyePos = McHelper.getLastTickEyePos(entity);
        double newScale = getIPortalScaling(entity) * portal.getScaling();
        if (!entity.level().isClientSide() && isScaleIllegal(newScale)) {
            newScale = 1;
            if (entity instanceof net.minecraft.world.entity.player.Player player) {
                player.sendSystemMessage(Component.literal("Scale out of range"));
            }
        }
        setIPortalScaling(entity, newScale);
        McHelper.setEyePos(entity, eyePos, lastTickEyePos);
        McHelper.updateBoundingBox(entity);
    }

    private static boolean isScaleIllegal(double scale) {
        return !Double.isFinite(scale) || scale > IPGlobal.scaleLimit || scale < 1.0 / (IPGlobal.scaleLimit * 2);
    }
}
