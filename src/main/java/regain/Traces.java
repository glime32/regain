package regain;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Looks for what only a player leaves behind. natural.txt lists the blocks the game itself puts in each dimension,
 * and those that come with each structure. Anything else was brought by somebody, a block this version does not know included.
 */
final class Traces {

    private static final Set<String> VEHICLES = Set.of("minecart", "furnace_minecart", "tnt_minecart", "hopper_minecart", "command_block_minecart", "spawner_minecart");
    private static final Set<String> PLACED = Set.of("armor_stand", "painting", "item_frame", "glow_item_frame", "leash_knot", "end_crystal",
            "item_display", "block_display", "text_display", "interaction", "mannequin");
    /** Their owner is whoever shot them, mostly a skeleton or a ghast. */
    private static final Set<String> SHOT = Set.of("arrow", "spectral_arrow", "trident", "fireball", "small_fireball", "dragon_fireball", "wither_skull",
            "shulker_bullet", "firework_rocket", "wind_charge", "breeze_wind_charge", "llama_spit", "snowball", "egg", "evoker_fangs", "area_effect_cloud", "item");
    // blocks the game has renamed since 1.18
    private static final Map<String, String> RENAMED = Map.of("grass", "short_grass", "chain", "iron_chain");

    private final Map<String, Set<String>> natural = new HashMap<>();
    private final Set<String> always = new HashSet<>();

    Traces(Collection<String> added) {
        try (var in = new BufferedReader(new InputStreamReader(Traces.class.getResourceAsStream("/natural.txt"), StandardCharsets.UTF_8))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                String[] parts = line.split(": ", 2);
                if (parts.length == 2) natural.put(parts[0], Set.of(parts[1].split(" ")));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        for (String name : added) always.add(bare(name.trim().toLowerCase()));
    }

    static String bare(String id) {
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }

    /** A chunk saved before 1.18 and never opened since is written another way. */
    static boolean readable(Map<String, Object> chunk) {
        return chunk.get("sections") instanceof List<?> && chunk.containsKey("Status");
    }

    /** What a player left in this chunk, or null. */
    String find(Map<String, Object> chunk, Map<String, Object> entities, String dimension) {
        Set<String> structures = structures(chunk);
        for (Object section : Nbt.list(chunk.get("sections")))
            for (Object state : Nbt.list(Nbt.map(Nbt.map(section).get("block_states")).get("palette"))) {
                String name = name(state);
                if (!isNatural(name, dimension, structures)) return name;
                if (name.endsWith("_leaves") && "true".equals(property(state, "persistent")) && !isNatural(name + "!", dimension, structures)) return name;
            }
        for (Object o : Nbt.list(chunk.get("block_entities"))) {
            Map<String, Object> entity = Nbt.map(o);
            String name = bare(String.valueOf(entity.get("id")));
            if (entity.containsKey("LootTable")) continue;
            if (!Nbt.list(entity.get("Items")).isEmpty() && structures.stream().noneMatch(s -> has(s, "#" + name))) return name;
            // the game never leaves an empty chest of its own: somebody emptied it, or placed it
            boolean chest = name.equals("chest") || name.equals("trapped_chest") || name.equals("barrel");
            if (chest && structures.stream().noneMatch(s -> has(s, name))) return name;
        }
        for (Object o : Nbt.list(entities.get("Entities"))) {
            String trace = entity(Nbt.map(o), structures);
            if (trace != null) return trace;
        }
        return null;
    }

    private String entity(Map<String, Object> entity, Set<String> structures) {
        String name = bare(String.valueOf(entity.get("id")));
        if (entity.containsKey("CustomName") || entity.containsKey("Owner") && !SHOT.contains(name)) return name;
        if (entity.containsKey("leash") && !name.equals("trader_llama")) return name;
        // thrown by a player, who may come back for it
        if (name.equals("trident") && Nbt.number(entity.get("pickup")) == 1) return name;
        if (!Nbt.list(entity.get("Items")).isEmpty() && !entity.containsKey("LootTable")) return name;
        boolean brought = PLACED.contains(name) || VEHICLES.contains(name) || name.endsWith("_boat") || name.endsWith("_raft") || name.equals("boat")
                || name.endsWith("chest_minecart") && !entity.containsKey("LootTable");
        if (brought && structures.stream().noneMatch(s -> has(s, "@" + name))) return name;
        for (Object passenger : Nbt.list(entity.get("Passengers"))) {
            String trace = entity(Nbt.map(passenger), structures);
            if (trace != null) return trace;
        }
        return null;
    }

    private boolean isNatural(String name, String dimension, Set<String> structures) {
        if (always.contains(name) || has(dimension, name)) return true;
        for (String s : structures) if (has(s, name)) return true;
        String now = RENAMED.get(name);
        return now != null && isNatural(now, dimension, structures);
    }

    private boolean has(String place, String name) {
        return natural.getOrDefault(place, Set.of()).contains(name);
    }

    static Set<String> structures(Map<String, Object> chunk) {
        Map<String, Object> s = Nbt.map(chunk.get("structures"));
        Set<String> names = new HashSet<>();
        Nbt.map(s.get("References")).keySet().forEach(n -> names.add(bare(n)));
        Nbt.map(s.get("starts")).forEach((n, start) -> {
            if (!"INVALID".equals(Nbt.map(start).get("id"))) names.add(bare(n));
        });
        return names;
    }

    /** "minecraft:stone", or {id, properties}, or {Name, Properties} before 26.1. A text among compounds is wrapped: {"": "minecraft:stone"}. */
    static String name(Object state) {
        if (state instanceof String s) return bare(s);
        Map<String, Object> m = Nbt.map(state);
        return bare(String.valueOf(m.getOrDefault("id", m.getOrDefault("Name", m.get("")))));
    }

    static String property(Object state, String key) {
        Map<String, Object> m = Nbt.map(state);
        return (String) Nbt.map(m.getOrDefault("properties", m.get("Properties"))).get(key);
    }
}
