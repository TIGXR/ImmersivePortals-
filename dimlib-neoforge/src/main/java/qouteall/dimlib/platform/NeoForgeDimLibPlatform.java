package qouteall.dimlib.platform;

import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.nio.file.Path;

public class NeoForgeDimLibPlatform implements DimLibPlatform {
    @Override
    public Path getConfigDir() {
        return FMLPaths.CONFIGDIR.get();
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection.hasChannel(payload.type())) {
            player.connection.send(new ClientboundCustomPayloadPacket(payload));
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onDynamicDimensionLoad(ServerLevel level) {
        // A new level must join the cached server tick list before the next tick.
        level.getServer().markWorldsDirty();
        NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onDynamicDimensionUnload(ServerLevel level) {
        // Drop the removed level from the tick list before it closes.
        level.getServer().markWorldsDirty();
        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
    }
}
