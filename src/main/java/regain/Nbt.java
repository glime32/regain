package regain;

import java.io.DataInput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reads Minecraft's binary tags as plain maps and lists. Byte and long arrays, most of the weight, come out as null. */
final class Nbt {

    private static final int DEEPEST = 512;

    private Nbt() {
    }

    static Map<String, Object> read(DataInput in) throws IOException {
        if (in.readByte() != 10) throw new IOException("not a compound");
        in.skipBytes(in.readUnsignedShort());
        return compound(in, 0);
    }

    private static Map<String, Object> compound(DataInput in, int depth) throws IOException {
        if (depth > DEEPEST) throw new IOException("too deep");
        Map<String, Object> map = new HashMap<>();
        for (byte type = in.readByte(); type != 0; type = in.readByte()) {
            String name = in.readUTF();
            map.put(name, value(in, type, depth));
        }
        return map;
    }

    private static Object value(DataInput in, byte type, int depth) throws IOException {
        return switch (type) {
            case 1 -> in.readByte();
            case 2 -> in.readShort();
            case 3 -> in.readInt();
            case 4 -> in.readLong();
            case 5 -> in.readFloat();
            case 6 -> in.readDouble();
            case 7 -> skip(in, 1);
            case 8 -> in.readUTF();
            case 9 -> list(in, depth + 1);
            case 10 -> compound(in, depth + 1);
            case 11 -> ints(in);
            case 12 -> skip(in, 8);
            default -> throw new IOException("unknown tag " + type);
        };
    }

    private static List<Object> list(DataInput in, int depth) throws IOException {
        if (depth > DEEPEST) throw new IOException("too deep");
        byte type = in.readByte();
        int size = in.readInt();
        if (type == 0) return List.of();
        List<Object> list = new ArrayList<>(Math.clamp(size, 0, 64));
        for (int i = 0; i < size; i++) list.add(value(in, type, depth));
        return list;
    }

    private static int[] ints(DataInput in) throws IOException {
        int size = in.readInt();
        if (size < 0 || size > 1 << 20) throw new IOException("array of " + size);
        int[] array = new int[size];
        for (int i = 0; i < size; i++) array[i] = in.readInt();
        return array;
    }

    private static Object skip(DataInput in, int width) throws IOException {
        long left = (long) in.readInt() * width;
        while (left > 0) {
            int n = in.skipBytes((int) Math.min(left, 1 << 20));
            if (n == 0) {
                in.readByte();
                n = 1;
            }
            left -= n;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    static List<?> list(Object o) {
        return o instanceof List<?> l ? l : List.of();
    }

    static long number(Object o) {
        return o instanceof Number n ? n.longValue() : 0;
    }
}
