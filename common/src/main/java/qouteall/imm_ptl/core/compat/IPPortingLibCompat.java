package qouteall.imm_ptl.core.compat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import qouteall.imm_ptl.core.ducks.IEFrameBuffer;
import qouteall.q_misc_util.Helper;

import java.lang.reflect.Field;

public class IPPortingLibCompat {
    
    public static boolean isPortingLibPresent = false;
    
    private static Field f_port_lib$stencilEnabled;
    
    public static void init() {
        if (IPPlatform.get().isModLoaded("porting_lib")) {
            Helper.log("Porting Lib is present");
            isPortingLibPresent = true;
            
            if (!IPPlatform.get().isDedicatedServer()) {
                f_port_lib$stencilEnabled = Helper.noError(
                    () -> RenderTarget.class.getDeclaredField("port_lib$stencilEnabled")
                );
                f_port_lib$stencilEnabled.setAccessible(true);
            }
        }
    }
    
    public static boolean getIsStencilEnabled(RenderTarget renderTarget) {
        if (isPortingLibPresent) {
            return Helper.noError(
                () -> (Boolean) f_port_lib$stencilEnabled.get(renderTarget)
            );
        }
        else {
            return ((IEFrameBuffer) renderTarget).ip_getIsStencilBufferEnabled();
        }
    }
    
    public static void setIsStencilEnabled(RenderTarget renderTarget, boolean cond) {
    }
}
