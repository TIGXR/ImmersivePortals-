package qouteall.imm_ptl.core.chunk_loading;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class PendingChunkOrderTest {
    private static ImmPtlChunkTracking.PlayerWatchRecord watch(long id, int distance) {
        return new ImmPtlChunkTracking.PlayerWatchRecord(null, null, id, 0, distance, false, false);
    }

    @Test
    void overlapAndApproachingPortalsKeepOnlyOneEntryAtTheCurrentDistance() {
        var info = new PlayerChunkLoading(false);
        var a = watch(1, 10);
        var b = watch(2, 10);
        info.markPendingLoading(a);
        info.markPendingLoading(b);
        info.markPendingLoading(a);
        assertEquals(2, info.distanceToPendingChunks.get(10).size());
        info.updateDistance(a, 1);
        assertSame(a, info.distanceToPendingChunks.get(1).get(0));
        assertSame(b, info.distanceToPendingChunks.get(10).get(0));
        assertEquals(0, b.pendingIndex);
        info.removePending(b);
        b.isLoadedToPlayer = true;
        info.updateDistance(b, 1);
        assertEquals(-1, b.pendingIndex);
        info.removePending(a);
        a.isValid = false;
        info.markPendingLoading(a);
        assertEquals(-1, a.pendingIndex);
        assertTrue(info.distanceToPendingChunks.get(10).isEmpty());
        assertTrue(info.distanceToPendingChunks.get(1).isEmpty());
    }

    @Test
    void repeatedReprioritizationAndRemovalKeepAllSlotsConsistent() {
        var info = new PlayerChunkLoading(false);
        var records = new ImmPtlChunkTracking.PlayerWatchRecord[128];
        Random random = new Random(514);
        for (int i = 0; i < records.length; i++) {
            records[i] = watch(i, random.nextInt(17));
            info.markPendingLoading(records[i]);
        }
        for (int i = 0; i < 4096; i++) {
            var record = records[random.nextInt(records.length)];
            if (random.nextBoolean()) {
                info.removePending(record);
                info.markPendingLoading(record);
            }
            info.updateDistance(record, random.nextInt(17));
            assertSame(record, info.distanceToPendingChunks.get(record.distanceToSource).get(record.pendingIndex));
        }
        for (var record : records) {
            assertSame(record, info.distanceToPendingChunks.get(record.distanceToSource).get(record.pendingIndex));
            info.removePending(record);
        }
        assertTrue(info.distanceToPendingChunks.stream().allMatch(b -> b == null || b.isEmpty()));
    }
}
