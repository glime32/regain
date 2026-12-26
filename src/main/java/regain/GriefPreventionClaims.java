package regain;

import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.List;

/** Only touched when GriefPrevention is on the server. */
final class GriefPreventionClaims {

    private GriefPreventionClaims() {
    }

    static List<Box> in(World world) {
        return GriefPrevention.instance.dataStore.getClaims().stream().filter(c -> world.equals(c.getLesserBoundaryCorner().getWorld())).map(c -> {
            Location a = c.getLesserBoundaryCorner(), b = c.getGreaterBoundaryCorner();
            return Box.blocks(a.getBlockX(), a.getBlockZ(), b.getBlockX(), b.getBlockZ());
        }).toList();
    }
}
