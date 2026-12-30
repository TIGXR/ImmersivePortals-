package qouteall.imm_ptl.core.miscellaneous;

import com.mojang.logging.LogUtils;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.IPMcHelper;
import qouteall.imm_ptl.core.commands.PortalDebugCommands;
import qouteall.imm_ptl.core.platform_specific.IPConfig;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.my_util.CountDownInt;
import qouteall.q_misc_util.my_util.MyTaskList;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.function.Supplier;

// Java does not provide a program-accessible interface to tell GC pause time.
// (There are GC logs, but not accessible from within program)
// so I can only roughly measure it.
public class GcMonitor {
    private static boolean memoryNotEnough = false;
    
    private static final long LONG_PAUSE_NANOS = Runtime.getRuntime().maxMemory() < 2049L * 1024 * 1024
        ? 100_000_000L : 300_000_000L;
    private static final CollectionSampler COLLECTIONS = new CollectionSampler(ManagementFactory::getGarbageCollectorMXBeans);

    private static final Logger LOGGER = LogUtils.getLogger();
    
    private static final CountDownInt MESSAGE_LIMIT = new CountDownInt(3);
    private static final CountDownInt LOG_LIMIT = new CountDownInt(3);
    
    private static long lastUpdateTime = 0;
    private static long lastLongPauseTime = 0;
    
    public static void initClient() {
        ClientOnly.initClient();
    }
    
    public static void initCommon() {
        IPPlatform.get().registerEndServerTick((server) -> {
            if (server.isDedicatedServer()) {
                update();
            }
        });
    }
    
    private static void update() {
        // Keep measuring frame gaps every frame. Reading management counters
        // only once per tick is sufficient for the two-second warning window.
        long now = System.nanoTime();
        if (now - lastUpdateTime > LONG_PAUSE_NANOS) {
            lastLongPauseTime = now;
        }
        lastUpdateTime = now;
        if (COLLECTIONS.poll(now)) check();
    }

    static final class CollectionSampler {
        private final Supplier<List<GarbageCollectorMXBean>> lookup;
        private GarbageCollectorMXBean[] collectors;
        private long[] counts;
        private long lastPoll;

        CollectionSampler(Supplier<List<GarbageCollectorMXBean>> lookup) {
            this.lookup = lookup;
        }

        boolean poll(long now) {
            if (collectors != null && now - lastPoll < 50_000_000L) return false;
            lastPoll = now;
            if (collectors == null) {
                collectors = lookup.get().toArray(GarbageCollectorMXBean[]::new);
                counts = new long[collectors.length];
                for (int i = 0; i < collectors.length; i++) {
                    counts[i] = collectors[i].getCollectionCount();
                }
                return false;
            }
            boolean collected = false;
            for (int i = 0; i < collectors.length; i++) {
                if (!collectors[i].isValid()) {
                    collectors = null;
                    counts = null;
                    return collected;
                }
                long current = collectors[i].getCollectionCount();
                if (counts[i] >= 0 && current > counts[i]) collected = true;
                counts[i] = current;
            }
            return collected;
        }
    }

    private static void check() {
        long maxMemory = Runtime.getRuntime().maxMemory();
        long totalMemory = Runtime.getRuntime().totalMemory();
        long freeMemory = Runtime.getRuntime().freeMemory();
        long usedMemory = totalMemory - freeMemory;
        
        double usage = ((double) usedMemory) / maxMemory;
        
        double timeFromLongPause = System.nanoTime() - lastLongPauseTime;
        
        if (PortalDebugCommands.toMiB(maxMemory - usedMemory) < 300 && timeFromLongPause < Helper.secondToNano(2)) {
            if (memoryNotEnough) {
                // show message the second time
                
                if (!O_O.isDedicatedServer()) {
                    ClientOnly.informMemoryNotEnoughClient();
                }
            }
            
            if (LOG_LIMIT.tryDecrement()) {
                // When using ZGC, the memory usage amount is decreased with a delay
                
                LOGGER.warn(String.format(
                    """
                    Memory seems not enough. Try to Shrink loading distance or allocate more memory.
                    Memory: % 2d%% %03d/%03dMB
                    (Note: The memory check may be inaccurate.)
                    """,
                    usedMemory * 100L / maxMemory,
                    PortalDebugCommands.toMiB(usedMemory), PortalDebugCommands.toMiB(maxMemory)
                ));
                
                if (LOG_LIMIT.isZero()) {
                    LOGGER.info("Memory warning logging reached limit.");
                }
            }
            
            memoryNotEnough = true;
        }
        else {
            memoryNotEnough = false;
        }
    }
    
    private static final class ClientOnly {
        private static void initClient() {
            IPGlobal.PRE_GAME_RENDER_EVENT.register(GcMonitor::update);

            long maxMemory = Runtime.getRuntime().maxMemory();
            long maxMemoryMB = PortalDebugCommands.toMiB(maxMemory);
            if (maxMemoryMB <= 2048) {
                IPGlobal.CLIENT_TASK_LIST.addTask(MyTaskList.withDelayCondition(
                    () -> net.minecraft.client.Minecraft.getInstance().level == null,
                    MyTaskList.oneShotTask(() -> {
                        if (IPConfig.getConfig().shouldDisplayWarning("low_max_memory")) {
                            qouteall.imm_ptl.core.CHelper.printChat(
                                Component.translatable("imm_ptl.low_max_memory", maxMemoryMB)
                                    .withStyle(ChatFormatting.RED)
                                    .append(
                                        IPMcHelper.getDisableWarningText("low_max_memory")
                                    )
                            );
                        }
                    })
                ));
            }
        }

        private static void informMemoryNotEnoughClient() {
            net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
            if (client.player != null) {
                if (client.player.tickCount > 40) {
                    if (MESSAGE_LIMIT.tryDecrement()) {
                        qouteall.imm_ptl.core.CHelper.printChat(
                            Component.translatable("imm_ptl.memory_not_enough")
                        );
                    }
                }
            }
        }
    }
    
    public static boolean isMemoryNotEnough() {
        return memoryNotEnough;
    }
}
