package qouteall.dimlib;

import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.dimension.LevelStem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qouteall.dimlib.ducks.IMappedRegistry;
import qouteall.dimlib.mixin.common.IHolderReference;

import java.util.HashSet;
import java.util.List;

public class DimensionImpl {
    
    public static final Logger LOGGER = LoggerFactory.getLogger(DimensionImpl.class);
    
    public static final HashSet<String> STABLE_NAMESPACES = new HashSet<>();
    public static boolean suppressExperimentalWarning = false;
    
    public static void directlyRegisterLevelStem(
        MinecraftServer server, Identifier dimensionId, LevelStem levelStem
    ) {
        RegistryAccess.Frozen registryAccess = server.registryAccess();
        
        MappedRegistry<LevelStem> levelStems = (MappedRegistry<LevelStem>)
            registryAccess.lookupOrThrow(Registries.LEVEL_STEM);
        
        if (!levelStems.containsKey(dimensionId)) {
            // the vanilla freezing mechanism is used for validating dangling object references
            // for this API, that thing won't happen
            boolean oldIsFrozen = ((IMappedRegistry) levelStems).dimlib_getIsFrozen();
            ((IMappedRegistry) levelStems).dimlib_setIsFrozen(false);
            
            try {
                Holder.Reference<LevelStem> holder = levelStems.register(
                    ResourceKey.create(Registries.LEVEL_STEM, dimensionId),
                    levelStem,
                    RegistrationInfo.BUILT_IN
                );
                // A live registry will not freeze again. Vanilla defers binding until
                // freeze, while some loaders bind the value at registration time.
                if (oldIsFrozen) {
                    @SuppressWarnings("unchecked")
                    IHolderReference<LevelStem> access = (IHolderReference<LevelStem>) (Object) holder;
                    if (!holder.isBound()) access.dimlib_bindValue(levelStem);
                    if (access.dimlib_tags() == null) access.dimlib_bindTags(List.of());
                    if (access.dimlib_components() == null) holder.bindComponents(DataComponentMap.EMPTY);
                }
            }
            finally {
                ((IMappedRegistry) levelStems).dimlib_setIsFrozen(oldIsFrozen);
            }
        }
        else {
            LOGGER.error(
                "The dimension {} already exists",
                dimensionId,
                new Throwable()
            );
        }
    }
    
    public static MappedRegistry<LevelStem> getDimensionRegistry(MinecraftServer server) {
        return ((MappedRegistry<LevelStem>)
            server.registryAccess().lookupOrThrow(Registries.LEVEL_STEM)
        );
    }
}
