package qouteall.imm_ptl.core.render.portalview;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class NearestViewsTest {
    private record Candidate(int order, double distance) {}

    @Test
    void boundedSelectionMatchesAStableFullSortIncludingEqualDistanceTies() {
        Random random = new Random(26);
        for (int limit : new int[]{0, 1, 2, 8}) {
            for (int count : new int[]{0, 1, 2, 7, 8, 9, 80, 4096}) {
                var all = new ArrayList<Candidate>();
                var nearest = new NearestViews<Candidate>(limit);
                for (int i = 0; i < count; i++) {
                    var candidate = new Candidate(i, random.nextInt(32));
                    nearest.offer(candidate, candidate.distance());
                    all.add(candidate);
                    assertTrue(nearest.views().size() <= limit);
                }
                nearest.offer(new Candidate(-1, Double.NaN), Double.NaN);
                nearest.offer(new Candidate(-1, Double.POSITIVE_INFINITY), Double.POSITIVE_INFINITY);
                all.sort(Comparator.comparingDouble(Candidate::distance));
                assertEquals(all.subList(0, Math.min(count, limit)), nearest.views());
            }
        }
    }
}
