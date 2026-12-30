package qouteall.imm_ptl.core.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

/**
 * Clones can request the same structure as the source dimension on another chunk worker.
 * Before 26.4, palettes lazily populate a shared HashMap and jigsaw list without synchronization.
 * Lock only the palette being queried. The call from jigsaws to blocks is reentrant.
 */
@Mixin(StructureTemplate.Palette.class)
public class MixinStructurePalette {
    @WrapMethod(method = "blocks(Lnet/minecraft/world/level/block/Block;)Ljava/util/List;")
    private List<StructureTemplate.StructureBlockInfo> ip_getBlocks(
        Block block, Operation<List<StructureTemplate.StructureBlockInfo>> original
    ) {
        synchronized (this) {
            return original.call(block);
        }
    }

    @WrapMethod(method = "jigsaws")
    private List<StructureTemplate.JigsawBlockInfo> ip_getJigsaws(
        Operation<List<StructureTemplate.JigsawBlockInfo>> original
    ) {
        synchronized (this) {
            return original.call();
        }
    }
}
