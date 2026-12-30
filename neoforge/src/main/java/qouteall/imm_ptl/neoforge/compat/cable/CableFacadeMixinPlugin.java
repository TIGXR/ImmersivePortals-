package qouteall.imm_ptl.neoforge.compat.cable;

import qouteall.imm_ptl.core.compat.IPCompatMixinPlugin;
import qouteall.imm_ptl.core.platform_specific.EarlyPlatformCheck;

/** This integration depends on the specific facade map layout and packet send sites in 2.1.4. */
public final class CableFacadeMixinPlugin extends IPCompatMixinPlugin {
    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return EarlyPlatformCheck.getModVersion("cable_facades").filter("2.1.4"::equals).isPresent();
    }
}
