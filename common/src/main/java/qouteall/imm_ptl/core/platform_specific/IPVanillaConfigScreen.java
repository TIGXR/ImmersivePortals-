package qouteall.imm_ptl.core.platform_specific;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.IPGlobal;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * Lightweight vanilla Minecraft configuration screen backed directly by {@link IPConfig}
 * and {@code config/immersive_portals.json}, with zero Cloth Config / AutoConfig dependency.
 * Used as the Forge Mods-menu Config screen (and available as a fallback anywhere).
 */
public class IPVanillaConfigScreen extends Screen {
    private static final String PREFIX = "text.autoconfig.immersive_portals.";
    private static final int ROW_WIDTH = 310;
    private static final int ROW_HEIGHT = 25;

    public static final List<String> VISIBLE_CLIENT_OPTIONS = List.of(
        "maxPortalLayer",
        "enableCrossPortalSound",
        "pureMirror",
        "renderYourselfInPortal",
        "correctCrossPortalEntityRendering",
        "reducedPortalRendering",
        "livePortalDistance",
        "netherPortalOverlay",
        "enableNetherPortalEffect",
        "enableClientPerformanceAdjustment",
        "clientTolerantVersionMismatchWithServer",
        "shaderPortalResolutionScale",
        "enableNestedShaderPortals"
    );

    public static final List<String> VISIBLE_COMMON_OPTIONS = List.of(
        "netherPortalMode",
        "endPortalMode",
        "enableMirrorCreation",
        "enableWarning",
        "lightVanillaNetherPortalWhenCrouching",
        "enableServerPerformanceAdjustment",
        "enableDatapackPortalGen",
        "indirectLoadingRadiusCap",
        "regularPortalLengthLimit",
        "scaleLimit",
        "easeCreativePermission",
        "easeCommandStickPermission",
        "portalWandUsableOnSurvivalMode"
    );

    private final Screen parent;
    private HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private @Nullable OptionList optionList;

    // Draft values edited in-screen; applied & saved only when Done is clicked.
    private int maxPortalLayer;
    private boolean enableCrossPortalSound;
    private boolean pureMirror;
    private boolean renderYourselfInPortal;
    private boolean correctCrossPortalEntityRendering;
    private boolean reducedPortalRendering;
    private int livePortalDistance;
    private boolean netherPortalOverlay;
    private boolean enableNetherPortalEffect;
    private boolean enableClientPerformanceAdjustment;
    private boolean clientTolerantVersionMismatchWithServer;
    private int shaderPortalResolutionScale;
    private boolean enableNestedShaderPortals;

    private IPGlobal.NetherPortalMode netherPortalMode;
    private IPGlobal.EndPortalMode endPortalMode;
    private boolean enableMirrorCreation;
    private boolean enableWarning;
    private boolean lightVanillaNetherPortalWhenCrouching;
    private boolean enableServerPerformanceAdjustment;
    private boolean enableDatapackPortalGen;
    private int indirectLoadingRadiusCap;
    private int regularPortalLengthLimit;
    private int scaleLimit;
    private boolean easeCreativePermission;
    private boolean easeCommandStickPermission;
    private boolean portalWandUsableOnSurvivalMode;

    public IPVanillaConfigScreen(Screen parent) {
        super(Component.translatable(PREFIX + "title"));
        this.parent = parent;
        loadDraftFrom(IPConfig.getConfig());
    }

    private void loadDraftFrom(IPConfig src) {
        this.maxPortalLayer = src.maxPortalLayer;
        this.enableCrossPortalSound = src.enableCrossPortalSound;
        this.pureMirror = src.pureMirror;
        this.renderYourselfInPortal = src.renderYourselfInPortal;
        this.correctCrossPortalEntityRendering = src.correctCrossPortalEntityRendering;
        this.reducedPortalRendering = src.reducedPortalRendering;
        this.livePortalDistance = src.livePortalDistance;
        this.netherPortalOverlay = src.netherPortalOverlay;
        this.enableNetherPortalEffect = src.enableNetherPortalEffect;
        this.enableClientPerformanceAdjustment = src.enableClientPerformanceAdjustment;
        this.clientTolerantVersionMismatchWithServer = src.clientTolerantVersionMismatchWithServer;
        this.shaderPortalResolutionScale = src.shaderPortalResolutionScale;
        this.enableNestedShaderPortals = src.enableNestedShaderPortals;

        this.netherPortalMode = src.netherPortalMode != null
            ? src.netherPortalMode : IPGlobal.NetherPortalMode.adaptive;
        this.endPortalMode = src.endPortalMode != null
            ? src.endPortalMode : IPGlobal.EndPortalMode.normal;
        this.enableMirrorCreation = src.enableMirrorCreation;
        this.enableWarning = src.enableWarning;
        this.lightVanillaNetherPortalWhenCrouching = src.lightVanillaNetherPortalWhenCrouching;
        this.enableServerPerformanceAdjustment = src.enableServerPerformanceAdjustment;
        this.enableDatapackPortalGen = src.enableDatapackPortalGen;
        this.indirectLoadingRadiusCap = src.indirectLoadingRadiusCap;
        this.regularPortalLengthLimit = src.regularPortalLengthLimit;
        this.scaleLimit = src.scaleLimit;
        this.easeCreativePermission = src.easeCreativePermission;
        this.easeCommandStickPermission = src.easeCommandStickPermission;
        this.portalWandUsableOnSurvivalMode = src.portalWandUsableOnSurvivalMode;
    }

    private void saveDraftToConfig() {
        IPConfig dst = IPConfig.getConfig();
        dst.maxPortalLayer = this.maxPortalLayer;
        dst.enableCrossPortalSound = this.enableCrossPortalSound;
        dst.pureMirror = this.pureMirror;
        dst.renderYourselfInPortal = this.renderYourselfInPortal;
        dst.correctCrossPortalEntityRendering = this.correctCrossPortalEntityRendering;
        dst.reducedPortalRendering = this.reducedPortalRendering;
        dst.livePortalDistance = this.livePortalDistance;
        dst.netherPortalOverlay = this.netherPortalOverlay;
        dst.enableNetherPortalEffect = this.enableNetherPortalEffect;
        dst.enableClientPerformanceAdjustment = this.enableClientPerformanceAdjustment;
        dst.clientTolerantVersionMismatchWithServer = this.clientTolerantVersionMismatchWithServer;
        dst.shaderPortalResolutionScale = this.shaderPortalResolutionScale;
        dst.enableNestedShaderPortals = this.enableNestedShaderPortals;

        dst.netherPortalMode = this.netherPortalMode;
        dst.endPortalMode = this.endPortalMode;
        dst.enableMirrorCreation = this.enableMirrorCreation;
        dst.enableWarning = this.enableWarning;
        dst.lightVanillaNetherPortalWhenCrouching = this.lightVanillaNetherPortalWhenCrouching;
        dst.enableServerPerformanceAdjustment = this.enableServerPerformanceAdjustment;
        dst.enableDatapackPortalGen = this.enableDatapackPortalGen;
        dst.indirectLoadingRadiusCap = this.indirectLoadingRadiusCap;
        dst.regularPortalLengthLimit = this.regularPortalLengthLimit;
        dst.scaleLimit = this.scaleLimit;
        dst.easeCreativePermission = this.easeCreativePermission;
        dst.easeCommandStickPermission = this.easeCommandStickPermission;
        dst.portalWandUsableOnSurvivalMode = this.portalWandUsableOnSurvivalMode;

        dst.saveConfigFile();
    }

    @Override
    protected void init() {
        this.layout = new HeaderAndFooterLayout(this);
        this.layout.addTitleHeader(this.title, this.font);

        this.optionList = this.layout.addToContents(
            new OptionList(this.minecraft, this.width, this.layout.getContentHeight(), this.layout.getHeaderHeight())
        );
        populateOptions(this.optionList);

        LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
        footer.addChild(Button.builder(
            Component.translatable("controls.resetAll"),
            btn -> {
                loadDraftFrom(new IPConfig());
                if (this.optionList != null) {
                    this.optionList.rebuildOptions();
                }
            }
        ).width(96).build());
        footer.addChild(Button.builder(
            CommonComponents.GUI_CANCEL,
            btn -> closeWithoutSaving()
        ).width(96).build());
        footer.addChild(Button.builder(
            CommonComponents.GUI_DONE,
            btn -> {
                saveDraftToConfig();
                closeWithoutSaving();
            }
        ).width(96).build());

        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
    }

    @Override
    protected void repositionElements() {
        this.layout.arrangeElements();
        if (this.optionList != null) {
            this.optionList.updateSize(this.width, this.layout);
        }
    }

    private void populateOptions(OptionList list) {
        // Client Config section
        list.addSectionHeader(Component.translatable(PREFIX + "category.client"));
        list.addWidget(intSlider("maxPortalLayer", this.maxPortalLayer, 0, 10, true, v -> this.maxPortalLayer = v));
        list.addWidget(boolToggle("enableCrossPortalSound", this.enableCrossPortalSound, false, v -> this.enableCrossPortalSound = v));
        list.addWidget(boolToggle("pureMirror", this.pureMirror, true, v -> this.pureMirror = v));
        list.addWidget(boolToggle("renderYourselfInPortal", this.renderYourselfInPortal, true, v -> this.renderYourselfInPortal = v));
        list.addWidget(boolToggle("correctCrossPortalEntityRendering", this.correctCrossPortalEntityRendering, true, v -> this.correctCrossPortalEntityRendering = v));
        list.addWidget(boolToggle("reducedPortalRendering", this.reducedPortalRendering, false, v -> this.reducedPortalRendering = v));
        list.addWidget(intSlider("livePortalDistance", this.livePortalDistance, 0, IPConfig.MAX_LIVE_PORTAL_DISTANCE,
            true, v -> this.livePortalDistance = v));
        list.addWidget(boolToggle("netherPortalOverlay", this.netherPortalOverlay, false, v -> this.netherPortalOverlay = v));
        list.addWidget(boolToggle("enableNetherPortalEffect", this.enableNetherPortalEffect, false, v -> this.enableNetherPortalEffect = v));
        list.addWidget(boolToggle("enableClientPerformanceAdjustment", this.enableClientPerformanceAdjustment, true, v -> this.enableClientPerformanceAdjustment = v));
        list.addWidget(boolToggle("clientTolerantVersionMismatchWithServer", this.clientTolerantVersionMismatchWithServer, false, v -> this.clientTolerantVersionMismatchWithServer = v));
        list.addWidget(intSlider("shaderPortalResolutionScale", this.shaderPortalResolutionScale, 25, 100, true, v -> this.shaderPortalResolutionScale = v));
        list.addWidget(boolToggle("enableNestedShaderPortals", this.enableNestedShaderPortals, true, v -> this.enableNestedShaderPortals = v));

        // Common Config section
        list.addSectionHeader(Component.translatable(PREFIX + "category.default"));
        list.addWidget(enumCycle("netherPortalMode", IPGlobal.NetherPortalMode.values(), this.netherPortalMode, v -> this.netherPortalMode = v));
        list.addWidget(enumCycle("endPortalMode", IPGlobal.EndPortalMode.values(), this.endPortalMode, v -> this.endPortalMode = v));
        list.addWidget(boolToggle("enableMirrorCreation", this.enableMirrorCreation, false, v -> this.enableMirrorCreation = v));
        list.addWidget(boolToggle("enableWarning", this.enableWarning, false, v -> this.enableWarning = v));
        list.addWidget(boolToggle("lightVanillaNetherPortalWhenCrouching", this.lightVanillaNetherPortalWhenCrouching, false, v -> this.lightVanillaNetherPortalWhenCrouching = v));
        list.addWidget(boolToggle("enableServerPerformanceAdjustment", this.enableServerPerformanceAdjustment, true, v -> this.enableServerPerformanceAdjustment = v));
        list.addWidget(boolToggle("enableDatapackPortalGen", this.enableDatapackPortalGen, false, v -> this.enableDatapackPortalGen = v));
        list.addWidget(intSlider("indirectLoadingRadiusCap", this.indirectLoadingRadiusCap, 1, 32, true, v -> this.indirectLoadingRadiusCap = v));
        list.addWidget(intSlider("regularPortalLengthLimit", this.regularPortalLengthLimit, 3, 64, false, v -> this.regularPortalLengthLimit = v));
        list.addWidget(intSlider("scaleLimit", this.scaleLimit, 4, 128, false, v -> this.scaleLimit = v));
        list.addWidget(boolToggle("easeCreativePermission", this.easeCreativePermission, true, v -> this.easeCreativePermission = v));
        list.addWidget(boolToggle("easeCommandStickPermission", this.easeCommandStickPermission, true, v -> this.easeCommandStickPermission = v));
        list.addWidget(boolToggle("portalWandUsableOnSurvivalMode", this.portalWandUsableOnSurvivalMode, false, v -> this.portalWandUsableOnSurvivalMode = v));
    }

    private AbstractWidget boolToggle(String key, boolean initial, boolean hasTooltip, Consumer<Boolean> onChange) {
        CycleButton.Builder<Boolean> builder = CycleButton.onOffBuilder(initial);
        if (hasTooltip) {
            builder.withTooltip(v -> Tooltip.create(optionTooltip(key)));
        }
        return builder.create(
            0, 0, ROW_WIDTH, 20,
            optionLabel(key),
            (btn, value) -> onChange.accept(value)
        );
    }

    private <E extends Enum<E>> AbstractWidget enumCycle(
        String key, E[] values, E initial, Consumer<E> onChange
    ) {
        return CycleButton.<E>builder(v -> Component.literal(v.name()), initial)
            .withValues(values)
            .create(
                0, 0, ROW_WIDTH, 20,
                optionLabel(key),
                (btn, value) -> onChange.accept(value)
            );
    }

    private AbstractWidget intSlider(
        String key, int initial, int min, int max, boolean hasTooltip, IntConsumer onChange
    ) {
        IntFunction<Component> format = key.equals("livePortalDistance")
            ? IPVanillaConfigScreen::livePortalDistanceLabel
            : value -> Component.literal(Integer.toString(value));
        IntSliderWidget slider = new IntSliderWidget(optionLabel(key), initial, min, max, onChange, format);
        if (hasTooltip) {
            slider.setTooltip(Tooltip.create(optionTooltip(key)));
        }
        return slider;
    }

    static Component livePortalDistanceLabel(int blocks) {
        String prefix = PREFIX + "option.livePortalDistance.";
        if (blocks == 0) return Component.translatable(prefix + "auto");
        return Component.translatable(prefix + (blocks == 1 ? "block" : "blocks"), blocks);
    }

    private static Component optionLabel(String key) {
        return Component.translatable(PREFIX + "option." + key);
    }

    private static Component optionTooltip(String key) {
        return Component.translatable(PREFIX + "option." + key + ".@Tooltip");
    }

    @Override
    public void onClose() {
        saveDraftToConfig();
        closeWithoutSaving();
    }

    private void closeWithoutSaving() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    private static final class IntSliderWidget extends AbstractSliderButton {
        private final Component label;
        private final int min;
        private final int max;
        private final IntConsumer onChange;
        private final IntFunction<Component> format;
        private int currentValue;

        IntSliderWidget(Component label, int initial, int min, int max, IntConsumer onChange, IntFunction<Component> format) {
            super(0, 0, ROW_WIDTH, 20, Component.empty(), normalize(initial, min, max));
            this.label = label;
            this.min = min;
            this.max = max;
            this.onChange = onChange;
            this.format = format;
            this.currentValue = Mth.clamp(initial, min, max);
            updateMessage();
        }

        private static double normalize(int value, int min, int max) {
            if (max <= min) {
                return 0.0;
            }
            return (double) (Mth.clamp(value, min, max) - min) / (double) (max - min);
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.empty().append(this.label).append(": ").append(format.apply(this.currentValue)));
        }

        @Override
        protected void applyValue() {
            this.currentValue = Mth.clamp((int) Math.round(this.min + this.value * (this.max - this.min)), this.min, this.max);
            this.onChange.accept(this.currentValue);
        }
    }

    private final class OptionList extends ContainerObjectSelectionList<OptionRow> {
        OptionList(Minecraft minecraft, int width, int height, int y) {
            super(minecraft, width, height, y, ROW_HEIGHT);
            this.centerListVertically = false;
        }

        @Override
        public int getRowWidth() {
            return ROW_WIDTH;
        }

        void addSectionHeader(Component title) {
            Component styled = title.copy().withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD);
            StringWidget widget = new StringWidget(ROW_WIDTH, 20, styled, IPVanillaConfigScreen.this.font);
            this.addEntry(new OptionRow(widget));
        }

        void addWidget(AbstractWidget widget) {
            this.addEntry(new OptionRow(widget));
        }

        void rebuildOptions() {
            double scroll = this.scrollAmount();
            this.clearEntries();
            populateOptions(this);
            this.setScrollAmount(scroll);
        }
    }

    private static final class OptionRow extends ContainerObjectSelectionList.Entry<OptionRow> {
        private final AbstractWidget widget;

        OptionRow(AbstractWidget widget) {
            this.widget = widget;
        }

        @Override
        public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float partialTick) {
            this.widget.setX(this.getContentX());
            this.widget.setY(this.getContentY() + 2);
            this.widget.setWidth(this.getContentWidth());
            this.widget.extractRenderState(graphics, mouseX, mouseY, partialTick);
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of(this.widget);
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return List.of(this.widget);
        }
    }
}
