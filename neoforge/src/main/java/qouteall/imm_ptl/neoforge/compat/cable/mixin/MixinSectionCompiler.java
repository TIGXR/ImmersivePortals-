package qouteall.imm_ptl.neoforge.compat.cable.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import org.spongepowered.asm.mixin.Mixin;
import qouteall.imm_ptl.neoforge.compat.cable.LevelFacades;

import java.util.List;

@Mixin(SectionCompiler.class)
abstract class MixinSectionCompiler {
    @WrapMethod(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;"
        + "Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;"
        + "Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;")
    private SectionCompiler.Results ip_compileFacades(
        SectionPos pos, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers,
        List<AddSectionGeometryEvent.AdditionalSectionRenderer> geometry, Operation<SectionCompiler.Results> original
    ) {
        return ((LevelFacades.Holder) region).ip_facades().withContext(
            () -> original.call(pos, region, sorting, buffers, geometry)
        );
    }
}
