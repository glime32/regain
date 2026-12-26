package regain;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class RemovalTest {

    private static final Settings SETTINGS = new Settings(5, 1, 0, Map.of(), List.of());
    private static final Traces TRACES = new Traces(List.of());
    private static final List<String> PARTS = List.of("entities", "poi", "region");
    private static final int STAMP = 1_700_000_000;

    @TempDir
    Path temp;
    private Path world, removed;

    /** Region -1,0: natural everywhere, a torch in chunk 0,0 of it, players in 10,10 for an hour, and a cow in 20,20 and 0,0. */
    @BeforeEach
    void build() throws IOException {
        world = temp.resolve("world");
        removed = temp.resolve("removed");
        Map<Integer, Map<String, Object>> chunks = new TreeMap<>(), entities = new TreeMap<>(), poi = new TreeMap<>();
        for (int i = 0; i < 1024; i++)
            chunks.put(i, Worlds.chunk(-32 + (i & 31), i >> 5, i == 10 + 320 ? 72_000 : 0, "minecraft:stone", i == 0 ? "minecraft:torch" : "minecraft:dirt"));
        entities.put(0, Map.of("Entities", List.of(Map.of("id", "minecraft:cow"))));
        entities.put(20 + 640, Map.of("Entities", List.of(Map.of("id", "minecraft:cow"))));
        poi.put(20 + 640, Map.of("DataVersion", 1));
        Worlds.write(world.resolve("region/r.-1.0.mca"), STAMP, chunks);
        Worlds.write(world.resolve("entities/r.-1.0.mca"), STAMP, entities);
        Worlds.write(world.resolve("poi/r.-1.0.mca"), STAMP, poi);
    }

    private Survey scan() throws IOException {
        Survey s = new Survey(world, "minecraft:overworld", "overworld", System.currentTimeMillis());
        assertTrue(s.scan(TRACES, SETTINGS, List.of(), List.of(), d -> {
        }, () -> false));
        return s;
    }

    private RegionFile region(Path root, String part) throws IOException {
        return RegionFile.open(root.resolve(part).resolve("r.-1.0.mca"));
    }

    private void remove(Survey s, List<Box> players) throws IOException {
        new Removal(removed, Logger.getGlobal()).remove(s, players);
    }

    private int undo() throws IOException {
        Removal r = new Removal(removed, Logger.getGlobal());
        r.undo(world, "overworld", TRACES, 5, List.of());
        return r.kept;
    }

    /** Every chunk as the game would read it. */
    private String contents() throws IOException {
        StringBuilder all = new StringBuilder();
        for (String part : PARTS) {
            RegionFile f = region(world, part);
            for (int i = 0; f != null && i < 1024; i++)
                if (f.has(i)) all.append(part).append(i).append(' ').append(f.stamp(i)).append(' ').append(new TreeMap<>(f.read(i))).append('\n');
        }
        return all.toString();
    }

    @Test
    void decides() throws IOException {
        Survey s = scan();
        assertEquals(new Survey.Verdict(Survey.Why.BUILT, "torch"), s.at(-32, 0));
        assertEquals(Survey.Why.BESIDE, s.at(-31, 1).why());
        assertEquals(Survey.Why.FREE, s.at(-30, 0).why());
        assertEquals(Survey.Why.LIVED, s.at(-22, 10).why());
        assertNull(s.at(5, 5));
        Path file = temp.resolve("scan.dat");
        s.save(file);
        Survey again = Survey.load(file);
        for (int x = -32; x < 0; x++) for (int z = 0; z < 32; z++) assertEquals(s.at(x, z), again.at(x, z));
    }

    @Test
    void removesAndPutsBackExactly() throws IOException {
        String before = contents();
        remove(scan(), List.of());
        RegionFile left = region(world, "region");
        assertTrue(left.has(0) && left.has(1) && left.has(330));
        assertFalse(left.has(2) || left.has(660));
        assertTrue(region(world, "entities").has(0));
        assertFalse(region(world, "entities").has(660));
        assertNull(region(world, "poi"), "nothing left in it");
        assertEquals(1024 - 5, new Removal(removed, Logger.getGlobal()).size()[0]);
        assertEquals(0, undo());
        assertEquals(before, contents());
    }

    @Test
    void aChunkSavedSinceTheScanStays() throws IOException {
        Survey s = scan();
        Map<Integer, Map<String, Object>> chunks = new TreeMap<>();
        for (int i = 0; i < 1024; i++) chunks.put(i, Worlds.chunk(-32 + (i & 31), i >> 5, 0, "minecraft:stone"));
        Worlds.write(world.resolve("region/r.-1.0.mca"), STAMP + 60, chunks);
        String before = contents();
        remove(s, List.of());
        assertEquals(before, contents());
        assertFalse(Files.exists(removed));
    }

    @Test
    void anArmorStandPlacedSinceTheScanStays() throws IOException {
        Survey s = scan();
        var stand = Map.<String, Object>of("Entities", List.of(Map.of("id", "minecraft:armor_stand")));
        Worlds.write(world.resolve("entities/r.-1.0.mca"), STAMP + 60, new TreeMap<>(Map.of(660, stand, 700, stand)));
        remove(s, List.of());
        for (int i : new int[]{660, 700}) assertTrue(region(world, "region").has(i) && region(world, "entities").has(i));
        assertFalse(region(world, "region").has(663));
    }

    @Test
    void aPlayerWhoLeftThereKeepsTheGround() throws IOException {
        remove(scan(), List.of(Box.around(-32 * 16 + 20 * 16, 20 * 16, 1)));
        assertTrue(region(world, "region").has(660));
        assertTrue(region(world, "entities").has(660));
        assertFalse(region(world, "region").has(663));
    }

    @Test
    void newBuildsSurviveAnUndo() throws IOException {
        remove(scan(), List.of());
        Map<Integer, Map<String, Object>> chunks = new TreeMap<>();
        chunks.put(660, Worlds.chunk(-12, 20, 100, "minecraft:beacon"));
        chunks.put(700, Worlds.chunk(-4, 21, 100, "minecraft:stone"));
        chunks.put(701, Worlds.chunk(-3, 21, 90_000, "minecraft:stone"));
        Worlds.write(world.resolve("region/r.-1.0.mca"), STAMP + 99, chunks);
        assertEquals(2, undo());
        RegionFile now = region(world, "region");
        assertEquals(STAMP + 99, now.stamp(660));
        assertEquals(STAMP, now.stamp(700));
        assertEquals(STAMP + 99, now.stamp(701));
        assertFalse(region(world, "entities").has(660), "the old cow does not come back inside the new build");
    }

    @Test
    void aMovedWorldLosesNothing() throws IOException {
        remove(scan(), List.of());
        Files.move(world, temp.resolve("elsewhere"));
        assertThrows(IOException.class, this::undo);
        assertFalse(Files.exists(world));
        assertEquals(1024 - 5, new Removal(removed, Logger.getGlobal()).size()[0]);
    }

    /** Stops the work after each file it writes, starts it again, and expects the same end every time. */
    @Test
    void startsAgainAfterACrash() throws IOException {
        Survey s = scan();
        String before = contents();
        Path start = temp.resolve("start");
        copy(world, start);
        remove(s, List.of());
        String removedOnce = contents();
        Path endWorld = temp.resolve("end"), endRemoved = temp.resolve("end-removed");
        copy(world, endWorld);
        copy(removed, endRemoved);
        // the order of the writes: out then in, for entities, poi, region
        for (int done = 0; done <= 6; done++) {
            clear(world);
            clear(removed);
            copy(start, world);
            for (int step = 0; step < done; step++) {
                String part = PARTS.get(step / 2);
                if (step % 2 == 0) copy(endRemoved.resolve(part), removed.resolve(part));
                else {
                    clear(world.resolve(part));
                    if (Files.exists(endWorld.resolve(part))) copy(endWorld.resolve(part), world.resolve(part));
                }
            }
            remove(s, List.of());
            assertEquals(removedOnce, contents(), "stopped after " + done);
            assertEquals(0, undo());
            assertEquals(before, contents(), "stopped after " + done + ", then undone");
        }
    }

    @Test
    void aDamagedFileIsLeftAlone() throws IOException {
        Survey s = scan();
        Path file = world.resolve("region/r.-1.0.mca");
        byte[] bytes = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(bytes, bytes.length / 2));
        remove(s, List.of());
        assertEquals(bytes.length / 2, Files.size(file));
        assertFalse(Files.exists(removed));
        Survey again = new Survey(world, "minecraft:overworld", "overworld", System.currentTimeMillis());
        again.scan(TRACES, SETTINGS, List.of(), List.of(), d -> {
        }, () -> false);
        assertEquals(0, again.count());
        assertEquals(1, again.unreadableFiles);
    }

    private static void copy(Path from, Path to) throws IOException {
        try (var all = Files.walk(from)) {
            for (Path p : all.toList()) {
                Path at = to.resolve(from.relativize(p));
                if (Files.isDirectory(p)) Files.createDirectories(at);
                else Files.copy(p, at);
            }
        }
    }

    private static void clear(Path folder) throws IOException {
        if (!Files.exists(folder)) return;
        try (var all = Files.walk(folder)) {
            for (Path p : all.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
}
