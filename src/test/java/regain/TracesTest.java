package regain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TracesTest {

    private final Traces traces = new Traces(List.of("minecraft:sculk_vein", "Mod_Stone"));

    private String find(Map<String, Object> chunk, Object... entities) {
        return traces.find(chunk, Map.of("Entities", List.of(entities)), "overworld");
    }

    private static Map<String, Object> land(Object... palette) {
        return Worlds.chunk(0, 0, 0, palette);
    }

    private static Map<String, Object> in(String structure, Object... palette) {
        var c = land(palette);
        c.put("structures", Map.of("References", Map.of("minecraft:" + structure, new long[]{1}), "starts", Map.of()));
        return c;
    }

    private static Map<String, Object> with(Map<String, Object> chunk, Map<String, Object> blockEntity) {
        chunk.put("block_entities", List.of(blockEntity));
        return chunk;
    }

    @Test
    void blocks() {
        assertNull(find(land("minecraft:stone", "minecraft:grass_block", "minecraft:oak_log")));
        assertEquals("torch", find(land("minecraft:stone", "minecraft:torch")));
        assertEquals("somebody:thing", find(land("somebody:thing")));
        assertNull(find(land("minecraft:mod_stone")), "listed in config.yml");
        assertEquals("cobblestone", traces.find(land("minecraft:cobblestone"), Map.of(), "the_end"));
        assertEquals("end_gateway", traces.find(land("minecraft:end_gateway"), Map.of(), "the_end"));
    }

    @Test
    void everyWayToWriteABlock() {
        for (String key : List.of("id", "Name", "")) assertEquals("torch", find(land(Map.of(key, "minecraft:torch"))), key);
        assertNull(find(land(Map.of("Name", "minecraft:grass"))), "short_grass before 1.20.3");
        assertNull(find(in("mineshaft", Map.of("Name", "minecraft:chain"))), "iron_chain before 1.21.9");
        for (String key : List.of("properties", "Properties")) {
            assertNull(find(land(Map.of("id", "minecraft:oak_leaves", key, Map.of("persistent", "false")))));
            assertEquals("oak_leaves", find(land(Map.of("id", "minecraft:oak_leaves", key, Map.of("persistent", "true")))));
        }
    }

    @Test
    void structuresBringTheirOwnBlocks() {
        assertNull(find(in("village_plains", "minecraft:oak_door", "minecraft:yellow_bed")));
        assertEquals("oak_door", find(land("minecraft:oak_door")));
        assertEquals("nether_portal", find(in("ruined_portal", "minecraft:nether_portal")));
        assertEquals("beacon", find(in("village_plains", "minecraft:beacon")));
        assertEquals("oak_door", find(in("somebody:castle", "minecraft:oak_door")));
    }

    @Test
    void chests() {
        var item = Map.of("id", "minecraft:diamond");
        assertNull(find(with(land("minecraft:chest"), Map.of("id", "minecraft:chest", "LootTable", "minecraft:chests/simple_dungeon"))));
        assertEquals("chest", find(with(land("minecraft:chest"), Map.of("id", "minecraft:chest", "Items", List.of()))));
        assertNull(find(with(in("village_plains", "minecraft:chest"), Map.of("id", "minecraft:chest", "Items", List.of()))));
        assertEquals("chest", find(with(in("village_plains", "minecraft:chest"), Map.of("id", "minecraft:chest", "Items", List.of(item)))));
        assertNull(find(with(in("igloo", "minecraft:brewing_stand"), Map.of("id", "minecraft:brewing_stand", "Items", List.of(item)))));
    }

    @Test
    void entities() {
        assertNull(find(land(), Map.of("id", "minecraft:cow"), Map.of("id", "minecraft:arrow", "Owner", new int[4])));
        assertEquals("wolf", find(land(), Map.of("id", "minecraft:wolf", "Owner", new int[4])));
        assertEquals("cow", find(land(), Map.of("id", "minecraft:cow", "CustomName", "Marguerite")));
        assertEquals("oak_boat", find(land(), Map.of("id", "minecraft:oak_boat")));
        assertEquals("trident", find(land(), Map.of("id", "minecraft:trident", "Owner", new int[4], "pickup", (byte) 1)));
        assertNull(find(land(), Map.of("id", "minecraft:trident", "Owner", new int[4], "pickup", (byte) 0)));
        assertEquals("cat", find(land(), Map.of("id", "minecraft:pig", "Passengers", List.of(Map.of("id", "minecraft:cat", "Owner", new int[4])))));
        assertNull(find(in("mineshaft"), Map.of("id", "minecraft:chest_minecart", "LootTable", "x")));
        assertEquals("chest_minecart", find(in("mineshaft"), Map.of("id", "minecraft:chest_minecart", "Items", List.of(Map.of("id", "minecraft:coal")))));
        assertNull(find(in("end_city"), Map.of("id", "minecraft:item_frame")));
        assertEquals("item_frame", find(land(), Map.of("id", "minecraft:item_frame")));
    }
}
