package qouteall.imm_ptl.core;

import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RemotePortalSelectionTest {
    @Test
    void keepsFirstTieAndSkipsUnusableDistances() {
        RemotePortalSelection<String, String> selection = new RemotePortalSelection<>();
        selection.offer("a", "invalid", Double.NaN);
        selection.offer("b", "invalid", Double.POSITIVE_INFINITY);
        assertNull(selection.get("a"));
        assertNull(selection.get("b"));
        selection.offer("a", "distant", 30);
        selection.offer("a", "first", 2);
        selection.offer("a", "tied", 2);
        selection.offer("b", "other", 6);
        selection.offer("b", "invalid", Double.NEGATIVE_INFINITY);
        assertEquals("first", selection.get("a"));
        assertEquals("other", selection.get("b"));
        assertNull(selection.get("unseen"));
    }

    @Test
    void matchesStableSortForMultipleDestinations() {
        record Sample(Object dim, double distance) {}
        Random random = new Random(247);
        List<Object> dims = IntStream.range(0, 8).mapToObj(i -> new Object()).toList();
        List<Sample> samples = IntStream.range(0, 512)
            .mapToObj(i -> new Sample(dims.get(random.nextInt(dims.size())), random.nextInt(32)))
            .toList();
        RemotePortalSelection<Object, Integer> selection = new RemotePortalSelection<>();
        for (int i = 0; i < samples.size(); i++) {
            Sample s = samples.get(i);
            selection.offer(s.dim(), i, s.distance());
        }
        for (Object dim : dims) {
            Integer expected = IntStream.range(0, samples.size()).boxed()
                .filter(i -> samples.get(i).dim() == dim)
                .sorted(Comparator.comparingDouble(i -> samples.get(i).distance()))
                .findFirst().orElseThrow();
            assertEquals(expected, selection.get(dim));
        }
    }
}
