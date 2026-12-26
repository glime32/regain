package regain;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PictureTest {

    private static Survey world(int[]... tiles) {
        Survey s = new Survey(Path.of("."), "minecraft:overworld", "overworld", 0);
        for (int[] t : tiles) {
            Survey.Tile tile = new Survey.Tile();
            for (int i = 0; i < t[2]; i++) tile.why[i] = Survey.Why.FREE;
            s.tiles().put(Survey.key(t[0], t[1]), tile);
        }
        return s;
    }

    @Test
    void aTripFarAwayDoesNotShrinkThePicture() {
        assertEquals(new Box(-32, 0, 95, 31), Picture.frame(world(new int[]{-1, 0, 1024}, new int[]{2, 0, 1024}, new int[]{40_000, -9, 1024})));
        assertEquals(new Box(0, 0, 0, 0), Picture.frame(world()));
    }

    @Test
    void oneBuildIsSeenFromAnyHeight() {
        Survey s = world(new int[]{0, 0, 1024}, new int[]{4, 4, 1024}, new int[]{8, 8, 1024}, new int[]{12, 12, 1024}, new int[]{16, 16, 1024});
        s.tiles().get(Survey.key(4, 4)).why[500] = Survey.Why.BUILT;
        var image = Picture.draw(s, Picture.MAP);
        assertEquals(128, image.getWidth());
        int seen = 0;
        for (int x = 0; x < 128; x++) for (int y = 0; y < 128; y++) if ((image.getRGB(x, y) & 0xFFFFFF) == Picture.colour(Survey.Why.BUILT)) seen++;
        assertEquals(1, seen);
        assertEquals(1, Picture.draw(world(), Picture.FILE).getWidth() / 8);
    }
}
