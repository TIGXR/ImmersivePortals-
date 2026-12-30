package qouteall.imm_ptl.core.ducks;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.level.Level;

public interface IEEntityShadow {
    void ip_extractShadow(EntityRenderState state, Minecraft minecraft, Level level);
}
