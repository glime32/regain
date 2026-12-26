package regain;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipFile;

/**
 * Writes natural.txt. Learn SERVER_JAR DIMENSIONS_FOLDER...
 * The jar gives the plans of the structures. The worlds give everything else, from the chunks no player ever came near.
 * How many chunks each block was seen in goes to the error output, to be read before the list is trusted.
 */
public final class Learn {

    private record Seen(String dimension, Set<String> structures, Set<String> names) {
    }

    private static final List<String> DIMENSIONS = List.of("overworld", "the_nether", "the_end");
    /** Seen a few times outside of any structure: a structure the world forgot to write down, never the land itself. */
    private static final Pattern MADE = Pattern.compile(".*(planks|bricks|stairs|_slab|fence|door|_carpet|_wall|_bed|_sign|_banner|wool|lamp|_plate)"
            + "|lectern|bookshelf|iron_bars|cauldron|barrel|ladder|lever|cobweb|cobbled_deepslate|.*!|@.*|air|null");
    private static final Set<String> NOT_MADE = Set.of("sandstone_slab", "moss_carpet", "pale_moss_carpet");
    /** Made when a player goes through, or worth keeping whoever made it. */
    private static final Set<String> NEVER = Set.of("end_gateway", "end_portal", "nether_portal", "dragon_egg", "jigsaw", "structure_block", "structure_void");
    /** Entities that count as brought by a player, unless the structure has some. */
    private static final Pattern KNOWN_ENTITY = Pattern.compile("@(armor_stand|painting|item_frame|glow_item_frame|end_crystal|.*minecart|.*boat)");

    public static void main(String[] args) throws IOException {
        Map<Seen, Integer> times = new ConcurrentHashMap<>();
        for (String folder : List.of(args).subList(1, args.length))
            for (String dimension : DIMENSIONS) {
                Path at = Path.of(folder, dimension, "region");
                if (!Files.isDirectory(at)) continue;
                try (var files = Files.list(at)) {
                    files.toList().parallelStream().filter(f -> RegionFile.position(f) != null).forEach(f -> read(f, dimension, times));
                }
            }

        Map<String, Map<String, Integer>> land = new TreeMap<>(), found = new TreeMap<>();
        Map<String, Integer> alone = new TreeMap<>();
        times.forEach((s, n) -> {
            if (s.structures.isEmpty())
                for (String name : s.names) if (NOT_MADE.contains(name) || !MADE.matcher(name).matches()) count(land, s.dimension, name, n);
            if (s.structures.size() == 1) alone.merge(s.structures.iterator().next(), n, Integer::sum);
        });
        // the pillars of the dragon, on an island Regain never touches. Elsewhere in the End, obsidian is a player's
        if (land.containsKey("the_end")) land.get("the_end").keySet().removeAll(Set.of("obsidian", "bedrock", "fire"));
        for (String d : DIMENSIONS) for (String name : List.of("air", "cave_air", "void_air")) count(land, d, name, 1);
        for (var e : plans(args[0]).entrySet()) for (String name : e.getValue()) count(found, e.getKey(), name, 0);
        times.forEach((s, n) -> {
            if (s.structures.size() == 1) for (String name : s.names) if (!land.get(s.dimension).containsKey(name)) count(found, s.structures.iterator().next(), name, n);
        });
        // several structures in one chunk: what none of them has alone belongs to the one seen alone the least
        Map<String, Map<String, Integer>> shared = new TreeMap<>();
        times.forEach((s, n) -> {
            if (s.structures.size() < 2) return;
            String rare = s.structures.stream().min(Comparator.comparing(x -> alone.getOrDefault(x, 0))).get();
            for (String name : s.names)
                if (!land.get(s.dimension).containsKey(name) && s.structures.stream().noneMatch(x -> found.getOrDefault(x, Map.of()).containsKey(name))) count(shared, rare, name, n);
        });
        shared.forEach((place, names) -> names.forEach((name, n) -> count(found, place, name, n)));
        System.err.println("shared: " + shared);
        // what time does to the land once somebody is near
        for (String name : List.of("fire", "open_eyeblossom")) count(land, "overworld", name, 0);
        for (String village : List.of("desert", "plains", "savanna", "snowy", "taiga"))
            for (String name : List.of("melon", "attached_melon_stem", "pumpkin", "attached_pumpkin_stem")) count(found, "village_" + village, name, 0);
        System.err.println(times.values().stream().mapToInt(i -> i).sum() + " chunks");
        found.putAll(land);
        found.forEach((place, names) -> {
            names.keySet().removeIf(n -> NEVER.contains(n) || n.startsWith("@") && !KNOWN_ENTITY.matcher(n).matches());
            System.err.println(place + ": " + names.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue())
                    .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(" ")));
            System.out.println(place + ": " + String.join(" ", names.keySet()));
        });
    }

    private static void count(Map<String, Map<String, Integer>> found, String place, String name, int times) {
        found.computeIfAbsent(place, p -> new TreeMap<>()).merge(name, times, Integer::sum);
    }

    private static void read(Path file, String dimension, Map<Seen, Integer> times) {
        try {
            RegionFile region = RegionFile.open(file), entities = RegionFile.open(file.getParent().resolveSibling("entities").resolve(file.getFileName()));
            for (int i = 0; region != null && i < RegionFile.CHUNKS; i++) {
                if (!region.has(i) || region.external(i)) continue;
                Map<String, Object> chunk = region.read(i);
                if (!"minecraft:full".equals(chunk.get("Status")) || Nbt.number(chunk.get("InhabitedTime")) > 0) continue;
                Set<String> names = new HashSet<>();
                for (Object section : Nbt.list(chunk.get("sections"))) add(names, Nbt.list(Nbt.map(Nbt.map(section).get("block_states")).get("palette")));
                if (entities != null && entities.has(i))
                    for (Object e : Nbt.list(entities.read(i).get("Entities"))) names.add("@" + Traces.bare((String) Nbt.map(e).get("id")));
                times.merge(new Seen(dimension, Traces.structures(chunk), names), 1, Integer::sum);
            }
        } catch (IOException e) {
            System.err.println(e.getMessage());
        }
    }

    private static void add(Set<String> names, List<?> palette) {
        for (Object state : palette) {
            String name = Traces.name(state);
            names.add(name);
            if (name.endsWith("_leaves") && "true".equals(Traces.property(state, "persistent"))) names.add(name + "!");
        }
    }

    /** Blocks and entities in the plans of the game, by structure. */
    private static Map<String, Set<String>> plans(String jar) throws IOException {
        Map<String, Set<String>> plans = new TreeMap<>();
        try (ZipFile zip = new ZipFile(jar)) {
            String structures = "data/minecraft/worldgen/structure/", templates = "data/minecraft/structure/";
            List<String> ids = zip.stream().map(e -> e.getName()).filter(n -> n.startsWith(structures) && n.endsWith(".json"))
                    .map(n -> n.substring(structures.length(), n.length() - 5)).toList();
            for (var entry : zip.stream().filter(e -> e.getName().startsWith(templates) && e.getName().endsWith(".nbt")).toList()) {
                String[] path = entry.getName().substring(templates.length()).split("/");
                List<String> of = ids.stream().filter(id -> uses(id, path)).toList();
                Set<String> names = new TreeSet<>();
                Map<String, Object> plan;
                try (var in = new DataInputStream(new GZIPInputStream(zip.getInputStream(entry)))) {
                    plan = Nbt.read(in);
                }
                add(names, Nbt.list(plan.get("palette")));
                for (Object palette : Nbt.list(plan.get("palettes"))) add(names, Nbt.list(palette));
                for (Object b : Nbt.list(plan.get("blocks"))) {
                        Map<String, Object> nbt = Nbt.map(Nbt.map(b).get("nbt"));
                        if (nbt.get("final_state") instanceof String s) names.add(Traces.bare(s.split("\\[")[0]));
                        if (!Nbt.list(nbt.get("Items")).isEmpty() && !nbt.containsKey("LootTable")) names.add("#" + Traces.bare(String.valueOf(nbt.get("id"))));
                    }
                for (Object e : Nbt.list(plan.get("entities"))) names.add("@" + Traces.bare(String.valueOf(Nbt.map(Nbt.map(e).get("nbt")).get("id"))));
                if (of.isEmpty()) System.err.println("no structure for " + entry.getName() + " " + names);
                for (String id : of) plans.computeIfAbsent(id, i -> new TreeSet<>()).addAll(names);
            }
        }
        return plans;
    }

    private static boolean uses(String id, String[] path) {
        return switch (path[0]) {
            case "village" -> id.startsWith("village_") && (path[1].equals("common") || path[1].equals("decays") || id.equals("village_" + path[1]));
            case "bastion" -> id.equals("bastion_remnant");
            case "underwater_ruin" -> id.startsWith("ocean_ruin");
            case "woodland_mansion" -> id.equals("mansion");
            case "nether_fossils" -> id.equals("nether_fossil");
            default -> id.startsWith(path[0]);
        };
    }
}
