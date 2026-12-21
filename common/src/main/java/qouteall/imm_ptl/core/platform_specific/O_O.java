package qouteall.imm_ptl.core.platform_specific;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.custom_portal_gen.PortalGenInfo;

import java.nio.file.Path;
import java.util.List;

public class O_O {
    public static boolean isDimensionalThreadingPresent = false;

    public static boolean isForge() {
        return IPPlatform.get().isForge();
    }

    public static void onPlayerChangeDimensionClient(
        ResourceKey<Level> from, ResourceKey<Level> to
    ) {
        RequiemCompat.onPlayerTeleportedClient();
    }

    public static void onPlayerTravelOnServer(
        ServerPlayer player,
        ServerLevel fromWorld, ServerLevel toWorld
    ) {
        RequiemCompat.onPlayerTeleportedServer(player);
    }

    public static Path getGameDir() {
        return IPPlatform.get().getGameDir();
    }

    private static final BlockState obsidianState = Blocks.OBSIDIAN.defaultBlockState();

    public static boolean isObsidian(BlockState blockState) {
        return blockState == obsidianState;
    }

    public static void postClientChunkLoadEvent(LevelChunk chunk) {
        IPPlatform.get().postClientChunkLoadEvent(chunk);
    }

    public static void postClientChunkUnloadEvent(LevelChunk chunk) {
        IPPlatform.get().postClientChunkUnloadEvent(chunk);
    }

    public static boolean isDedicatedServer() {
        return IPPlatform.get().isDedicatedServer();
    }

    public static void postPortalSpawnEventForge(PortalGenInfo info) {
    }

    public static boolean getIsPehkuiPresent() {
        return IPPlatform.get().isModLoaded("pehkui");
    }

    @Nullable
    public static String getImmPtlModInfoUrl() {
        return null;
    }

    public static boolean isModLoadedWithinVersion(String modId, @Nullable String startVersion, @Nullable String endVersion) {
        return IPPlatform.get().isModLoadedWithinVersion(modId, startVersion, endVersion);
    }

    public static @NotNull ImmPtlNetworkConfig.ModVersion getImmPtlVersion() {
        return IPPlatform.get().getImmPtlVersion();
    }

    public static String getImmPtlVersionStr() {
        return IPPlatform.get().getImmPtlVersionStr();
    }

    public static boolean shouldUpdateImmPtl(String latestReleaseVersion) {
        return IPPlatform.get().shouldUpdateImmPtl(latestReleaseVersion);
    }

    public static String getModDownloadLink() {
        return "https://modrinth.com/mod/ipc";
    }

    public static String getIssueLink() {
        return "https://discord.gg/jbpVurfmjn";
    }

    @Nullable
    public static Identifier getModIconLocation(String modid) {
        return IPPlatform.get().getModIconLocation(modid);
    }

    @Nullable
    public static String getModName(String modid) {
        return IPPlatform.get().getModName(modid);
    }

    public static boolean isQuilt() {
        return IPPlatform.get().isQuilt();
    }

    public static List<String> getLoadedModIds() {
        return IPPlatform.get().getLoadedModIds();
    }

    public static boolean allowTeleportingEntity(Entity entity, Portal portal) {
        return IPPlatform.get().allowTeleportingEntity(entity, portal);
    }

    public static boolean isDevEnv() {
        return IPPlatform.get().isDevEnv();
    }
}
