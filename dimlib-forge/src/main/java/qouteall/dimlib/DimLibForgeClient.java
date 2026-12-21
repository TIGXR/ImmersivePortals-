package qouteall.dimlib;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.network.protocol.common.CommonPacketTypes;
import net.minecraft.resources.Identifier;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.event.network.CustomPayloadEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.jetbrains.annotations.Nullable;
import qouteall.dimlib.config.DimLibConfigScreen;

import java.util.concurrent.RejectedExecutionException;

public final class DimLibForgeClient {
    private DimLibForgeClient() {
    }

    public static void init(FMLJavaModLoadingContext context) {
        context.registerExtensionPoint(
            ConfigScreenHandler.ConfigScreenFactory.class,
            () -> new ConfigScreenHandler.ConfigScreenFactory(DimLibConfigScreen::new)
        );
    }

    public static void handleDimSync(DimLibNetworking.DimSyncPacket payload) {
        payload.handle(Minecraft.getInstance().getConnection());
    }

    /**
     * Schedules {@link DimLibNetworking.DimSyncPacket} onto {@link Minecraft#packetProcessor()}
     * rather than {@link CustomPayloadEvent.Context#enqueueWork(Runnable)} so client dimension
     * sync completes in strict FIFO order before any subsequent play or redirected packets.
     */
    public static void handleDimSyncPacket(
        DimLibNetworking.DimSyncPacket payload,
        CustomPayloadEvent.Context ctx
    ) {
        Minecraft minecraft = Minecraft.getInstance();
        PacketListener listener = ctx.getConnection().getPacketListener();
        Runnable action = () -> {
            ClientPacketListener connection = listener instanceof ClientPacketListener cpl
                ? cpl
                : Minecraft.getInstance().getConnection();
            payload.handle(connection);
        };
        enqueueOnPacketProcessor(
            minecraft != null ? minecraft.packetProcessor() : null,
            listener,
            payload.type().id(),
            action,
            () -> ctx.enqueueWork(action)
        );
    }

    public static void enqueueOnPacketProcessor(
        @Nullable PacketProcessor processor,
        @Nullable PacketListener listener,
        Identifier payloadId,
        Runnable action,
        Runnable fallbackEnqueue
    ) {
        if (processor != null) {
            if (processor.isSameThread()) {
                action.run();
                return;
            }
            if (listener instanceof PacketProcessor.Handler) {
                try {
                    processor.scheduleIfPossible(
                        (PacketListener & PacketProcessor.Handler) listener,
                        new DimLibPlayPayloadTaskPacket(payloadId, action)
                    );
                }
                catch (RejectedExecutionException ignored) {
                    // Client is shutting down
                }
                return;
            }
        }
        fallbackEnqueue.run();
    }

    private record DimLibPlayPayloadTaskPacket(Identifier payloadId, Runnable action)
        implements Packet<PacketListener> {
        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public PacketType<? extends Packet<PacketListener>> type() {
            return (PacketType) CommonPacketTypes.CLIENTBOUND_CUSTOM_PAYLOAD;
        }

        @Override
        public void handle(PacketListener listener) {
            action.run();
        }

        @Override
        public String toString() {
            return "DimLibForgeClientPlayPayload[" + payloadId + "]";
        }
    }
}
