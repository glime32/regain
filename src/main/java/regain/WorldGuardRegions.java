package regain;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import org.bukkit.World;

import java.util.List;

/** Only touched when WorldGuard is on the server. */
final class WorldGuardRegions {

    private WorldGuardRegions() {
    }

    static List<Box> in(World world) {
        RegionManager regions = WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world));
        // no answer is not the same as no region
        if (regions == null) throw new IllegalStateException("WorldGuard has not loaded the regions of " + world.getName());
        return regions.getRegions().values().stream().filter(r -> !(r instanceof GlobalProtectedRegion))
                .map(r -> Box.blocks(r.getMinimumPoint().x(), r.getMinimumPoint().z(), r.getMaximumPoint().x(), r.getMaximumPoint().z())).toList();
    }
}
