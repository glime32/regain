package regain;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;

/** Where everybody left the game, and where they come back to life. New ground there could bury them. */
final class Players {

    private Players() {
    }

    /** The folder with one file per player, from the folder of any dimension. Null when there is none yet. */
    static Path folder(Path dimension) {
        for (Path p = dimension.toAbsolutePath().normalize(); p != null; p = p.getParent())
            if (Files.exists(p.resolve("level.dat"))) {
                for (String name : List.of("players/data", "playerdata")) if (Files.isDirectory(p.resolve(name))) return p.resolve(name);
                return null;
            }
        return null;
    }

    static List<Box> places(Path folder, String world, Logger log) throws IOException {
        List<Box> places = new ArrayList<>();
        if (folder == null || !Files.isDirectory(folder)) return places;
        try (var files = Files.newDirectoryStream(folder, "*.dat")) {
            for (Path file : files) {
                try (var in = new DataInputStream(new GZIPInputStream(Files.newInputStream(file), 1 << 14))) {
                    Map<String, Object> player = Nbt.read(in);
                    List<?> at = Nbt.list(player.get("Pos"));
                    if (world.equals(player.get("Dimension")) && at.size() == 3) places.add(Box.around((int) Nbt.number(at.get(0)), (int) Nbt.number(at.get(2)), 1));
                    Map<String, Object> home = Nbt.map(player.get("respawn"));
                    if (world.equals(home.get("dimension")) && home.get("pos") instanceof int[] p && p.length == 3) places.add(Box.around(p[0], p[2], 1));
                } catch (IOException | RuntimeException e) {
                    log.warning("Cannot read the player file " + file.getFileName() + ": " + e.getMessage());
                }
            }
        }
        return places;
    }
}
