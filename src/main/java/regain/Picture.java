package regain;

import org.bukkit.entity.Player;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The decisions, seen from above. */
final class Picture {

    static final int MAP = 128, FILE = 2048;
    private static final int EMPTY = 0x1B1D21;
    /** Pieces less than this many region files apart are shown together. */
    private static final int GAP = 4;

    private Picture() {
    }

    static int colour(Survey.Why why) {
        return switch (why) {
            case FREE -> 0x5DA447;
            case BUILT -> 0xF2A33A;
            case LIVED -> 0xE5D98B;
            case BESIDE -> 0x9A6A2F;
            case CLAIMED, AREA -> 0x5B8FD9;
            case RECENT, UNREADABLE -> 0x8A8D93;
        };
    }

    /** At most this many pixels a side. A build always shows, however small it gets; the rest goes to the most common. */
    static BufferedImage draw(Survey survey, int side) {
        Box b = frame(survey);
        int width = b.x2() - b.x1() + 1, height = b.z2() - b.z1() + 1, longest = Math.max(width, height);
        int step = Math.ceilDiv(longest, side), zoom = Math.clamp(side / longest, 1, 8);
        int w = Math.ceilDiv(width, step), h = Math.ceilDiv(height, step), kinds = Survey.Why.values().length;
        int[] votes = new int[w * h * kinds];
        survey.each((x, z, tile, i) -> {
            if (b.has(x, z)) votes[((z - b.z1()) / step * w + (x - b.x1()) / step) * kinds + tile.why[i].ordinal()]++;
        });
        BufferedImage image = new BufferedImage(side == MAP ? MAP : w * zoom, side == MAP ? MAP : h * zoom, BufferedImage.TYPE_INT_RGB);
        int left = (image.getWidth() - w * zoom) / 2, top = (image.getHeight() - h * zoom) / 2;
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++) {
                int cx = Math.floorDiv(x - left, zoom), cy = Math.floorDiv(y - top, zoom);
                image.setRGB(x, y, cx < 0 || cy < 0 || cx >= w || cy >= h ? EMPTY : pick(votes, (cy * w + cx) * kinds, kinds));
            }
        return image;
    }

    /** Around the largest piece of the world. One trip a million blocks away would leave the rest too small to see. */
    static Box frame(Survey survey) {
        Map<Long, Survey.Tile> left = new HashMap<>(survey.tiles());
        Box best = new Box(0, 0, 0, 0);
        long most = 0;
        while (!left.isEmpty()) {
            Deque<Long> next = new ArrayDeque<>(List.of(left.keySet().iterator().next()));
            int x1 = Integer.MAX_VALUE, z1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, z2 = Integer.MIN_VALUE;
            long chunks = 0;
            while (!next.isEmpty()) {
                long key = next.pop();
                Survey.Tile tile = left.remove(key);
                if (tile == null) continue;
                int rx = (int) (key >> 32), rz = (int) key;
                for (int i = 0; i < RegionFile.CHUNKS; i++) {
                    if (tile.why[i] == null) continue;
                    int x = (rx << 5) + (i & 31), z = (rz << 5) + (i >> 5);
                    x1 = Math.min(x1, x);
                    z1 = Math.min(z1, z);
                    x2 = Math.max(x2, x);
                    z2 = Math.max(z2, z);
                    chunks++;
                }
                for (int x = rx - GAP; x <= rx + GAP; x++)
                    for (int z = rz - GAP; z <= rz + GAP; z++) if (left.containsKey(Survey.key(x, z))) next.push(Survey.key(x, z));
            }
            if (chunks > most) {
                most = chunks;
                best = new Box(x1, z1, x2, z2);
            }
        }
        return best;
    }

    private static int pick(int[] votes, int at, int kinds) {
        if (votes[at + Survey.Why.BUILT.ordinal()] > 0) return colour(Survey.Why.BUILT);
        int best = -1;
        for (int k = 0; k < kinds; k++) if (votes[at + k] > 0 && (best < 0 || votes[at + k] > votes[at + best])) best = k;
        return best < 0 ? EMPTY : colour(Survey.Why.values()[best]);
    }

    /** Shows one image on a map, drawn once for everybody. */
    static final class Renderer extends MapRenderer {

        private volatile BufferedImage image;

        Renderer(BufferedImage image) {
            this.image = image;
        }

        @Override
        public void render(MapView map, MapCanvas canvas, Player player) {
            BufferedImage now = image;
            if (now == null) return;
            image = null;
            for (int x = 0; x < MAP; x++) for (int y = 0; y < MAP; y++) canvas.setPixelColor(x, y, new Color(now.getRGB(x, y)));
        }
    }
}
