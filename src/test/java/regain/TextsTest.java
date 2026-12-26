package regain;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class TextsTest {

    private static final Pattern TAG = Pattern.compile("<(world|percent|chunks|why|blocks|files|plugins|size|detail|file|error)>");

    private static YamlConfiguration read(String name) {
        var in = TextsTest.class.getResourceAsStream("/" + name);
        return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    private static List<String> tags(String text) {
        return TAG.matcher(text).results().map(r -> r.group(1)).sorted().toList();
    }

    @Test
    void bothLanguagesSayTheSameThings() {
        var en = read("lang/en.yml");
        var fr = read("lang/fr.yml");
        assertEquals(en.getKeys(false), fr.getKeys(false));
        for (String key : en.getKeys(false)) {
            assertEquals(tags(en.getString(key)), tags(fr.getString(key)), key);
            assertNull(Messages.problem(en.getString(key)), key);
            assertNull(Messages.problem(fr.getString(key)), key);
        }
        for (Survey.Why w : Survey.Why.values()) assertTrue(en.contains("why-" + w.name().toLowerCase()));
    }

    @Test
    void aMistakeInTheSettingsIsNeverGuessed() throws Exception {
        assertEquals(new Settings(5, 2, 10, java.util.Map.of(), List.of()), Settings.read(read("config.yml")));
        for (String[] wrong : new String[][]{{"margin", "two"}, {"margin", "-1"}, {"lived-minutes", "5.5"}, {"keep", "[world 1 2 3]"}, {"keep", "world 1 2 3 4"}, {"keep", "[world a b c d]"}}) {
            YamlConfiguration c = read("config.yml");
            YamlConfiguration line = new YamlConfiguration();
            line.loadFromString("v: " + wrong[1]);
            c.set(wrong[0], line.get("v"));
            assertThrows(InvalidConfigurationException.class, () -> Settings.read(c), wrong[0] + ": " + wrong[1]);
        }
        YamlConfiguration c = read("config.yml");
        c.set("keep", List.of("world 100 -20 -5 40"));
        assertEquals(List.of(new Box(-1, -2, 6, 2)), Settings.read(c).keep().get("world"));
    }
}
