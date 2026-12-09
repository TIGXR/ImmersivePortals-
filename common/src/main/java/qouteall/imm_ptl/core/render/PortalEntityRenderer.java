package qouteall.imm_ptl.core.render;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import qouteall.imm_ptl.core.portal.Portal;

// TODO(port): portal rendering is deferred to the renderer redesign.
// 26.x draws entities through the extract/submit render-state pipeline,
// and the whole portal render pass has to be rebuilt on top of it.
public class PortalEntityRenderer extends EntityRenderer<Portal, EntityRenderState> {
    
    public PortalEntityRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    /**
     * Allocates a fresh, distinct provider instance per call.
     * Minecraft 26.4 registers entity renderers in a MappedRegistry whose
     * IdentityHashMap rejects registering the same cached non-capturing lambda
     * across multiple portal EntityTypes.
     */
    public static EntityRendererProvider<Portal> createProvider() {
        return new EntityRendererProvider<>() {
            @Override
            public EntityRenderer<Portal, EntityRenderState> create(Context context) {
                return new PortalEntityRenderer(context);
            }
        };
    }
    
    @Override
    public EntityRenderState createRenderState() {
        return new EntityRenderState();
    }
}
