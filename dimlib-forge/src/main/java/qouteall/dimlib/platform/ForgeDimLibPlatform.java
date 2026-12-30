package qouteall.dimlib.platform;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import qouteall.dimlib.DimLibForge;

import java.nio.file.Path;

public class ForgeDimLibPlatform implements DimLibPlatform {
    @Override
    public Path getConfigDir() {
        return FMLPaths.CONFIGDIR.get();
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        Connection connection = player.connection.getConnection();
        if (DimLibForge.CHANNEL.isRemotePresent(connection)) {
            DimLibForge.CHANNEL.send(payload, connection);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onDynamicDimensionLoad(ServerLevel level) {
        // A new level must join the cached server tick list before the next tick.
        level.getServer().markWorldsDirty();
        LevelEvent.Load.BUS.post(new LevelEvent.Load(level));
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onDynamicDimensionUnload(ServerLevel level) {
        // Drop the removed level from the tick list before it closes.
        level.getServer().markWorldsDirty();
        LevelEvent.Unload.BUS.post(new LevelEvent.Unload(level));
    }
}
