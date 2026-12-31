package qouteall.imm_ptl.core.ducks;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

public interface IECamera {
    // A camera without the IPC mixin can still follow the new eye height on its next tick.
    // Never interrupt the crossing before the client sends its teleport packet.
    static void scaleEyeHeightIfSupported(Object camera, double ratio) {
        if (camera instanceof IECamera access) {
            access.ip_setCameraY(
                (float) (access.ip_getCameraY() * ratio),
                (float) (access.ip_getLastCameraY() * ratio)
            );
        }
    }

    void ip_resetState(Vec3 pos, ClientLevel currWorld);
    
    void portal_setPos(Vec3 pos);
    
    float ip_getCameraY();
    
    float ip_getLastCameraY();
    
    void ip_setCameraY(float cameraY, float lastCameraY);
    
    void portal_setFocusedEntity(Entity arg);
}
