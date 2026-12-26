package regain;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** What was decided for every chunk of a world, and why. */
final class Survey {

    enum Why {FREE, BUILT, LIVED, CLAIMED, AREA, BESIDE, RECENT, UNREADABLE}

    record Verdict(Why why, String detail) {
    }

    /** One region file. No verdict: no chunk. The stamps are the seconds its blocks and its entities were last saved, 0 for no entity. */
    static final class Tile {
        final Why[] why = new Why[RegionFile.CHUNKS];
        final String[] detail = new String[RegionFile.CHUNKS];
        final int[] stamp = new int[RegionFile.CHUNKS], entities = new int[RegionFile.CHUNKS], bytes = new int[RegionFile.CHUNKS];
    }

    private static final int FORMAT = 0x52474E31;
    private static final Why[] WHYS = Why.values();
    private static final long TICKS_A_MINUTE = 1200;

    final Path folder;
    final String world, dimension;
    final long time;
    private final Map<Long, Tile> tiles = new TreeMap<>();
    int unreadableFiles;

    Survey(Path folder, String world, String dimension, long time) {
        this.folder = folder;
        this.world = world;
        this.dimension = dimension;
        this.time = time;
    }

    static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    Map<Long, Tile> tiles() {
        return tiles;
    }

    /** Reads the files of a running world without touching them. Anything doubtful is kept. Returns false when told to stop. */
    boolean scan(Traces traces, Settings settings, List<Box> claims, List<Box> areas, DoubleConsumer progress, BooleanSupplier stop) throws IOException {
        List<Path> files = new ArrayList<>();
        Path regions = folder.resolve("region");
        if (Files.isDirectory(regions))
            try (var all = Files.newDirectoryStream(regions, "r.*.mca")) {
                for (Path f : all) if (RegionFile.position(f) != null) files.add(f);
            }
        byte[][] blocks = new byte[1][0], entities = new byte[1][0];
        for (int n = 0; n < files.size(); n++) {
            Path file = files.get(n);
            int[] at = RegionFile.position(file);
            try {
                RegionFile region = RegionFile.open(file, blocks);
                if (region != null) tiles.put(key(at[0], at[1]), read(region, RegionFile.open(folder.resolve("entities").resolve(file.getFileName()), entities), at, traces, settings, stop));
            } catch (IOException e) {
                // caught in the middle of a save, or damaged: nothing in it will be touched
                unreadableFiles++;
            }
            if (stop.getAsBoolean()) return false;
            progress.accept((n + 1.0) / files.size());
        }
        for (Box b : claims) mark(b, Why.CLAIMED);
        for (Box b : areas) mark(b, Why.AREA);
        List<Box> beside = new ArrayList<>();
        each((x, z, tile, i) -> {
            if (tile.why[i] == Why.BUILT || tile.why[i] == Why.CLAIMED || tile.why[i] == Why.UNREADABLE)
                beside.add(new Box(x - settings.margin(), z - settings.margin(), x + settings.margin(), z + settings.margin()));
        });
        for (Box b : beside) mark(b, Why.BESIDE);
        return true;
    }

    private Tile read(RegionFile region, RegionFile entities, int[] at, Traces traces, Settings settings, BooleanSupplier stop) {
        Tile tile = new Tile();
        for (int i = 0; i < RegionFile.CHUNKS && !stop.getAsBoolean(); i++) {
            if (!region.has(i)) continue;
            tile.stamp[i] = region.stamp(i);
            tile.entities[i] = stamp(entities, i);
            tile.bytes[i] = region.size(i) + (entities != null && entities.has(i) ? entities.size(i) : 0);
            Verdict v = judge(region, entities, i, at, traces, settings);
            tile.why[i] = v.why;
            tile.detail[i] = v.detail;
        }
        return tile;
    }

    private Verdict judge(RegionFile region, RegionFile entities, int i, int[] at, Traces traces, Settings settings) {
        try {
            if (region.external(i) || entities != null && entities.has(i) && entities.external(i)) return new Verdict(Why.UNREADABLE, "over a megabyte");
            Map<String, Object> chunk = region.read(i);
            if (!Traces.readable(chunk)) return new Verdict(Why.UNREADABLE, "saved before 1.18");
            if (Nbt.number(chunk.get("xPos")) != (at[0] << 5) + (i & 31) || Nbt.number(chunk.get("zPos")) != (at[1] << 5) + (i >> 5))
                return new Verdict(Why.UNREADABLE, "another chunk");
            String trace = traces.find(chunk, entities != null && entities.has(i) ? entities.read(i) : Map.of(), dimension);
            if (trace != null) return new Verdict(Why.BUILT, trace);
            if (Nbt.number(chunk.get("InhabitedTime")) > settings.livedMinutes() * TICKS_A_MINUTE) return new Verdict(Why.LIVED, null);
            // the same second could hold two saves, and the stamp would not tell them apart
            if (Math.max(region.stamp(i), stamp(entities, i)) >= time / 1000 - 2) return new Verdict(Why.RECENT, null);
            return new Verdict(Why.FREE, null);
        } catch (IOException | RuntimeException | NoClassDefFoundError e) {
            return new Verdict(Why.UNREADABLE, e.getClass().getSimpleName());
        }
    }

    private static int stamp(RegionFile file, int i) {
        return file != null && file.has(i) ? file.stamp(i) : 0;
    }

    /** Blocks and entities are saved apart: an armor stand leaves the blocks as they were. */
    static boolean sameEntities(Tile tile, int i, RegionFile entities) {
        return stamp(entities, i) == tile.entities[i];
    }

    /** Only free chunks change: the first reason to keep one stays. */
    private void mark(Box box, Why why) {
        int x1 = box.x1() >> 5, z1 = box.z1() >> 5, x2 = box.x2() >> 5, z2 = box.z2() >> 5;
        if ((x2 - x1 + 1L) * (z2 - z1 + 1L) > tiles.size()) {
            tiles.forEach((k, tile) -> mark(tile, (int) (k >> 32), k.intValue(), box, why));
            return;
        }
        for (int x = x1; x <= x2; x++)
            for (int z = z1; z <= z2; z++) {
                Tile tile = tiles.get(key(x, z));
                if (tile != null) mark(tile, x, z, box, why);
            }
    }

    private static void mark(Tile tile, int rx, int rz, Box box, Why why) {
        for (int x = Math.max(0, box.x1() - (rx << 5)); x <= Math.min(31, box.x2() - (rx << 5)); x++)
            for (int z = Math.max(0, box.z1() - (rz << 5)); z <= Math.min(31, box.z2() - (rz << 5)); z++)
                if (tile.why[x + z * 32] == Why.FREE) tile.why[x + z * 32] = why;
    }

    interface Visitor {
        void visit(int x, int z, Tile tile, int i);
    }

    void each(Visitor visitor) {
        tiles.forEach((k, tile) -> {
            int x = (int) (k >> 32) << 5, z = k.intValue() << 5;
            for (int i = 0; i < RegionFile.CHUNKS; i++) if (tile.why[i] != null) visitor.visit(x + (i & 31), z + (i >> 5), tile, i);
        });
    }

    Verdict at(int x, int z) {
        Tile tile = tiles.get(key(x >> 5, z >> 5));
        int i = (x & 31) + (z & 31) * 32;
        return tile == null || tile.why[i] == null ? null : new Verdict(tile.why[i], tile.detail[i]);
    }

    int count(Why why) {
        return tiles.values().stream().mapToInt(t -> (int) Arrays.stream(t.why).filter(w -> w == why).count()).sum();
    }

    int count() {
        return tiles.values().stream().mapToInt(t -> (int) Arrays.stream(t.why).filter(w -> w != null).count()).sum();
    }

    long freeBytes() {
        long[] sum = {0};
        each((x, z, tile, i) -> {
            if (tile.why[i] == Why.FREE) sum[0] += tile.bytes[i];
        });
        return sum[0];
    }

    void save(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Path draft = file.resolveSibling(file.getFileName() + ".new");
        try (var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(draft))))) {
            out.writeInt(FORMAT);
            out.writeUTF(folder.toString());
            out.writeUTF(world);
            out.writeUTF(dimension);
            out.writeLong(time);
            out.writeInt(unreadableFiles);
            out.writeInt(tiles.size());
            for (var e : tiles.entrySet()) {
                out.writeLong(e.getKey());
                Tile t = e.getValue();
                for (int i = 0; i < RegionFile.CHUNKS; i++) {
                    out.writeByte(t.why[i] == null ? -1 : t.why[i].ordinal());
                    if (t.why[i] == null) continue;
                    out.writeInt(t.stamp[i]);
                    out.writeInt(t.entities[i]);
                    out.writeInt(t.bytes[i]);
                    out.writeUTF(t.detail[i] == null ? "" : t.detail[i]);
                }
            }
        }
        Files.move(draft, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static Survey load(Path file) throws IOException {
        try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
            if (in.readInt() != FORMAT) throw new IOException("written by another version of Regain");
            Survey s = new Survey(Path.of(in.readUTF()), in.readUTF(), in.readUTF(), in.readLong());
            s.unreadableFiles = in.readInt();
            Map<String, String> names = new HashMap<>();
            for (int n = in.readInt(); n > 0; n--) {
                Tile t = new Tile();
                s.tiles.put(in.readLong(), t);
                for (int i = 0; i < RegionFile.CHUNKS; i++) {
                    byte why = in.readByte();
                    if (why < 0) continue;
                    t.why[i] = WHYS[why];
                    t.stamp[i] = in.readInt();
                    t.entities[i] = in.readInt();
                    t.bytes[i] = in.readInt();
                    String detail = in.readUTF();
                    if (!detail.isEmpty()) t.detail[i] = names.computeIfAbsent(detail, d -> d);
                }
            }
            return s;
        }
    }
}
