package qouteall.imm_ptl.core.mixin.client.sound;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.miscellaneous.IPVanillaCopy;
import qouteall.imm_ptl.core.teleportation.CrossPortalSound;

@Mixin(ClientLevel.class)
public class MixinClientLevel_Sound {
    
    @Shadow
    @Final
    private Minecraft minecraft;
    
    @IPVanillaCopy
    @Inject(
        method = "playSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZJ)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void onPlaySound(
        double x,
        double y,
        double z,
        SoundEvent soundEvent,
        SoundSource soundSource,
        float volume,
        float pitch,
        boolean distanceDelay,
        long seed,
        CallbackInfo ci
    ) {
        if (!IPGlobal.enableCrossPortalSound) {
            return;
        }
        
        ClientLevel this_ = (ClientLevel) (Object) this;
        Vec3 soundPos = new Vec3(x, y, z);
        
        if (portal_tryHandleCrossPortalSound(
            this_, soundEvent, soundSource, soundPos, volume, pitch, distanceDelay, seed
        )) {
            ci.cancel();
        }
    }
    
    @Inject(
        method = "playBreakingSound(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void onPlayBreakingSound(
        BlockPos pos,
        BlockState state,
        CallbackInfo ci
    ) {
        if (!IPGlobal.enableCrossPortalSound || pos == null || state == null) {
            return;
        }
        
        ClientLevel this_ = (ClientLevel) (Object) this;
        Vec3 soundPos = Vec3.atCenterOf(pos);
        
        if (!portal_isPosNearPlayer(soundPos)) {
            BlockSoundSet blockSoundSet = state.getSounds(this_);
            Holder<SoundEvent> hitSoundHolder = blockSoundSet.hitSound().orElse(null);
            if (hitSoundHolder != null && portal_tryHandleCrossPortalSound(
                this_,
                hitSoundHolder.value(),
                SoundSource.BLOCKS,
                soundPos,
                (blockSoundSet.volume() + 1.0F) / 8.0F,
                blockSoundSet.pitch() * 0.5F,
                false,
                this_.getRandom().nextLong()
            )) {
                ci.cancel();
            }
        }
    }
    
    @Inject(
        method = "playLocalSound(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void onPlayLocalSoundEntity(
        Entity entity,
        SoundEvent soundEvent,
        SoundSource soundSource,
        float volume,
        float pitch,
        CallbackInfo ci
    ) {
        if (!IPGlobal.enableCrossPortalSound || entity == null) {
            return;
        }
        
        ClientLevel this_ = (ClientLevel) (Object) this;
        Vec3 soundPos = entity.position();
        
        if (portal_tryHandleCrossPortalSound(
            this_, soundEvent, soundSource, soundPos, volume, pitch, false, this_.getRandom().nextLong()
        )) {
            ci.cancel();
        }
    }
    
    @Inject(
        method = "playSeededSound(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void onPlaySeededSoundEntity(
        @Nullable Entity except,
        Entity entity,
        Holder<SoundEvent> soundEvent,
        SoundSource soundSource,
        float volume,
        float pitch,
        long seed,
        CallbackInfo ci
    ) {
        if (!IPGlobal.enableCrossPortalSound || except != minecraft.player || entity == null || soundEvent == null) {
            return;
        }
        
        ClientLevel this_ = (ClientLevel) (Object) this;
        Vec3 soundPos = entity.position();
        
        if (portal_tryHandleCrossPortalSound(
            this_, soundEvent.value(), soundSource, soundPos, volume, pitch, false, seed
        )) {
            ci.cancel();
        }
    }
    
    private boolean portal_tryHandleCrossPortalSound(
        ClientLevel level,
        SoundEvent soundEvent,
        SoundSource soundSource,
        Vec3 soundPos,
        float volume,
        float pitch,
        boolean distanceDelay,
        long seed
    ) {
        if (!portal_isPosNearPlayer(soundPos)) {
            SimpleSoundInstance crossPortalSound = CrossPortalSound.createCrossPortalSound(
                level, soundEvent, soundSource, soundPos, volume, pitch, seed
            );
            if (crossPortalSound != null) {
                portal_playSound(crossPortalSound, distanceDelay);
                return true;
            }
            else if (!CrossPortalSound.isPlayerWorld(level)) {
                // do not play remote sound when no portal can transfer the sound
                return true;
            }
        }
        return false;
    }
    
    private void portal_playSound(SimpleSoundInstance sound, boolean distanceDelay) {
        double d = minecraft.gameRenderer.mainCamera().position().distanceToSqr(sound.getX(), sound.getY(), sound.getZ());
        if (distanceDelay && d > 100.0D) {
            double e = Math.sqrt(d) / 40.0D;
            minecraft.getSoundManager().playDelayed(sound, (int) (e * 20.0D));
        }
        else {
            minecraft.getSoundManager().play(sound);
        }
    }
    
    private boolean portal_isPosNearPlayer(Vec3 pos) {
        ClientLevel this_ = (ClientLevel) (Object) this;
        
        LocalPlayer player = minecraft.player;
        
        if (player == null) {
            return false;
        }
        
        if (this_ != player.level()) {
            return false;
        }
        
        return pos.distanceToSqr(player.position()) < 64 * 64;
    }
    
}
