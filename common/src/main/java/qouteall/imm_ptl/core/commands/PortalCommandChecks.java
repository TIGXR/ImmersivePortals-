package qouteall.imm_ptl.core.commands;

import java.util.UUID;
import org.jetbrains.annotations.Nullable;

final class PortalCommandChecks {
    private PortalCommandChecks() {}

    static boolean matchesDestination(@Nullable UUID owner, UUID player, boolean replacePublic) {
        return owner == null ? replacePublic : owner.equals(player);
    }

    static boolean validSize(double width, double height, double scale) {
        return scale > 0 && Double.isFinite(1.0 / scale)
            && positiveFinite(width * scale) && positiveFinite(height * scale);
    }

    private static boolean positiveFinite(double size) {
        return size > 0 && Double.isFinite(size);
    }
}
