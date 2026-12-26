package qouteall.imm_ptl.core.miscellaneous;

import org.junit.jupiter.api.Test;
import qouteall.imm_ptl.core.chunk_loading.PerformanceLevel;

import java.util.Deque;
import static org.junit.jupiter.api.Assertions.*;

class ClientPerformanceMonitorTest {
    @Test
    void disconnectClearsSamplesAndRestoresInitialPerformance() throws ReflectiveOperationException {
        var type = ClientPerformanceMonitor.class;
        var samples = type.getDeclaredField("records");
        samples.setAccessible(true);
        @SuppressWarnings("unchecked")
        var history = (Deque<ClientPerformanceMonitor.Record>) samples.get(null);
        history.add(new ClientPerformanceMonitor.Record(5, 60));
        ClientPerformanceMonitor.level = PerformanceLevel.bad;
        ClientPerformanceMonitor.reset();
        ClientPerformanceMonitor.reset();
        assertTrue(history.isEmpty());
        assertEquals(PerformanceLevel.medium, ClientPerformanceMonitor.level);
        assertEquals(60, ClientPerformanceMonitor.getAverageFps());
        assertEquals(60, ClientPerformanceMonitor.getMinimumFps());
        assertEquals(1000, ClientPerformanceMonitor.getAverageFreeMemoryMB());
    }
}
