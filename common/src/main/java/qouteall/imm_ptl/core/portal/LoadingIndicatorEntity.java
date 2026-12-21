package qouteall.imm_ptl.core.portal;

import net.minecraft.world.level.storage.ValueInput;
import qouteall.q_misc_util.my_util.ValueTagBridge;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import qouteall.q_misc_util.my_util.IntBox;

public class LoadingIndicatorEntity extends Entity {
    public static EntityType<LoadingIndicatorEntity> entityType;
    
    public static EntityType<LoadingIndicatorEntity> initEntityType() {
        if (entityType == null) {
            entityType = EntityType.Builder.of(
                (EntityType.EntityFactory<LoadingIndicatorEntity>) LoadingIndicatorEntity::new,
                MobCategory.MISC
            ).sized(1, 1)
                .fireImmune()
                .clientTrackingRange(6) // 96 blocks
                .updateInterval(20)
                .build(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.ENTITY_TYPE,
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("immersive_portals", "loading_indicator")
                ));
        }
        return entityType;
    }
    
    private static final EntityDataAccessor<Component> TEXT = SynchedEntityData.defineId(
        LoadingIndicatorEntity.class, EntityDataSerializers.COMPONENT
    );
    private static final EntityDataAccessor<BlockPos> BOX_LOW_POS = SynchedEntityData.defineId(
        LoadingIndicatorEntity.class, EntityDataSerializers.BLOCK_POS
    );
    private static final EntityDataAccessor<BlockPos> BOX_HIGH_POS = SynchedEntityData.defineId(
        LoadingIndicatorEntity.class, EntityDataSerializers.BLOCK_POS
    );
    
    public boolean isValid = false;
    
    public LoadingIndicatorEntity(EntityType type, Level world) {
        super(type, world);
    }
    
    @Override
    public void tick() {
        super.tick();
        
        if (level().isClientSide()) {
            tickClient();
        }
        else {
            // remove after quitting server and restarting
            if (!isValid) {
                remove(RemovalReason.KILLED);
            }
        }
    }
    
    private void tickClient() {
        addParticles();
        // no action bar loading text: the portal shows a placeholder texture instead (PortalViewRenderer)
    }
    
    private void addParticles() {
        int num = tickCount < 100 ? 50 : 20;
        
        IntBox box = getBox();
        BlockPos size = box.getSize();
        RandomSource random = level().getRandom();
        
        for (int i = 0; i < num; i++) {
            Vec3 p = new Vec3(
                random.nextDouble(), random.nextDouble(), random.nextDouble()
            ).multiply(Vec3.atLowerCornerOf(size)).add(Vec3.atLowerCornerOf(box.l));
            
            double speedMultiplier = 20;
            
            double vx = speedMultiplier * ((double) random.nextFloat() - 0.5D) * 0.5D;
            double vy = speedMultiplier * ((double) random.nextFloat() - 0.5D) * 0.5D;
            double vz = speedMultiplier * ((double) random.nextFloat() - 0.5D) * 0.5D;
            
            level().addParticle(
                ParticleTypes.PORTAL,
                p.x, p.y, p.z,
                vx, vy, vz
            );
        }
    }
    
    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(TEXT, Component.literal("Loading..."));
        builder.define(BOX_LOW_POS, BlockPos.ZERO);
        builder.define(BOX_HIGH_POS, BlockPos.ZERO);
    }
    
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        return false;
    }
    
    @Override
    protected void readAdditionalSaveData(ValueInput ip_input) {
        CompoundTag tag = ValueTagBridge.toTag(ip_input);
    
    }
    
    @Override
    protected void addAdditionalSaveData(ValueOutput ip_output) {
        CompoundTag ip_tag = new CompoundTag();
        addAdditionalSaveDataTag(ip_tag);
        ValueTagBridge.writeTag(ip_output, ip_tag);
    }
    
    // CompoundTag based implementation kept from the 1.21 code, see ValueTagBridge
    protected void addAdditionalSaveDataTag(CompoundTag tag) {
    
    }
    
    public void inform(Component str) {
        setText(str);
    }
    
    public void setText(Component str) {
        getEntityData().set(TEXT, str);
    }
    
    public Component getText() {
        return getEntityData().get(TEXT);
    }
    
    public void setBox(IntBox box) {
        getEntityData().set(BOX_LOW_POS, box.l);
        getEntityData().set(BOX_HIGH_POS, box.h);
    }
    
    public IntBox getBox() {
        return new IntBox(
            getEntityData().get(BOX_LOW_POS),
            getEntityData().get(BOX_HIGH_POS)
        );
    }
    
    private void showMessageClient() {
        ClientOnly.showMessageClient(getText());
    }

    private static final class ClientOnly {
        private static void showMessageClient(Component text) {
            net.minecraft.client.Minecraft.getInstance().gui.hud.setOverlayMessage(
                text, false
            );
        }
    }
}
