package qouteall.imm_ptl.core.chunk_loading;

import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import net.minecraft.server.MinecraftServer;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.my_util.LimitedLogger;

public class ServerPerformanceMonitor {
    
    private static PerformanceLevel level = PerformanceLevel.good;
    
    private static final LimitedLogger limitedLogger = new LimitedLogger(50);
    
    public static void init() {
        IPPlatform.get().registerEndServerTick(ServerPerformanceMonitor::tick);
        IPGlobal.SERVER_CLEANUP_EVENT.register(server -> {
            level = PerformanceLevel.good;
            lastUpdateTime = 0;
        });
    }
    
    private static long lastUpdateTime = 0;
    
    private static void tick(MinecraftServer server) {
        if (!IPGlobal.enableServerPerformanceAdjustment) {
            level = PerformanceLevel.good;
            lastUpdateTime = 0;
            return;
        }
        
        if (!server.isRunning()) {
            return;
        }
        
        long currTime = System.nanoTime();
        
        // Avoid treating world generation and the first tick as sustained load.
        if (lastUpdateTime == 0) {
            lastUpdateTime = currTime;
            return;
        }
        if (currTime - lastUpdateTime < Helper.secondToNano(20)) {
            return;
        }
        lastUpdateTime = currTime;
        
        PerformanceLevel newLevel = PerformanceLevel.getServerPerformanceLevel(server);
        if (newLevel != level) {
            level = newLevel;
            limitedLogger.log("Server performance level: " + newLevel);
        }
    }
    
    public static PerformanceLevel getLevel() {
        return level;
    }
    
}
