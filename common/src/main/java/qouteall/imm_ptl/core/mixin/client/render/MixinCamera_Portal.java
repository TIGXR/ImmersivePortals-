package qouteall.imm_ptl.core.mixin.client.render;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.ducks.IECamera;
import qouteall.imm_ptl.core.ducks.IEPortalCamera;
import qouteall.imm_ptl.core.render.TransformationManager;

// Priority 500 ensures HEAD injects (especially getViewRotationMatrix during portal views)
// execute before default-priority (1000) VR camera mixins such as Vivecraft's vivecraft$vrModelView.
@Mixin(value = Camera.class, priority = 500)
public abstract class MixinCamera_Portal implements IEPortalCamera, IECamera {
    @Shadow
    private @Nullable Level level;
    @Shadow
    private Vec3 position;
    @Shadow
    @Final
    private BlockPos.MutableBlockPos blockPosition;
    @Shadow
    @Final
    private Vector3f forwards;
    @Shadow
    @Final
    private Vector3f up;
    @Shadow
    @Final
    private Vector3f left;
    @Shadow
    private float eyeHeight;
    @Shadow
    private float eyeHeightOld;
    @Shadow
    private float xRot;
    @Shadow
    private float yRot;
    @Shadow
    @Final
    private Quaternionf rotation;
    @Shadow
    @Final
    private Projection projection;
    @Shadow
    private Frustum cullFrustum;
    @Shadow
    @Final
    private Matrix4f cachedViewRotMatrix;
    @Shadow
    private int matrixPropertiesDirty;
    @Shadow
    private float fov;
    @Shadow
    private float depthFar;
    @Shadow
    @Final
    private Minecraft minecraft;
    // the probe caches the environment (fog, sky colour, ...) of the level the camera is in
    @Shadow
    @Mutable
    @Final
    private EnvironmentAttributeProbe attributeProbe;
    // a stack: portal views can be nested (a portal seen through a portal)
    @Unique
    private final java.util.ArrayDeque<qouteall.imm_ptl.core.render.portalview.CameraOverrideState> ip_overrideStack =
        new java.util.ArrayDeque<>();
    // parallel stack holding the active portal view's full viewB rotation matrix so getViewRotationMatrix
    // returns the portal's virtual view orientation even when a VR mod intercepts getViewRotationMatrix at HEAD
    @Unique
    private final java.util.ArrayDeque<Matrix4f> ip_overrideViewRotationStack =
        new java.util.ArrayDeque<>();

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    public abstract void setEntity(@Nullable Entity entity);

    // Scaled teleports must rescale both endpoints of Camera's eye-height interpolation.
    @Override
    public float ip_getCameraY() {
        return eyeHeight;
    }

    @Override
    public float ip_getLastCameraY() {
        return eyeHeightOld;
    }

    @Override
    public void ip_setCameraY(float cameraY, float lastCameraY) {
        eyeHeight = cameraY;
        eyeHeightOld = lastCameraY;
    }

    @Override
    public void portal_setPos(Vec3 pos) {
        setPosition(pos);
    }

    @Override
    public void ip_resetState(Vec3 pos, ClientLevel currWorld) {
        level = currWorld;
        setPosition(pos);
    }

    @Override
    public void portal_setFocusedEntity(Entity entity) {
        setEntity(entity);
    }

    @Override
    public void ip_beginPortalOverride(
        ClientLevel newLevel,
        Vec3 pos,
        Quaternionf newRotation,
        Frustum newFrustum,
        @org.jetbrains.annotations.Nullable Matrix4f viewRotationMatrix
    ) {
        qouteall.imm_ptl.core.render.portalview.CameraOverrideState saved =
            new qouteall.imm_ptl.core.render.portalview.CameraOverrideState();
        saved.level = level;
        saved.position = position;
        saved.blockPos = blockPosition.immutable();
        saved.forwards.set(forwards);
        saved.up.set(up);
        saved.left.set(left);
        saved.xRot = xRot;
        saved.yRot = yRot;
        saved.rotation.set(rotation);
        saved.frustum = cullFrustum;
        saved.probe = attributeProbe;

        Matrix4f activeViewRotation = viewRotationMatrix != null
            ? new Matrix4f(viewRotationMatrix)
            : new Matrix4f().rotation(new Quaternionf(newRotation).conjugate());

        EnvironmentAttributeProbe newProbe = new EnvironmentAttributeProbe();
        // A modded environment attribute can throw. Do not publish half an override
        // or leave a stale eye rotation on the stack if sampling fails.
        newProbe.tick(newLevel, pos);
        ip_overrideStack.push(saved);
        ip_overrideViewRotationStack.push(activeViewRotation);
        attributeProbe = newProbe;

        level = newLevel;
        position = pos;
        blockPosition.set(pos.x, pos.y, pos.z);
        rotation.set(newRotation);
        new Vector3f(0, 0, -1).rotate(rotation, forwards);
        new Vector3f(0, 1, 0).rotate(rotation, up);
        new Vector3f(-1, 0, 0).rotate(rotation, left);
        // approximate euler angles, only used for things like chunk visibility update thresholds and billboards
        xRot = (float) java.lang.Math.toDegrees(java.lang.Math.asin(java.lang.Math.clamp(-forwards.y, -1.0f, 1.0f)));
        yRot = (float) java.lang.Math.toDegrees(java.lang.Math.atan2(-forwards.x, forwards.z));
        cullFrustum = newFrustum;
        matrixPropertiesDirty |= 3;
    }

    @Shadow
    public abstract Matrix4f getViewRotationMatrix(Matrix4f dest);

    @Override
    public Matrix4f ip_createProjectionMatrixForCulling() {
        if (TransformationManager.isIsometricView) {
            return TransformationManager.getIsometricCullingProjection();
        }
        Matrix4f currentProj = this.projection.getMatrix(new Matrix4f());
        if (Math.abs(currentProj.m20()) > 1.0e-4f || Math.abs(currentProj.m21()) > 1.0e-4f) {
            return currentProj;
        }
        float fovForCulling = Math.max(this.fov, (float) this.minecraft.options.fov().get().intValue());
        int width = Math.max(1, this.minecraft.getWindow().getWidth());
        int height = Math.max(1, this.minecraft.getWindow().getHeight());
        return new Matrix4f().perspective(
            fovForCulling * ((float) Math.PI / 180.0F),
            (float) width / (float) height,
            Camera.PROJECTION_Z_NEAR,
            this.depthFar,
            false
        );
    }

    @Inject(method = "getViewRotationMatrix", at = @At("HEAD"), cancellable = true, order = 500)
    private void ip_overrideViewRotationMatrix(Matrix4f dest, CallbackInfoReturnable<Matrix4f> cir) {
        Matrix4f activeViewRotation = ip_overrideViewRotationStack.peek();
        if (activeViewRotation != null) {
            cir.setReturnValue(dest.set(activeViewRotation));
        }
    }

    @Inject(method = "createCullFrustum", at = @At("HEAD"), cancellable = true)
    private void ip_useIsometricCullingFrustum(CallbackInfoReturnable<Frustum> cir) {
        if (TransformationManager.isIsometricView) {
            Matrix4f viewRot = this.getViewRotationMatrix(this.cachedViewRotMatrix);
            Frustum frustum = new Frustum(viewRot, TransformationManager.getIsometricCullingProjection());
            frustum.prepare(this.position.x, this.position.y, this.position.z);
            cir.setReturnValue(frustum);
        }
    }

    @Inject(method = "getViewRotationProjectionMatrix", at = @At("HEAD"), cancellable = true)
    private void ip_useIsometricViewRotationProjection(Matrix4f dest, CallbackInfoReturnable<Matrix4f> cir) {
        if (TransformationManager.isIsometricView) {
            Matrix4f viewRot = this.getViewRotationMatrix(new Matrix4f());
            cir.setReturnValue(dest.set(TransformationManager.getIsometricProjection()).mul(viewRot));
        }
    }

    @Override
    public void ip_endPortalOverride() {
        ip_overrideViewRotationStack.poll();
        qouteall.imm_ptl.core.render.portalview.CameraOverrideState saved = ip_overrideStack.poll();
        if (saved == null) {
            return;
        }

        attributeProbe = saved.probe;
        level = saved.level;
        position = saved.position;
        blockPosition.set(saved.blockPos);
        forwards.set(saved.forwards);
        up.set(saved.up);
        left.set(saved.left);
        xRot = saved.xRot;
        yRot = saved.yRot;
        rotation.set(saved.rotation);
        cullFrustum = saved.frustum;
        matrixPropertiesDirty |= 3;
    }
}
