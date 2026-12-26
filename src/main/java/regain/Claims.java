package regain;

import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Protected land stays, even when nothing is built on it yet. */
final class Claims {

    /** Plugins that hold land in a way Regain does not read. Whoever runs the scan is told. */
    private static final List<String> UNKNOWN = List.of("Towny", "Lands", "Residence", "GriefDefender", "HuskClaims", "HuskTowns", "SimpleClaimSystem",
            "Factions", "FactionsUUID", "SaberFactions", "KingdomsX", "Kingdoms", "PlotSquared", "ClaimChunk", "RedProtect", "BentoBox", "ChunkClaim", "XClaim");

    private Claims() {
    }

    static List<Box> in(World world) {
        List<Box> boxes = new ArrayList<>();
        if (Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) boxes.addAll(WorldGuardRegions.in(world));
        if (Bukkit.getPluginManager().isPluginEnabled("GriefPrevention")) boxes.addAll(GriefPreventionClaims.in(world));
        return boxes;
    }

    static List<String> unknown() {
        return Stream.of(Bukkit.getPluginManager().getPlugins()).map(p -> p.getName()).filter(UNKNOWN::contains).toList();
    }
}
