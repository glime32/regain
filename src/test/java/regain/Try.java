package regain;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/** Scans a copy of a world without a server. Try DIMENSION_FOLDER KIND [PICTURE.png] */
public final class Try {

    public static void main(String[] args) throws Exception {
        Path folder = Path.of(args[0]);
        String world = "minecraft:" + args[1];
        Survey s = new Survey(folder, world, args[1], System.currentTimeMillis());
        long start = System.nanoTime();
        List<Box> areas = Players.places(Players.folder(folder), world, Logger.getGlobal());
        s.scan(new Traces(List.of()), new Settings(5, 2, 10, Map.of(), List.of()), List.of(), areas, d -> {
        }, () -> false);
        double seconds = (System.nanoTime() - start) / 1e9;
        System.out.printf("%d chunks, %.1f s, free %s, files unread %d%n", s.count(), seconds, RegainPlugin.bytes(s.freeBytes()), s.unreadableFiles);
        for (Survey.Why w : Survey.Why.values()) System.out.printf("  %-10s %7d  %s %%%n", w, s.count(w), RegainPlugin.percent(s.count(w), s.count()));
        Map<String, Integer> seen = new HashMap<>();
        s.each((x, z, t, i) -> {
            if (t.detail[i] != null) seen.merge(t.why[i] + " " + t.detail[i], 1, Integer::sum);
        });
        seen.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(40).forEach(e -> System.out.print(e.getKey() + "=" + e.getValue() + " | "));
        System.out.println();
        int[] quick = new int[3];
        for (var e : s.tiles().entrySet()) {
            RegionFile f = RegionFile.open(folder.resolve("region").resolve("r." + (int) (e.getKey() >> 32) + "." + e.getKey().intValue() + ".mca"));
            for (int i = 0; i < RegionFile.CHUNKS; i++) {
                if (e.getValue().why[i] != Survey.Why.BUILT) continue;
                long ticks = Nbt.number(f.read(i).get("InhabitedTime"));
                if (ticks <= 1200) quick[0]++;
                if (ticks <= 6000) quick[1]++;
                quick[2]++;
            }
        }
        System.out.println("traces of a player where nobody stayed: one minute " + quick[0] + ", five minutes " + quick[1] + ", of " + quick[2]);
        if (args.length > 2) {
            Path scan = Files.createTempFile("regain", ".dat");
            s.save(scan);
            System.out.println("scan.dat " + RegainPlugin.bytes(Files.size(scan)) + ", same after reading: " + (Survey.load(scan).count(Survey.Why.FREE) == s.count(Survey.Why.FREE)));
            Files.delete(scan);
            ImageIO.write(Picture.draw(s, Picture.FILE), "png", Path.of(args[2]).toFile());
        }
    }
}
