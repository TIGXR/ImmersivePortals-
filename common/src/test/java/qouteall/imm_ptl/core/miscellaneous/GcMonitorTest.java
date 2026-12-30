package qouteall.imm_ptl.core.miscellaneous;

import org.junit.jupiter.api.Test;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class GcMonitorTest {
    private static final long TICK = 50_000_000L;

    private static final class Collector {
        long count;
        int reads;
        boolean valid = true;
        final GarbageCollectorMXBean bean = (GarbageCollectorMXBean) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[]{GarbageCollectorMXBean.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getCollectionCount" -> {
                    reads++;
                    yield count;
                }
                case "isValid" -> valid;
                default -> throw new AssertionError(method);
            }
        );
    }

    @Test
    void highFrameRatesDoNotRepeatCounterReadsOrWarnings() {
        var young = new Collector();
        var old = new Collector();
        var lookups = new AtomicInteger();
        var sampler = new GcMonitor.CollectionSampler(() -> {
            lookups.incrementAndGet();
            return List.of(young.bean, old.bean);
        });
        assertFalse(sampler.poll(0));
        young.count++;
        old.count += 3;
        assertFalse(sampler.poll(TICK - 1));
        assertEquals(1, young.reads);
        assertTrue(sampler.poll(TICK));
        assertFalse(sampler.poll(TICK * 2));
        assertEquals(3, old.reads);
        assertEquals(1, lookups.get());
    }

    @Test
    void invalidCollectorsAreReplacedWithoutReportingASpuriousCollection() {
        var unsupported = new Collector();
        unsupported.count = -1;
        var replacement = new Collector();
        replacement.count = 174;
        var sampler = new GcMonitor.CollectionSampler(() ->
            List.of(unsupported.valid ? unsupported.bean : replacement.bean)
        );
        assertFalse(sampler.poll(-TICK));
        assertFalse(sampler.poll(0));
        unsupported.valid = false;
        assertFalse(sampler.poll(TICK));
        assertFalse(sampler.poll(TICK * 2));
        replacement.count++;
        assertTrue(sampler.poll(TICK * 3));
    }
}
