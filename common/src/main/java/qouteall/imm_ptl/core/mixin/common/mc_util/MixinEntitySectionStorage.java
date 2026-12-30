package qouteall.imm_ptl.core.mixin.common.mc_util;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import qouteall.imm_ptl.core.ducks.IESectionedEntityCache;
import qouteall.imm_ptl.core.miscellaneous.EntitySectionTraversal;
import qouteall.imm_ptl.core.miscellaneous.IPVanillaCopy;

import java.util.function.Function;

@Mixin(EntitySectionStorage.class)
public class MixinEntitySectionStorage<T extends EntityAccess> implements IESectionedEntityCache<T> {
    
    @Shadow
    @Final
    private LongSortedSet sectionIds;
    
    @Shadow
    @Final
    private Long2ObjectMap<EntitySection<T>> sections;
    
    /**
     * {@link EntitySectionStorage#forEachAccessibleNonEmptySection(AABB, AbortableIterationConsumer)}
     */
    @IPVanillaCopy
    @Nullable
    @Override
    public <R> R ip_traverseSectionInBox(
        int chunkXStart, int chunkXEnd, int chunkYStart, int chunkYEnd,
        int chunkZStart, int chunkZEnd, Function<EntitySection<T>, R> function
    ) {
        return EntitySectionTraversal.visit(
            sectionIds, sections, chunkXStart, chunkXEnd, chunkYStart, chunkYEnd, chunkZStart, chunkZEnd, function
        );
    }
}
