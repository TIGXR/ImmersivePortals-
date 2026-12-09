package qouteall.imm_ptl.core.platform_specific;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import qouteall.imm_ptl.core.commands.ClientDebugCommand;

public class IPModMenuConfigEntry implements ModMenuApi {
    
    public IPModMenuConfigEntry() {}
    
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return ClientDebugCommand::createBestConfigScreen;
    }
    
}
