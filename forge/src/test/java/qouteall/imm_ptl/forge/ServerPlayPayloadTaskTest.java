package qouteall.imm_ptl.forge;

import net.minecraft.network.PacketProcessor;
import net.minecraft.network.protocol.common.ServerCommonPacketListener;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class ServerPlayPayloadTaskTest {
    @Test
    void movementAndPortalActionsStayOrderedAcrossTheNetworkThread() throws Exception {
        var events = new ArrayList<String>();
        var connected = new AtomicBoolean(true);
        ServerCommonPacketListener listener = (ServerCommonPacketListener) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[]{ServerCommonPacketListener.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "isAcceptingMessages", "shouldHandleMessage" -> connected.get();
                case "handleCustomPayload" -> {
                    events.add(((BrandPayload) ((ServerboundCustomPayloadPacket) args[0]).payload()).brand());
                    yield null;
                }
                default -> throw new AssertionError(method);
            }
        );

        try (PacketProcessor processor = new PacketProcessor(Thread.currentThread())) {
            var network = new java.util.concurrent.FutureTask<Void>(() -> {
                processor.scheduleIfPossible(listener, new ServerboundCustomPayloadPacket(new BrandPayload("entry")));
                ServerPlayPayloadTask.enqueue(processor, listener, () -> events.add("crossing"));
                processor.scheduleIfPossible(listener, new ServerboundCustomPayloadPacket(new BrandPayload("exit")));
                ServerPlayPayloadTask.enqueue(processor, listener, () -> events.add("interaction"));
                return null;
            });
            new Thread(network, "test-serverbound-netty").start();
            network.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(events.isEmpty());
            processor.processQueuedPackets();
            assertEquals(List.of("entry", "crossing", "exit", "interaction"), events);

            ServerPlayPayloadTask.enqueue(processor, listener, () -> events.add("inline"));
            assertEquals("inline", events.getLast());
            connected.set(false);
            ServerPlayPayloadTask.enqueue(processor, listener, () -> fail("Disconnected"));
            processor.scheduleIfPossible(listener, new ServerPlayPayloadTask(() -> fail("Stale packet")));
            processor.processQueuedPackets();
            assertEquals(5, events.size());
        }
    }
}
