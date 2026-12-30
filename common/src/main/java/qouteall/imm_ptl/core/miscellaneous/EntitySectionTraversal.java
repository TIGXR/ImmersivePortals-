package qouteall.imm_ptl.core.miscellaneous;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

public final class EntitySectionTraversal {
    private EntitySectionTraversal() {}

    /** Inclusive section coordinates. Stop on the first non-null result. */
    @Nullable
    public static <T extends EntityAccess, R> R visit(
        LongSortedSet ids, Long2ObjectMap<EntitySection<T>> sections,
        int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
        Function<EntitySection<T>, R> function
    ) {
        minX = Math.max(minX, SectionPos.x(Long.MIN_VALUE));
        maxX = Math.min(maxX, SectionPos.x(Long.MAX_VALUE));
        if (ids.isEmpty() || minX > maxX) return null;
        // X occupies the signed high bits. One contiguous range visits the same
        // positions in the same order as a separate sorted subset for each X.
        long first = SectionPos.asLong(minX, 0, 0);
        long last = SectionPos.asLong(maxX, -1, -1);
        LongIterator it = (last == Long.MAX_VALUE ? ids.tailSet(first) : ids.subSet(first, last + 1)).iterator();
        while (it.hasNext()) {
            long id = it.nextLong();
            int y = SectionPos.y(id);
            int z = SectionPos.z(id);
            if (y < minY || y > maxY || z < minZ || z > maxZ) continue;
            EntitySection<T> section = sections.get(id);
            if (section == null || !section.getStatus().isAccessible()) continue;
            R result = function.apply(section);
            if (result != null) return result;
        }
        return null;
    }
}
