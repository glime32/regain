package regain;

import net.jpountz.lz4.LZ4BlockInputStream;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/** One r.x.z.mca file, read whole: up to 32 x 32 chunks, each with the second it was last saved. */
final class RegionFile {

    static final int CHUNKS = 1024, SECTOR = 4096;
    private static final Pattern NAME = Pattern.compile("r\\.(-?\\d{1,8})\\.(-?\\d{1,8})\\.mca");

    private final ByteBuffer data;

    private RegionFile(byte[] bytes, int size) {
        data = ByteBuffer.wrap(bytes, 0, size).slice();
    }

    /** Null for a file that does not exist or holds nothing. Refuses a file with a chunk that points outside of it. */
    static RegionFile open(Path file) throws IOException {
        return open(file, new byte[1][0]);
    }

    /**
     * Reads into the array lent, or into a larger one left in its place. The file read before it is lost.
     * A new array of several megabytes for each file of a big world makes the server stop to clean its memory.
     */
    static RegionFile open(Path file, byte[][] lent) throws IOException {
        if (!Files.exists(file)) return null;
        int size;
        try (FileChannel in = FileChannel.open(file)) {
            size = Math.toIntExact(in.size());
            if (size == 0) return null;
            if (lent[0].length < size) lent[0] = new byte[size + size / 4];
            ByteBuffer to = ByteBuffer.wrap(lent[0], 0, size);
            while (to.hasRemaining()) if (in.read(to) < 0) throw new IOException(file + " is cut short");
        } catch (ArithmeticException e) {
            throw new IOException(file + " is too large");
        }
        RegionFile region = new RegionFile(lent[0], size);
        if (region.data.capacity() < 2 * SECTOR) throw new IOException(file + " is cut short");
        for (int i = 0; i < CHUNKS; i++) {
            if (!region.has(i)) continue;
            long start = region.start(i);
            if (start < 2 * SECTOR || start + 5 > region.data.capacity()) throw new IOException(file + ": chunk " + i + " is outside of the file");
            int length = region.length(i);
            if (length < 1 || start + 4 + length > region.data.capacity()) throw new IOException(file + ": chunk " + i + " is cut short");
        }
        return region;
    }

    /** The two numbers of r.x.z.mca, or null. */
    static int[] position(Path file) {
        Matcher m = NAME.matcher(file.getFileName().toString());
        return m.matches() ? new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))} : null;
    }

    boolean has(int i) {
        return data.getInt(4 * i) != 0;
    }

    int stamp(int i) {
        return data.getInt(SECTOR + 4 * i);
    }

    int size(int i) {
        return (4 + length(i) + SECTOR - 1) / SECTOR * SECTOR;
    }

    /** Chunks over a megabyte live in a file of their own. */
    boolean external(int i) {
        return (data.get(start(i) + 4) & 128) != 0;
    }

    Map<String, Object> read(int i) throws IOException {
        InputStream raw = new ByteArrayInputStream(data.array(), start(i) + 5, length(i) - 1);
        InputStream in = switch (data.get(start(i) + 4)) {
            case 1 -> new GZIPInputStream(raw);
            case 2 -> new InflaterInputStream(raw);
            case 3 -> raw;
            case 4 -> LZ4BlockInputStream.newBuilder().build(raw);
            default -> throw new IOException("unknown compression");
        };
        return Nbt.read(new DataInputStream(new BufferedInputStream(in, 1 << 14)));
    }

    /** The bytes of a chunk, still compressed. */
    ByteBuffer raw(int i) {
        return data.slice(start(i), 4 + length(i));
    }

    private int start(int i) {
        return (data.getInt(4 * i) >>> 8) * SECTOR;
    }

    private int length(int i) {
        return data.getInt(start(i));
    }

    /**
     * Writes a file made of one chunk from each source, null for none. The chunks are copied as they are.
     * The file is complete on the disk before it takes its name. With no chunk at all, there is no file left.
     */
    static void write(Path file, RegionFile[] sources) throws IOException {
        int sectors = 2;
        ByteBuffer header = ByteBuffer.allocate(2 * SECTOR);
        for (int i = 0; i < CHUNKS; i++) {
            RegionFile from = sources[i];
            if (from == null) continue;
            int count = from.size(i) / SECTOR;
            header.putInt(4 * i, sectors << 8 | Math.min(count, 255));
            header.putInt(SECTOR + 4 * i, from.stamp(i));
            sectors += count;
        }
        if (sectors == 2) {
            Files.deleteIfExists(file);
            return;
        }
        Files.createDirectories(file.getParent());
        Path draft = file.resolveSibling(file.getFileName() + ".regain");
        try (FileChannel out = FileChannel.open(draft, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            all(out, header);
            for (int i = 0; i < CHUNKS; i++) {
                RegionFile from = sources[i];
                if (from == null) continue;
                all(out, from.raw(i));
                all(out, ByteBuffer.allocate(from.size(i) - 4 - from.length(i)));
            }
            out.force(true);
        } catch (IOException e) {
            Files.deleteIfExists(draft);
            throw e;
        }
        Files.move(draft, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        flush(file.getParent());
    }

    private static void all(FileChannel out, ByteBuffer bytes) throws IOException {
        while (bytes.hasRemaining()) out.write(bytes);
    }

    /** Without this, a power cut could bring back the old name of a file. Windows has no such thing and refuses. */
    static void flush(Path folder) {
        try (FileChannel f = FileChannel.open(folder)) {
            f.force(true);
        } catch (IOException ignored) {
        }
    }
}
