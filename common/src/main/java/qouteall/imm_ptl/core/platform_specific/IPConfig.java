package qouteall.imm_ptl.core.platform_specific;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import me.shedaniel.autoconfig.annotation.Config;
import me.shedaniel.autoconfig.annotation.ConfigEntry;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.portal.nether_portal.BlockPortalShape;
import qouteall.imm_ptl.peripheral.platform_specific.IPFeatureControl;
import qouteall.q_misc_util.Helper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.UUID;

@Config(name = "immersive_portals")
public class IPConfig {
    public static final int MAX_LIVE_PORTAL_DISTANCE = 16;
    private static final Gson CONFIG_GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile @Nullable IPConfig instance;
    // json does not allow comments...
    @ConfigEntry.Gui.Excluded
    public String check_the_wiki_for_more_information = "https://labs.tigxr.com/wiki/immersive-portals/";
    
    // client visible configs
    
    @ConfigEntry.Category("client")
    @ConfigEntry.BoundedDiscrete(min = 0, max = 10)
    @ConfigEntry.Gui.Tooltip
    public int maxPortalLayer = 2;
    @ConfigEntry.Gui.Excluded
    public boolean lagAttackProof = true;
    @ConfigEntry.Category("client")
    public boolean enableCrossPortalSound = true;
    @ConfigEntry.Category("client")
    @ConfigEntry.Gui.Tooltip
    public boolean pureMirror = false;
    @ConfigEntry.Category("client")
    @ConfigEntry.Gui.Tooltip
    public boolean renderYourselfInPortal = true;
    @ConfigEntry.Category("client")
    @ConfigEntry.Gui.Tooltip
    public boolean correctCrossPortalEntityRendering = true;
    @ConfigEntry.Category("client")
    public boolean reducedPortalRendering = false;
    @ConfigEntry.Category("client")
    @ConfigEntry.BoundedDiscrete(min = 0, max = MAX_LIVE_PORTAL_DISTANCE)
    @ConfigEntry.Gui.Tooltip
    public int livePortalDistance = 0;
    @ConfigEntry.Category("client")
    public boolean netherPortalOverlay = false;
    @ConfigEntry.Category("client")
    public boolean enableNetherPortalEffect = true;
    @ConfigEntry.Category("client")
    @ConfigEntry.Gui.Tooltip
    public boolean enableClientPerformanceAdjustment = true;
    @ConfigEntry.Category("client")
    public boolean clientTolerantVersionMismatchWithServer = false;
    @ConfigEntry.Category("client")
    @ConfigEntry.BoundedDiscrete(min = 25, max = 100)
    @ConfigEntry.Gui.Tooltip
    public int shaderPortalResolutionScale = 100;
    @ConfigEntry.Category("client")
    @ConfigEntry.Gui.Tooltip
    public boolean enableNestedShaderPortals = false;
    
    // client invisible configs
    
    @ConfigEntry.Gui.Excluded
    public boolean compatibilityRenderMode = false;
    
    @ConfigEntry.Gui.Excluded
    public boolean checkModInfoFromInternet = false;
    @ConfigEntry.Gui.Excluded
    public boolean enableUpdateNotification = true;
    @ConfigEntry.Gui.Excluded
    public boolean sharedBlockMeshBufferOptimization = true;
    @ConfigEntry.Gui.Excluded
    public boolean enableClippingMechanism = true;
    @ConfigEntry.Gui.Excluded
    public boolean visibilityPrediction = true;
    @ConfigEntry.Gui.Excluded
    public boolean useDepthClampForPortalRendering = true;
    @ConfigEntry.Gui.Excluded
    public boolean enableCrossPortalView = true;
    @ConfigEntry.Gui.Excluded
    public int portalRenderLimit = 200;
    @ConfigEntry.Gui.Excluded
    public boolean doCheckGlError = false;
    @ConfigEntry.Gui.Excluded
    public boolean shaderpackWarning = true;
    @ConfigEntry.Gui.Excluded
    public int portalWandCursorAlignment = 2; // zero for no align
    @ConfigEntry.Gui.Excluded
    public boolean saveMemoryInBufferPack = false;
    
    // common visible configs
    
    @ConfigEntry.Gui.EnumHandler(option = ConfigEntry.Gui.EnumHandler.EnumDisplayOption.BUTTON)
    public IPGlobal.NetherPortalMode netherPortalMode =
        IPFeatureControl.enableVanillaBehaviorChangingByDefault() ?
            IPGlobal.NetherPortalMode.adaptive : IPGlobal.NetherPortalMode.vanilla;
    
    @ConfigEntry.Gui.EnumHandler(option = ConfigEntry.Gui.EnumHandler.EnumDisplayOption.BUTTON)
    public IPGlobal.EndPortalMode endPortalMode =
        IPFeatureControl.enableVanillaBehaviorChangingByDefault() ?
            IPGlobal.EndPortalMode.normal : IPGlobal.EndPortalMode.vanilla;
    
    public boolean enableMirrorCreation =
        IPFeatureControl.enableVanillaBehaviorChangingByDefault();
    
    public boolean enableWarning = true;
    public boolean lightVanillaNetherPortalWhenCrouching = true;
    @ConfigEntry.Gui.Tooltip
    public boolean enableServerPerformanceAdjustment = true;
    public boolean enableDatapackPortalGen = true;
    @ConfigEntry.BoundedDiscrete(min = 1, max = 32)
    @ConfigEntry.Gui.Tooltip
    public int indirectLoadingRadiusCap = 8;
    @ConfigEntry.BoundedDiscrete(min = 3, max = 64)
    public int regularPortalLengthLimit = 64;
    @ConfigEntry.BoundedDiscrete(min = 4, max = 128)
    public int scaleLimit = 30;
    @ConfigEntry.Gui.Tooltip
    public boolean easeCreativePermission = true;
    @ConfigEntry.Gui.Tooltip
    public boolean easeCommandStickPermission = false;
    @ConfigEntry.Gui.Excluded
    public boolean portalsChangeGravityByDefault = false;
    public boolean portalWandUsableOnSurvivalMode = false;
    
    // common invisible configs
    
    @ConfigEntry.Gui.Excluded
    public int portalSearchingRange = 128;
    @ConfigEntry.Gui.Excluded
    public boolean serverSideNormalChunkLoading = true;
    @ConfigEntry.Gui.Excluded
    public boolean teleportationDebug = false;
    @ConfigEntry.Gui.Excluded
    public boolean looseMovementCheck = false;
    @ConfigEntry.Gui.Excluded
    public boolean chunkPacketDebug = false;
    @ConfigEntry.Gui.Excluded
    public boolean enableImmPtlChunkLoading = true;
    @ConfigEntry.Gui.Excluded
    public boolean serverTolerantVersionMismatchWithClient = false;
    @ConfigEntry.Gui.Excluded
    public boolean serverRejectClientWithoutImmPtl = true;
    @ConfigEntry.Gui.Excluded
    public boolean serverTeleportLogging = false;
    @ConfigEntry.Gui.Excluded
    public boolean enableCrossPortalInteraction = true;
    @ConfigEntry.Gui.Excluded
    public HashSet<String> disabledWarnings = new HashSet<>();
    
    @ConfigEntry.Gui.Excluded
    @Nullable
    public JsonObject dimStackPreset = null;
    
    public static Path getConfigFilePath() {
        return IPPlatform.get().getConfigDir().resolve("immersive_portals.json");
    }

    public static synchronized IPConfig loadConfig() {
        return loadConfig(getConfigFilePath());
    }

    public static synchronized IPConfig loadConfig(Path configPath) {
        IPConfig loaded = null;
        if (Files.isRegularFile(configPath)) {
            try {
                String json = Files.readString(configPath, StandardCharsets.UTF_8);
                loaded = CONFIG_GSON.fromJson(json, IPConfig.class);
            }
            catch (Exception e) {
                Helper.err("Failed to read Immersive Portals config from " + configPath + ", using defaults: " + e);
            }
        }
        if (loaded == null) {
            loaded = new IPConfig();
            if (Files.notExists(configPath) || backupInvalidConfig(configPath)) {
                loaded.saveToPath(configPath);
            }
        }
        if (loaded.disabledWarnings == null) {
            loaded.disabledWarnings = new HashSet<>();
        }
        instance = loaded;
        return loaded;
    }

    private static boolean backupInvalidConfig(Path path) {
        if (!Files.isRegularFile(path)) {
            return false;
        }
        Path backup = path.resolveSibling(path.getFileName() + ".invalid-" + UUID.randomUUID() + ".bak");
        try {
            // Keep the exact input, including truncated JSON or invalid UTF-8.
            Files.copy(path, backup);
            Helper.log("Backed up unreadable Immersive Portals config to " + backup);
            return true;
        }
        catch (IOException e) {
            Helper.err("Cannot back up " + path + ". Leaving the file untouched: " + e);
            return false;
        }
    }

    public static IPConfig getConfig() {
        IPConfig current = instance;
        if (current == null) {
            return loadConfig();
        }
        return current;
    }

    public void saveConfigFile() {
        instance = this;
        onConfigChanged();
        saveToPath(getConfigFilePath());
    }

    public void saveToPath(Path configPath) {
        try {
            Path parent = configPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(configPath, CONFIG_GSON.toJson(this), StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            Helper.err("Failed to save Immersive Portals config to " + configPath + ": " + e);
        }
    }

    public void onConfigChanged() {
        if (disabledWarnings == null) {
            disabledWarnings = new HashSet<>();
        }
        maxPortalLayer = Math.clamp(maxPortalLayer, 0, 10);
        livePortalDistance = Math.clamp(livePortalDistance, 0, MAX_LIVE_PORTAL_DISTANCE);
        indirectLoadingRadiusCap = Math.clamp(indirectLoadingRadiusCap, 1, 32);
        regularPortalLengthLimit = Math.clamp(regularPortalLengthLimit, 3, 64);
        scaleLimit = Math.clamp(scaleLimit, 4, 128);
        shaderPortalResolutionScale = Math.clamp(shaderPortalResolutionScale, 25, 100);
        if (netherPortalMode == null) {
            netherPortalMode = IPGlobal.NetherPortalMode.adaptive;
        }
        if (endPortalMode == null) {
            endPortalMode = IPGlobal.EndPortalMode.normal;
        }
        
        IPGlobal.enableWarning = enableWarning;
        IPGlobal.enableMirrorCreation = enableMirrorCreation;
        IPGlobal.doCheckGlError = doCheckGlError;
        IPGlobal.maxPortalLayer = maxPortalLayer;
        IPGlobal.lagAttackProof = lagAttackProof;
        IPGlobal.portalRenderLimit = portalRenderLimit;
        IPGlobal.netherPortalFindingRadius = portalSearchingRange;
        IPGlobal.renderYourselfInPortal = renderYourselfInPortal;
        IPGlobal.activeLoading = serverSideNormalChunkLoading;
        IPGlobal.teleportationDebugEnabled = teleportationDebug;
        IPGlobal.correctCrossPortalEntityRendering = correctCrossPortalEntityRendering;
        IPGlobal.looseMovementCheck = looseMovementCheck;
        IPGlobal.pureMirror = pureMirror;
        IPGlobal.indirectLoadingRadiusCap = indirectLoadingRadiusCap;
        IPGlobal.netherPortalMode = netherPortalMode;
        IPGlobal.endPortalMode = endPortalMode;
        IPGlobal.reducedPortalRendering = reducedPortalRendering;
        IPGlobal.livePortalDistance = livePortalDistance;
        IPGlobal.offsetOcclusionQuery = visibilityPrediction;
        IPGlobal.netherPortalOverlay = netherPortalOverlay;
        IPGlobal.scaleLimit = scaleLimit;
        IPGlobal.easeCreativePermission = easeCreativePermission;
        IPGlobal.easeCommandStickPermission = easeCommandStickPermission;
        IPGlobal.enableSharedBlockMeshBuffers = sharedBlockMeshBufferOptimization;
        IPGlobal.enableDatapackPortalGen = enableDatapackPortalGen;
        IPGlobal.enableCrossPortalView = enableCrossPortalView;
        IPGlobal.enableClippingMechanism = enableClippingMechanism;
        IPGlobal.lightVanillaNetherPortalWhenCrouching = lightVanillaNetherPortalWhenCrouching;
        IPGlobal.enableNetherPortalEffect = enableNetherPortalEffect;
        IPGlobal.enableClientPerformanceAdjustment = enableClientPerformanceAdjustment;
        IPGlobal.enableServerPerformanceAdjustment = enableServerPerformanceAdjustment;
        IPGlobal.enableCrossPortalSound = enableCrossPortalSound;
        IPGlobal.checkModInfoFromInternet = checkModInfoFromInternet;
        IPGlobal.enableUpdateNotification = enableUpdateNotification;
        IPGlobal.enableDepthClampForPortalRendering = useDepthClampForPortalRendering;
        BlockPortalShape.defaultLengthLimit = regularPortalLengthLimit;
        IPGlobal.maxNormalPortalRadius = Math.max(regularPortalLengthLimit / 2, 16);
        IPGlobal.chunkPacketDebug = chunkPacketDebug;
        IPGlobal.saveMemoryInBufferPack = saveMemoryInBufferPack;
        IPGlobal.shaderPortalResolutionScale = shaderPortalResolutionScale;
        IPGlobal.enableNestedShaderPortals = enableNestedShaderPortals;
        
        Helper.LOGGER.info("iPortal Config Applied");
    }
    
    public boolean shouldDisplayWarning(String warningKey) {
        return enableWarning && !disabledWarnings.contains(warningKey);
    }
    
}
