package regain;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** config.yml. A line that cannot be understood stops everything: guessing could cost somebody their house. */
record Settings(int livedMinutes, int margin, int aroundSpawn, Map<String, List<Box>> keep, List<String> naturalBlocks) {

    static Settings read(FileConfiguration c) throws InvalidConfigurationException {
        Map<String, List<Box>> keep = new HashMap<>();
        for (Object line : list(c, "keep")) {
            String[] parts = String.valueOf(line).trim().split("[\\s,]+");
            try {
                if (parts.length != 5) throw new NumberFormatException();
                Box box = Box.blocks(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]), Integer.parseInt(parts[4]));
                keep.merge(parts[0], List.of(box), (a, b) -> java.util.stream.Stream.concat(a.stream(), b.stream()).toList());
            } catch (NumberFormatException e) {
                throw new InvalidConfigurationException("keep: \"" + line + "\" should be: world x1 z1 x2 z2");
            }
        }
        return new Settings(whole(c, "lived-minutes", 0), whole(c, "margin", 0), whole(c, "around-spawn", 0), keep,
                list(c, "natural-blocks").stream().map(String::valueOf).toList());
    }

    private static int whole(FileConfiguration c, String path, int least) throws InvalidConfigurationException {
        if (!c.isInt(path) || c.getInt(path) < least || c.getInt(path) > 10_000)
            throw new InvalidConfigurationException(path + ": \"" + c.get(path) + "\" should be a whole number from " + least + " to 10000");
        return c.getInt(path);
    }

    private static List<?> list(FileConfiguration c, String path) throws InvalidConfigurationException {
        if (!c.isSet(path) || c.isList(path)) return c.getList(path, List.of());
        throw new InvalidConfigurationException(path + " should be a list");
    }
}
