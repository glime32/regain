package regain;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.DeflaterOutputStream;

/** Small region files made by hand. */
final class Worlds {

    static Map<String, Object> chunk(int x, int z, long inhabited, Object... palette) {
        return new TreeMap<>(Map.of("xPos", x, "zPos", z, "Status", "minecraft:full", "InhabitedTime", inhabited,
                "sections", List.of(Map.of("Y", (byte) 0, "block_states", Map.of("palette", List.of(palette)))),
                "block_entities", List.of(), "structures", Map.of("References", Map.of(), "starts", Map.of())));
    }

    static void write(Path file, int stamp, Map<Integer, Map<String, Object>> chunks) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        ByteBuffer header = ByteBuffer.allocate(8192);
        for (var e : chunks.entrySet()) {
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(new DeflaterOutputStream(packed))) {
                out.writeByte(10);
                out.writeUTF("");
                compound(out, e.getValue());
            }
            int at = 2 + body.size() / 4096, sectors = (packed.size() + 5 + 4095) / 4096;
            header.putInt(4 * e.getKey(), at << 8 | sectors);
            header.putInt(4096 + 4 * e.getKey(), stamp);
            body.write(ByteBuffer.allocate(5).putInt(packed.size() + 1).put((byte) 2).array());
            packed.writeTo(body);
            body.write(new byte[sectors * 4096 - 5 - packed.size()]);
        }
        Files.createDirectories(file.getParent());
        try (var out = Files.newOutputStream(file)) {
            out.write(header.array());
            body.writeTo(out);
        }
    }

    private static void compound(DataOutputStream out, Map<?, ?> map) throws IOException {
        for (var e : map.entrySet()) {
            out.writeByte(type(e.getValue()));
            out.writeUTF((String) e.getKey());
            value(out, e.getValue());
        }
        out.writeByte(0);
    }

    private static int type(Object o) {
        return switch (o) {
            case Byte b -> 1;
            case Integer i -> 3;
            case Long l -> 4;
            case Double d -> 6;
            case String s -> 8;
            case List<?> l -> 9;
            case Map<?, ?> m -> 10;
            case int[] a -> 11;
            case long[] a -> 12;
            default -> throw new IllegalArgumentException(o.getClass().getName());
        };
    }

    private static void value(DataOutputStream out, Object o) throws IOException {
        switch (o) {
            case Byte b -> out.writeByte(b);
            case Integer i -> out.writeInt(i);
            case Long l -> out.writeLong(l);
            case Double d -> out.writeDouble(d);
            case String s -> out.writeUTF(s);
            case List<?> l -> {
                out.writeByte(l.isEmpty() ? 0 : type(l.getFirst()));
                out.writeInt(l.size());
                for (Object v : l) value(out, v);
            }
            case Map<?, ?> m -> compound(out, m);
            case int[] a -> {
                out.writeInt(a.length);
                for (int i : a) out.writeInt(i);
            }
            case long[] a -> {
                out.writeInt(a.length);
                for (long i : a) out.writeLong(i);
            }
            default -> throw new IllegalArgumentException();
        }
    }
}
