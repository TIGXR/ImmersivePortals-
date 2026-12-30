package qouteall.imm_ptl.core.platform_specific;

import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import qouteall.imm_ptl.core.IPGlobal;

/**
 * Cloth Config GUI for Fabric and NeoForge (where Cloth Config is bundled/available).
 * Directly edits {@link IPConfig#getConfig()} and persists to {@code config/immersive_portals.json}
 * without requiring AutoConfig runtime registration.
 * <p>
 * Never referenced on Forge; Forge uses {@link IPVanillaConfigScreen} directly.
 */
public class IPConfigGUI {
    private static final String PREFIX = "text.autoconfig.immersive_portals.";

    public static Screen createClothConfigScreen(Screen parent) {
        IPConfig config = IPConfig.getConfig();
        IPConfig defaults = new IPConfig();

        ConfigBuilder builder = ConfigBuilder.create()
            .setParentScreen(parent)
            .setTitle(Component.translatable(PREFIX + "title"))
            .setSavingRunnable(config::saveConfigFile);

        ConfigEntryBuilder entryBuilder = builder.entryBuilder();

        // Client category (matches IPConfig non-excluded client fields)
        ConfigCategory client = builder.getOrCreateCategory(
            Component.translatable(PREFIX + "category.client")
        );
        client.addEntry(entryBuilder.startIntSlider(optionLabel("maxPortalLayer"), config.maxPortalLayer, 0, 10)
            .setDefaultValue(defaults.maxPortalLayer)
            .setTooltip(optionTooltip("maxPortalLayer"))
            .setSaveConsumer(v -> config.maxPortalLayer = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("enableCrossPortalSound"), config.enableCrossPortalSound)
            .setDefaultValue(defaults.enableCrossPortalSound)
            .setSaveConsumer(v -> config.enableCrossPortalSound = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("pureMirror"), config.pureMirror)
            .setDefaultValue(defaults.pureMirror)
            .setTooltip(optionTooltip("pureMirror"))
            .setSaveConsumer(v -> config.pureMirror = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("renderYourselfInPortal"), config.renderYourselfInPortal)
            .setDefaultValue(defaults.renderYourselfInPortal)
            .setTooltip(optionTooltip("renderYourselfInPortal"))
            .setSaveConsumer(v -> config.renderYourselfInPortal = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("correctCrossPortalEntityRendering"), config.correctCrossPortalEntityRendering)
            .setDefaultValue(defaults.correctCrossPortalEntityRendering)
            .setTooltip(optionTooltip("correctCrossPortalEntityRendering"))
            .setSaveConsumer(v -> config.correctCrossPortalEntityRendering = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("reducedPortalRendering"), config.reducedPortalRendering)
            .setDefaultValue(defaults.reducedPortalRendering)
            .setSaveConsumer(v -> config.reducedPortalRendering = v)
            .build());
        client.addEntry(entryBuilder.startIntSlider(optionLabel("livePortalDistance"),
                config.livePortalDistance, 0, IPConfig.MAX_LIVE_PORTAL_DISTANCE)
            .setDefaultValue(defaults.livePortalDistance)
            .setTextGetter(IPVanillaConfigScreen::livePortalDistanceLabel)
            .setTooltip(optionTooltip("livePortalDistance"))
            .setSaveConsumer(v -> config.livePortalDistance = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("netherPortalOverlay"), config.netherPortalOverlay)
            .setDefaultValue(defaults.netherPortalOverlay)
            .setSaveConsumer(v -> config.netherPortalOverlay = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("enableNetherPortalEffect"), config.enableNetherPortalEffect)
            .setDefaultValue(defaults.enableNetherPortalEffect)
            .setSaveConsumer(v -> config.enableNetherPortalEffect = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("enableClientPerformanceAdjustment"), config.enableClientPerformanceAdjustment)
            .setDefaultValue(defaults.enableClientPerformanceAdjustment)
            .setTooltip(optionTooltip("enableClientPerformanceAdjustment"))
            .setSaveConsumer(v -> config.enableClientPerformanceAdjustment = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("clientTolerantVersionMismatchWithServer"), config.clientTolerantVersionMismatchWithServer)
            .setDefaultValue(defaults.clientTolerantVersionMismatchWithServer)
            .setSaveConsumer(v -> config.clientTolerantVersionMismatchWithServer = v)
            .build());
        client.addEntry(entryBuilder.startIntSlider(optionLabel("shaderPortalResolutionScale"), config.shaderPortalResolutionScale, 25, 100)
            .setDefaultValue(defaults.shaderPortalResolutionScale)
            .setTooltip(optionTooltip("shaderPortalResolutionScale"))
            .setSaveConsumer(v -> config.shaderPortalResolutionScale = v)
            .build());
        client.addEntry(entryBuilder.startBooleanToggle(optionLabel("enableNestedShaderPortals"), config.enableNestedShaderPortals)
            .setDefaultValue(defaults.enableNestedShaderPortals)
            .setTooltip(optionTooltip("enableNestedShaderPortals"))
            .setSaveConsumer(v -> config.enableNestedShaderPortals = v)
            .build());

        // Common category (matches IPConfig non-excluded default fields)
        ConfigCategory common = builder.getOrCreateCategory(
            Component.translatable(PREFIX + "category.default")
        );
        common.addEntry(entryBuilder.startEnumSelector(optionLabel("netherPortalMode"), IPGlobal.NetherPortalMode.class, config.netherPortalMode)
            .setDefaultValue(defaults.netherPortalMode)
            .setSaveConsumer(v -> config.netherPortalMode = v)
            .build());
        common.addEntry(entryBuilder.startEnumSelector(optionLabel("endPortalMode"), IPGlobal.EndPortalMode.class, config.endPortalMode)
            .setDefaultValue(defaults.endPortalMode)
            .setSaveConsumer(v -> config.endPortalMode = v)
            .build());
        common.addEntry(entryBuilder.startBooleanToggle(optionLabel("enableMirrorCreation"), config.enableMirrorCreation)
            .setDefaultValue(defaults.enableMirrorCreation)
            .setSaveConsumer(v -> config.enableMirrorCreation = v)
            .build());
        common.addEntry(entryBuilder.startBooleanToggle(optionLabel("enableWarning"), config.enableWarning)
            .setDefaultValue(defaults.enableWarning)
            .setSaveConsumer(v -> config.enableWarning = v)
            .build());
        common.addEntry(entryBuilder.startBooleanToggle(optionLabel("lightVanillaNetherPortalWhenCrouching"), config.lightVanillaNetherPortalWhenCrouching)
            .setDefaultValue(defaults.lightVanillaNetherPortalWhenCrouching)
            .setSaveConsumer(v -> config.lightVanillaNetherPortalWhenCrouching = v)
            .build());
        common.addEntry(entryBuilder.startBooleanToggle(optionLabel("enableServerPerformanceAdjustment"), config.enableServerPerformanceAdjustment)
            .setDefaultValue(defaults.enableServerPerformanceAdjustment)
            .setTooltip(optionTooltip("enableServerPerformanceAdjustment"))
            .setSaveConsumer(v -> config.enableServerPerformanceAdjustment = v)
            .build());
        common.addEntry(entryBuilder.startBooleanToggle(optionLabel("enableDatapackPortalGen"), config.enableDatapackPortalGen)
            .setDefaultValue(defaults.enableDatapackPortalGen)
            .setSaveConsumer(v -> config.enableDatapackPortalGen = v)
            .build());
        common.addEntry(entryBuilder.startIntSlider(optionLabel("indirectLoadingRadiusCap"), config.indirectLoadingRadiusCap, 1, 32)
            .setDefaultValue(defaults.indirectLoadingRadiusCap)
            .setTooltip(optionTooltip("indirectLoadingRadiusCap"))
            .setSaveConsumer(v -> config.indirectLoadingRadiusCap = v)
            .build());
        common.addEntry(entryBuilder.startIntSlider(optionLabel("regularPortalLengthLimit"), config.regularPortalLengthLimit, 3, 64)
            .setDefaultValue(defaults.regularPortalLengthLimit)
            .setSaveConsumer(v -> config.regularPortalLengthLimit = v)
            .build());
        common.addEntry(entryBuilder.startIntSlider(optionLabel("scaleLimit"), config.scaleLimit, 4, 128)
            .setDefaultValue(defaults.scaleLimit)
            .setSaveConsumer(v -> config.scaleLimit = v)
            .build());
        common.addEntry(entryBuilder.startBooleanToggle(optionLabel("easeCreativePermission"), config.easeCreativePermission)
            .setDefaultValue(defaults.easeCreativePermission)
            .setTooltip(optionTooltip("easeCreativePermission"))
            .setSaveConsumer(v -> config.easeCreativePermission = v)
            .build());
        common.addEntry(entryBuilder.startBooleanToggle(optionLabel("easeCommandStickPermission"), config.easeCommandStickPermission)
            .setDefaultValue(defaults.easeCommandStickPermission)
            .setTooltip(optionTooltip("easeCommandStickPermission"))
            .setSaveConsumer(v -> config.easeCommandStickPermission = v)
            .build());
        common.addEntry(entryBuilder.startBooleanToggle(optionLabel("portalWandUsableOnSurvivalMode"), config.portalWandUsableOnSurvivalMode)
            .setDefaultValue(defaults.portalWandUsableOnSurvivalMode)
            .setSaveConsumer(v -> config.portalWandUsableOnSurvivalMode = v)
            .build());

        return builder.build();
    }

    private static Component optionLabel(String name) {
        return Component.translatable(PREFIX + "option." + name);
    }

    private static Component optionTooltip(String name) {
        return Component.translatable(PREFIX + "option." + name + ".@Tooltip");
    }
}
