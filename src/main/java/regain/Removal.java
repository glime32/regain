package regain;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Moves chunks between a world and removed/, before the server opens any world. A chunk is written to its new place before
 * it leaves the old one, so the same work can start again after a crash. The region file goes last: it says what is left to do.
 */
final class Removal {

    private static final List<String> PARTS = List.of("entities", "poi", "region");

    private final Path removed;
    private final Logger log;
    private long said = System.nanoTime();
    int skipped, kept;

    Removal(Path removed, Logger log) {
        this.removed = removed;
        this.log = log;
    }

    /** Sets aside every free chunk that is still as it was when the world was scanned. */
    void remove(Survey survey, List<Box> players) throws IOException {
        Set<Long> near = chunks(players);
        mustExist(survey.folder);
        int done = 0;
        for (var e : survey.tiles().entrySet()) {
            int rx = (int) (e.getKey() >> 32), rz = e.getKey().intValue();
            tell("Setting land aside", ++done, survey.tiles().size());
            Survey.Tile tile = e.getValue();
            String name = "r." + rx + "." + rz + ".mca";
            RegionFile[] world = open(survey.folder, name);
            if (world == null || world[2] == null) continue;
            RegionFile aside = RegionFile.open(removed.resolve("entities").resolve(name));
            boolean[] goes = new boolean[RegionFile.CHUNKS];
            boolean any = false;
            for (int i = 0; i < RegionFile.CHUNKS; i++) {
                if (tile.why[i] != Survey.Why.FREE || !world[2].has(i)) continue;
                // entities go first: after a crash they can already be aside, and their chunk still there
                boolean same = world[2].stamp(i) == tile.stamp[i]
                        && (Survey.sameEntities(tile, i, world[0]) || (world[0] == null || !world[0].has(i)) && Survey.sameEntities(tile, i, aside));
                goes[i] = same && !external(world, i) && !near.contains(Survey.key((rx << 5) + (i & 31), (rz << 5) + (i >> 5)));
                if (!goes[i]) kept++;
                any |= goes[i];
            }
            if (!any) continue;
            for (int p = 0; p < PARTS.size(); p++) {
                RegionFile from = world[p];
                if (from == null) continue;
                RegionFile[] out = new RegionFile[RegionFile.CHUNKS], stay = new RegionFile[RegionFile.CHUNKS];
                boolean some = false;
                for (int i = 0; i < RegionFile.CHUNKS; i++) {
                    if (!from.has(i)) continue;
                    if (goes[i]) out[i] = from;
                    else stay[i] = from;
                    some |= goes[i];
                }
                if (!some) continue;
                RegionFile.write(removed.resolve(PARTS.get(p)).resolve(name), out);
                RegionFile.write(survey.folder.resolve(PARTS.get(p)).resolve(name), stay);
            }
        }
    }

    /** Puts the chunks back, except where somebody has built or stayed since. */
    void undo(Path world, String dimension, Traces traces, int livedMinutes, List<Box> players) throws IOException {
        Set<Long> near = chunks(players);
        mustExist(world);
        List<Path> files = files();
        int done = 0;
        for (Path file : files) {
            tell("Putting land back", ++done, files.size());
            String name = file.getFileName().toString();
            int[] at = RegionFile.position(file);
            RegionFile[] old = open(removed, name), now = open(world, name);
            if (old == null || now == null) throw new IOException(name + " cannot be read, nothing in it was changed");
            if (old[2] == null) continue;
            boolean[] back = new boolean[RegionFile.CHUNKS];
            for (int i = 0; i < RegionFile.CHUNKS; i++) {
                if (!old[2].has(i)) continue;
                back[i] = now[2] == null || !now[2].has(i) || !near.contains(Survey.key((at[0] << 5) + (i & 31), (at[1] << 5) + (i >> 5)))
                        && untouched(now, i, dimension, traces, livedMinutes);
                if (!back[i]) kept++;
            }
            for (int p = 0; p < PARTS.size(); p++) {
                RegionFile[] all = new RegionFile[RegionFile.CHUNKS];
                for (int i = 0; i < RegionFile.CHUNKS; i++) {
                    RegionFile from = back[i] ? old[p] : now[p];
                    if (from != null && from.has(i)) all[i] = from;
                }
                RegionFile.write(world.resolve(PARTS.get(p)).resolve(name), all);
            }
        }
    }

    /** A server moved to another folder since: land written at the old place would be lost. */
    private static void mustExist(Path world) throws IOException {
        if (!Files.isDirectory(world)) throw new IOException("The world is not in " + world + " any more");
    }

    private static boolean untouched(RegionFile[] now, int i, String dimension, Traces traces, int livedMinutes) {
        if (external(now, i)) return false;
        try {
            Map<String, Object> chunk = now[2].read(i);
            return traces.find(chunk, now[0] != null && now[0].has(i) ? now[0].read(i) : Map.of(), dimension) == null
                    && Nbt.number(chunk.get("InhabitedTime")) <= livedMinutes * 1200L;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Entities, points of interest and blocks of one region, or null when one of them is damaged. */
    private RegionFile[] open(Path folder, String name) {
        RegionFile[] parts = new RegionFile[PARTS.size()];
        try {
            for (int p = 0; p < parts.length; p++) parts[p] = RegionFile.open(folder.resolve(PARTS.get(p)).resolve(name));
            return parts;
        } catch (IOException e) {
            skipped++;
            log.warning("Left alone: " + e.getMessage());
            return null;
        }
    }

    private static boolean external(RegionFile[] parts, int i) {
        for (RegionFile f : parts) if (f != null && f.has(i) && f.external(i)) return true;
        return false;
    }

    private static Set<Long> chunks(List<Box> boxes) {
        Set<Long> chunks = new HashSet<>();
        for (Box b : boxes) for (int x = b.x1(); x <= b.x2(); x++) for (int z = b.z1(); z <= b.z2(); z++) chunks.add(Survey.key(x, z));
        return chunks;
    }

    private List<Path> files() throws IOException {
        List<Path> files = new ArrayList<>();
        Path folder = removed.resolve("region");
        if (!Files.isDirectory(folder)) return files;
        try (var all = Files.newDirectoryStream(folder, "r.*.mca")) {
            for (Path f : all) if (RegionFile.position(f) != null) files.add(f);
        }
        return files;
    }

    /** Chunks and bytes set aside. */
    long[] size() throws IOException {
        long[] size = new long[2];
        for (Path f : files()) {
            RegionFile region = RegionFile.open(f);
            for (int i = 0; region != null && i < RegionFile.CHUNKS; i++) if (region.has(i)) size[0]++;
        }
        for (String part : PARTS)
            if (Files.isDirectory(removed.resolve(part)))
                try (var all = Files.newDirectoryStream(removed.resolve(part))) {
                    for (Path f : all) size[1] += Files.size(f);
                }
        return size;
    }

    private void tell(String what, int done, int total) {
        if (System.nanoTime() - said < 5_000_000_000L) return;
        said = System.nanoTime();
        log.info(what + ": " + 100L * done / total + " %");
    }
}
