package regain;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * One step of the work, in a process that somebody else kills: Crash scan|remove|undo|sum WORLD KIND SCAN REMOVED
 * sum prints one digest for every chunk of the folder, saved second and contents included.
 */
public final class Crash {

    public static void main(String[] a) throws Exception {
        Path world = Path.of(a[1]), scan = Path.of(a[3]), removed = Path.of(a[4]);
        long start = System.nanoTime();
        switch (a[0]) {
            case "scan" -> {
                Survey s = new Survey(world, "minecraft:" + a[2], a[2], System.currentTimeMillis());
                s.scan(new Traces(List.of()), new Settings(5, 2, 10, Map.of(), List.of()), List.of(), List.of(), d -> {
                }, () -> false);
                s.save(scan);
                System.out.println("libres : " + s.count(Survey.Why.FREE));
            }
            case "remove" -> {
                Removal r = new Removal(removed, Logger.getGlobal());
                r.remove(Survey.load(scan), List.of());
                System.out.println("fini, de côté : " + r.size()[0] + ", gardés " + r.kept + ", " + (System.nanoTime() - start) / 1_000_000 + " ms");
            }
            case "undo" -> {
                Removal r = new Removal(removed, Logger.getGlobal());
                r.undo(world, a[2], new Traces(List.of()), 5, List.of());
                System.out.println("fini, gardés " + r.kept + ", " + (System.nanoTime() - start) / 1_000_000 + " ms");
            }
            case "sum" -> {
                MessageDigest all = MessageDigest.getInstance("SHA-256");
                int chunks = 0;
                for (String part : List.of("entities", "poi", "region")) {
                    if (!Files.isDirectory(world.resolve(part))) continue;
                    List<Path> files;
                    try (var list = Files.list(world.resolve(part))) {
                        files = list.filter(f -> RegionFile.position(f) != null).sorted().toList();
                    }
                    for (Path f : files) {
                        RegionFile region = RegionFile.open(f);
                        for (int i = 0; region != null && i < RegionFile.CHUNKS; i++) {
                            if (!region.has(i)) continue;
                            chunks++;
                            all.update((part + f.getFileName() + i + " " + region.stamp(i)).getBytes());
                            all.update(region.raw(i));
                        }
                    }
                }
                System.out.println(chunks + " " + HexFormat.of().formatHex(all.digest()));
            }
        }
    }
}
