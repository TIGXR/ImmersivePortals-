package qouteall.imm_ptl.peripheral.wand;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.IPMcHelper;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class PortalWandClient {
    private static boolean instructionInformed = false;
    private static boolean wandRenderFailed = false;

    private PortalWandClient() {}

    public static void initClient() {
        IPPlatform.get().registerEndClientTick(client -> {
            if (client.player != null) {
                ItemStack itemStack = client.player.getMainHandItem();
                if (itemStack.getItem() == PortalWandItem.instance) {
                    updateDisplay(itemStack);
                }
                else {
                    ClientPortalWandPortalCreation.clearCursorPointing();
                }
            }
            ClientPortalWandPortalDrag.tick();
        });

        IPCGlobal.CLIENT_CLEANUP_EVENT.register(ClientPortalWandPortalCreation::reset);
        IPCGlobal.CLIENT_CLEANUP_EVENT.register(ClientPortalWandPortalDrag::reset);
        IPCGlobal.CLIENT_CLEANUP_EVENT.register(ClientPortalWandPortalCopy::reset);
    }

    public static void onClientLeftClick(LocalPlayer player, ItemStack itemStack) {
        if (player.isShiftKeyDown()) {
            showSettings(player);
        }
        else {
            PortalWandItem.Mode mode = itemStack.getOrDefault(
                PortalWandItem.COMPONENT_TYPE, PortalWandItem.Mode.FALLBACK
            );

            switch (mode) {
                case CREATE_PORTAL -> ClientPortalWandPortalCreation.onLeftClick();
                case DRAG_PORTAL -> ClientPortalWandPortalDrag.onLeftClick();
                case COPY_PORTAL -> ClientPortalWandPortalCopy.onLeftClick();
            }
        }
    }

    public static void onUseClient(PortalWandItem.Mode mode) {
        switch (mode) {
            case CREATE_PORTAL -> ClientPortalWandPortalCreation.onRightClick();
            case DRAG_PORTAL -> ClientPortalWandPortalDrag.onRightClick();
            case COPY_PORTAL -> ClientPortalWandPortalCopy.onRightClick();
        }
    }

    public static void appendHoverText(Consumer<Component> tooltip) {
        tooltip.accept(Component.translatable(
            "imm_ptl.wand.item_desc_1",
            Minecraft.getInstance().options.keyShift.getTranslatedKeyMessage(),
            Minecraft.getInstance().options.keyUse.getTranslatedKeyMessage()
        ));
        tooltip.accept(Component.translatable(
            "imm_ptl.wand.item_desc_2",
            Minecraft.getInstance().options.keyShift.getTranslatedKeyMessage(),
            Minecraft.getInstance().options.keyAttack.getTranslatedKeyMessage()
        ));
    }

    public static void showSettings(Player player) {
        player.sendSystemMessage(Component.translatable("imm_ptl.wand.settings_1"));
        player.sendSystemMessage(Component.translatable("imm_ptl.wand.settings_alignment"));

        int[] alignments = new int[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 16, 32, 64};

        List<MutableComponent> alignmentSettingTexts = new ArrayList<>();
        for (int alignment : alignments) {
            MutableComponent textWithCommand = IPMcHelper.getTextWithCommand(
                Component.literal("1/" + alignment),
                "/imm_ptl_client_debug wand set_cursor_alignment " + alignment
            );
            alignmentSettingTexts.add(textWithCommand);
        }

        alignmentSettingTexts.add(IPMcHelper.getTextWithCommand(
            Component.translatable("imm_ptl.wand.no_alignment"),
            "/imm_ptl_client_debug wand set_cursor_alignment 0"
        ));

        player.sendSystemMessage(
            alignmentSettingTexts.stream().reduce(Component.literal(""), (a, b) -> a.append(" ").append(b))
        );

        player.sendSystemMessage(Component.translatable(
            "imm_ptl.wand.settings_2", Minecraft.getInstance().options.keyChat.getTranslatedKeyMessage()
        ));
    }

    private static void updateDisplay(ItemStack itemStack) {
        PortalWandItem.Mode mode = itemStack.getOrDefault(
            PortalWandItem.COMPONENT_TYPE, PortalWandItem.Mode.FALLBACK
        );

        switch (mode) {
            case CREATE_PORTAL -> ClientPortalWandPortalCreation.updateDisplay();
            case DRAG_PORTAL -> ClientPortalWandPortalDrag.updateDisplay();
            case COPY_PORTAL -> ClientPortalWandPortalCopy.updateDisplay();
        }
    }

    /**
     * Called every frame before the level is extracted (inside the per-frame gizmo collection scope of the client):
     * the wand wireframes are emitted as vanilla gizmos, which the level renderer then draws.
     */
    public static void renderMarkingGizmos(Camera camera) {
        if (wandRenderFailed) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemStack itemStack = player.getMainHandItem();
        if (itemStack.getItem() != PortalWandItem.instance) {
            return;
        }
        try {
            Vec3 cameraPos = camera.position();
            WandLineCollector collector = new WandLineCollector(cameraPos);
            clientRender(player, itemStack, new PoseStack(), collector, cameraPos.x, cameraPos.y, cameraPos.z);
            collector.flush();
        }
        catch (IllegalStateException e) {
            // no gizmo collector in this render path (e.g. a screenshot render), skip this frame
            if (!String.valueOf(e.getMessage()).contains("GizmoCollector")) {
                wandRenderFailed = true;
                LoggerFactory.getLogger(PortalWandItem.class).error("Portal wand rendering failed, disabled", e);
            }
        }
        catch (Throwable e) {
            // purely visual: never take the game down
            wandRenderFailed = true;
            LoggerFactory.getLogger(PortalWandItem.class).error("Portal wand rendering failed, disabled", e);
        }
    }

    public static void clientRender(
        LocalPlayer player, ItemStack itemStack, PoseStack poseStack, Object bufferSource,
        double camX, double camY, double camZ
    ) {
        if (!instructionInformed) {
            instructionInformed = true;
        }

        PortalWandItem.Mode mode = itemStack.getOrDefault(
            PortalWandItem.COMPONENT_TYPE, PortalWandItem.Mode.FALLBACK
        );

        switch (mode) {
            case CREATE_PORTAL -> ClientPortalWandPortalCreation.render(
                poseStack, bufferSource, camX, camY, camZ
            );
            case DRAG_PORTAL -> ClientPortalWandPortalDrag.render(
                poseStack, bufferSource, camX, camY, camZ
            );
            case COPY_PORTAL -> ClientPortalWandPortalCopy.render(
                poseStack, bufferSource, camX, camY, camZ
            );
        }
    }
}
