package qouteall.imm_ptl.core.miscellaneous;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.Visibility;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class EntitySectionTraversalTest {
    private final LongAVLTreeSet ids = new LongAVLTreeSet();
    private final Long2ObjectOpenHashMap<EntitySection<EntityAccess>> sections = new Long2ObjectOpenHashMap<>();

    private EntitySection<EntityAccess> add(int x, int y, int z, Visibility status) {
        long id = SectionPos.asLong(x, y, z);
        var section = new EntitySection<>(EntityAccess.class, status);
        sections.put(id, section);
        ids.add(id);
        return section;
    }

    @Test
    void inclusiveBoundsAndEncounterOrderAcrossNegativeAndEmptyColumns() {
        add(-4, 0, 0, Visibility.TRACKED);
        var first = add(-3, 0, 0, Visibility.TRACKED);
        var second = add(-3, -1, -1, Visibility.TICKING);
        add(-2, 0, 0, Visibility.HIDDEN);
        add(-1, -2, 0, Visibility.TRACKED);
        ids.add(SectionPos.asLong(0, 0, 0));
        add(0, 0, 2, Visibility.TRACKED);
        var third = add(3, 1, 1, Visibility.TRACKED);
        var last = add(3, -1, -1, Visibility.TICKING);
        add(4, 0, 0, Visibility.TRACKED);

        var visited = new ArrayList<EntitySection<EntityAccess>>();
        assertNull(EntitySectionTraversal.visit(ids, sections, -3, 3, -1, 1, -1, 1, section -> {
            visited.add(section);
            return null;
        }));
        assertEquals(List.of(first, second, third, last), visited);
    }

    @Test
    void stopsAtFirstResultAndIncludesLargestPackedKey() {
        assertNull(EntitySectionTraversal.visit(ids, sections, 1, 1, 0, 0, 0, 0, section -> section));
        int x = SectionPos.x(Long.MAX_VALUE);
        var last = add(x, -1, -1, Visibility.TRACKED);
        assertSame(last, EntitySectionTraversal.visit(ids, sections, x, x, -1, 0, -1, 0, section -> section));
        assertSame(last, EntitySectionTraversal.visit(ids, sections, x, x + 1, -1, 0, -1, 0, section -> section));
        assertNull(EntitySectionTraversal.visit(ids, sections, x + 1, x + 2, -1, 0, -1, 0, section -> section));
        var first = add(x - 1, 0, 0, Visibility.TRACKED);
        var count = new AtomicInteger();
        assertSame(first, EntitySectionTraversal.visit(ids, sections, x - 1, x, -1, 0, -1, 0, section -> {
            count.incrementAndGet();
            return section;
        }));
        assertEquals(1, count.get());
    }
}
