package qouteall.imm_ptl.core.chunk_loading;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class ChunkTicketThrottleTest {
    @Test
    void repeatedFlushesDoNotAgeTicketsAndAPendingLoadCannotBlockTheQueueForever() {
        var info = new ImmPtlChunkTickets.ChunkTicketInfo(1, 0);
        var future = new CompletableFuture<Void>();
        info.installedRadius = 2;
        info.startTick = Integer.MAX_VALUE - 50;
        for (int i = 0; i < 500; i++) {
            assertFalse(info.canReleaseSlot(future, info.startTick + 199));
        }
        assertTrue(info.canReleaseSlot(future, info.startTick + 200));
        assertFalse(future.isDone());
        assertEquals(2, info.installedRadius);
    }

    @Test
    void everyTerminalResultReleasesItsSlotImmediately() {
        var info = new ImmPtlChunkTickets.ChunkTicketInfo(1, 0);
        var cancelled = new CompletableFuture<Void>();
        cancelled.cancel(false);
        assertTrue(info.canReleaseSlot(cancelled, 0));
        assertTrue(info.canReleaseSlot(CompletableFuture.completedFuture("loaded"), 0));
        assertTrue(info.canReleaseSlot(CompletableFuture.failedFuture(new IllegalStateException()), 0));
    }
}
