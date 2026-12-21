package qouteall.imm_ptl.core.compat;

import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.McHelper;
import qouteall.q_misc_util.my_util.DQuaternion;

public class GravityChangerInterface {
    public static Invoker invoker = new Invoker();
    
    public static class Invoker {
        public boolean isGravityChangerPresent() {
            return false;
        }
        
        public Vec3 getEyeOffset(Entity entity) {
            return new Vec3(0, entity.getEyeHeight(), 0);
        }
        
        public Direction getGravityDirection(Entity entity) {
            return Direction.DOWN;
        }
        
        public Direction getBaseGravityDirection(Entity entity) {
            return Direction.DOWN;
        }
        
        public void setClientPlayerGravityDirection(Player player, Direction direction) {
            warnGravityChangerNotPresent();
        }
        
        public void setBaseGravityDirectionServer(Entity entity, Direction direction) {
            // nothing
        }
        
        @Nullable
        public DQuaternion getExtraCameraRotation(Direction gravityDirection) {
            return null;
        }
        
        public Vec3 getWorldVelocity(Entity entity) {
            return entity.getDeltaMovement();
        }
        
        public void setWorldVelocity(Entity entity, Vec3 newVelocity) {
            entity.setDeltaMovement(newVelocity);
        }
        
        public Vec3 transformPlayerToWorld(Direction gravity, Vec3 vec3d) {
            return vec3d;
        }
        
        public Vec3 transformWorldToPlayer(Direction gravity, Vec3 vec3d) {
            return vec3d;
        }
        
        public Direction transformDirPlayerToWorld(Direction gravity, Direction direction) {
            return direction;
        }
        
        public Direction transformDirWorldToPlayer(Direction gravity, Direction direction) {
            return direction;
        }
    }
    
    private static boolean warned = false;
    
    private static void warnGravityChangerNotPresent() {
        if (!warned) {
            warned = true;
            CHelper.printChat(Component.translatable("imm_ptl.missing_gravity_changer")
                .append(McHelper.getLinkText("https://modrinth.com/mod/gravity-api-fork"))
            );
        }
    }
    
    public static class OnGravityChangerPresent extends Invoker {
        @Override
        public boolean isGravityChangerPresent() {
            return true;
        }
        
        @Override
        public Vec3 getEyeOffset(Entity entity) {
            return null;
        }
        
        @Override
        public Direction getGravityDirection(Entity entity) {
            return null;
        }
        
        @Override
        public Direction getBaseGravityDirection(Entity entity) {
            return null;
        }
        
        @Override
        public void setBaseGravityDirectionServer(Entity entity, Direction direction) {
        }
        
        @Override
        public void setClientPlayerGravityDirection(Player player, Direction direction) {
            setClientPlayerGravityDirectionClientOnly(player, direction);
        }
        
        private void setClientPlayerGravityDirectionClientOnly(
            Player player, Direction direction
        ) {
        }
        
        @Nullable
        @Override
        public DQuaternion getExtraCameraRotation(Direction gravityDirection) {
            return null;
        }
        
        @Override
        public Vec3 getWorldVelocity(Entity entity) {
            return null;
        }
        
        @Override
        public void setWorldVelocity(Entity entity, Vec3 newVelocity) {
        }
        
        @Override
        public Vec3 transformPlayerToWorld(Direction gravity, Vec3 vec3d) {
            return null;
        }
        
        @Override
        public Vec3 transformWorldToPlayer(Direction gravity, Vec3 vec3d) {
            return null;
        }
        
        @Override
        public Direction transformDirPlayerToWorld(Direction gravity, Direction direction) {
            return null;
        }
        
        @Override
        public Direction transformDirWorldToPlayer(Direction gravity, Direction direction) {
            return null;
        }
    }
}
