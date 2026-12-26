package regain;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/** What Regain has to remember about one world: the scan, the work waiting for a restart, the land set aside. */
final class Ledger {

    enum Todo {NOTHING, REMOVE, UNDO}

    final Path folder;
    private final Properties lines = new Properties();

    private Ledger(Path folder) {
        this.folder = folder;
    }

    static Ledger open(Path folder) throws IOException {
        Ledger ledger = new Ledger(folder);
        if (Files.exists(folder.resolve("state.properties")))
            try (var in = Files.newBufferedReader(folder.resolve("state.properties"))) {
                ledger.lines.load(in);
            }
        return ledger;
    }

    Path scan() {
        return folder.resolve("scan.dat");
    }

    Path removed() {
        return folder.resolve("removed");
    }

    Todo todo() {
        try {
            return Todo.valueOf(lines.getProperty("todo", "NOTHING"));
        } catch (IllegalArgumentException e) {
            return Todo.NOTHING;
        }
    }

    long number(String name) {
        try {
            return Long.parseLong(lines.getProperty(name, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    String text(String name) {
        return lines.getProperty(name, "");
    }

    /** @param values names and values, one after the other */
    void write(Object... values) throws IOException {
        for (int i = 0; i + 1 < values.length; i += 2) lines.setProperty((String) values[i], String.valueOf(values[i + 1]));
        Files.createDirectories(folder);
        Path file = folder.resolve("state.properties"), draft = folder.resolve("state.properties.new");
        try (var out = Files.newBufferedWriter(draft)) {
            lines.store(out, null);
        }
        Files.move(draft, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        RegionFile.flush(folder);
    }
}
