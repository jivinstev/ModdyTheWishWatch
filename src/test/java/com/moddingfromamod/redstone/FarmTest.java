package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The farm's field and adoption on a fake world (natural ground y <= -61, air above, his blocks by id). */
class FarmTest {

    static final RsPos AT = new RsPos(0, -61, 0);

    static WorldView world(Map<RsPos, String> his) {
        return new WorldView() {
            @Override
            public Kind kind(RsPos p) {
                String id = his.get(p);
                if (id != null) {
                    return id.equals("minecraft:water") ? Kind.FLUID : id.equals("minecraft:stone_bricks") ? Kind.SOLID
                            : Kind.OTHER;
                }
                return p.y() <= -61 ? Kind.NATURAL : Kind.AIR;
            }

            @Override
            public String blockId(RsPos p) {
                String id = his.get(p);
                return id != null ? id : p.y() <= -61 ? "minecraft:dirt" : "minecraft:air";
            }
        };
    }

    @Test
    void cropsAreNamedAsAChildSaysThem() {
        assertEquals(Farm.Crop.CARROTS, Farm.crop("carrot"));
        assertEquals(Farm.Crop.CARROTS, Farm.crop("minecraft:carrots"));
        assertEquals(Farm.Crop.SUGAR_CANE, Farm.crop("sugar cane"));
        assertEquals(Farm.Crop.MELON, Farm.crop("melons"));
        assertEquals(Farm.Crop.PUMPKIN, Farm.crop("pumpkin"));
        assertEquals(Farm.Crop.BAMBOO, Farm.crop("bamboo"));
        assertEquals(Farm.Crop.POTATOES, Farm.crop("potato"));
        assertNull(Farm.crop("diamonds"));
    }

    @Test
    void aNewFieldIsTwoRowsEitherSideOfWaterWithAChestAtItsEnd() {
        for (RsDir in : RsDir.values()) {
            Farm.Plan p = Farm.field(world(Map.of()), AT, in, Farm.Crop.WHEAT, 7, false);
            assertTrue(p.ok(), p.why());
            assertFalse(p.adopted());
            assertEquals(14, p.plants().size());
            assertEquals(7, p.cells().stream().filter(c -> c.block().equals("minecraft:water")).count());
            assertEquals(14, p.cells().stream().filter(c -> c.block().equals("minecraft:farmland")).count());
            assertEquals(14, p.cells().stream().filter(c -> c.block().equals("minecraft:wheat")).count());
            assertTrue(p.cells().stream().anyMatch(c -> c.block().equals("minecraft:hopper")
                    && c.pos().equals(p.chest().up(1))));
            assertNull(p.lever());
            // every plant has water within 4 (the soil stays wet)
            for (RsPos pl : p.plants()) {
                assertTrue(p.cells().stream().anyMatch(c -> c.block().equals("minecraft:water")
                        && Math.abs(c.pos().x() - pl.x()) <= 4 && Math.abs(c.pos().z() - pl.z()) <= 4));
            }
        }
    }

    @Test
    void pumpkinsHaveBareDirtBesideEachStemForTheFruit() {
        Farm.Plan p = Farm.field(world(Map.of()), AT, RsDir.NORTH, Farm.Crop.PUMPKIN, 5, true);
        assertTrue(p.ok(), p.why());
        assertEquals(10, p.plants().size());
        assertEquals(10, p.cells().stream().filter(c -> c.block().equals("minecraft:dirt")).count());
        assertNotNull(p.lever());
        assertTrue(p.cells().stream().anyMatch(c -> c.block().equals("minecraft:lever") && c.pos().equals(p.lever())));
    }

    @Test
    void aFieldNeverGoesOnHisFloor() {
        Map<RsPos, String> floor = new HashMap<>();
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) {
                floor.put(new RsPos(x, -61, z), "minecraft:stone_bricks");
            }
        }
        Farm.Plan p = Farm.field(world(floor), AT, RsDir.NORTH, Farm.Crop.WHEAT, 7, false);
        assertFalse(p.ok());
    }

    @Test
    void hisEmptyFarmlandIsSownWithWhatHeAskedFor() {
        Map<RsPos, String> his = new HashMap<>();
        for (int x = 1; x <= 3; x++) {
            for (int z = 1; z <= 3; z++) {
                his.put(new RsPos(x, -61, z), "minecraft:farmland");
            }
        }
        Farm.Plan p = Farm.adopt(world(his), AT, Farm.Crop.CARROTS, true);
        assertNotNull(p);
        assertTrue(p.ok(), p.why());
        assertEquals(9, p.plants().size());
        assertEquals(9, p.cells().stream().filter(c -> c.block().equals("minecraft:carrots")).count());
        assertNotNull(p.lever());
        assertFalse(his.containsKey(p.chest().up(-1)) && p.plants().contains(p.chest()), "the chest is not on a plot");
        // a stalk is never sown on farmland
        assertNull(Farm.adopt(world(his), AT, Farm.Crop.SUGAR_CANE, false));
    }

    @Test
    void hisWholeFieldIsSownEvenPastWhereHeStands() {
        Map<RsPos, String> his = new HashMap<>();
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 2; z++) {
                his.put(new RsPos(x, -61, z), "minecraft:farmland");
            }
        }
        Farm.Plan p = Farm.adopt(world(his), AT, null, false);
        assertNotNull(p);
        assertEquals(30, p.plants().size(), "every plot, the far end too, or it dries to dirt");
        assertTrue(p.plants().contains(new RsPos(15, -60, 2)));
    }

    @Test
    void hisOwnCaneIsAdoptedByItsBottomsWithAChestBeside() {
        Map<RsPos, String> his = new HashMap<>();
        for (int i = 0; i < 4; i++) {
            his.put(new RsPos(2 + i, -61, -3), "minecraft:water");
            his.put(new RsPos(2 + i, -60, -2), "minecraft:sugar_cane");
            his.put(new RsPos(2 + i, -59, -2), "minecraft:sugar_cane");   // grown: one plant, counted once
        }
        his.put(new RsPos(-2, -60, 1), "minecraft:wheat");
        Farm.Plan p = Farm.adopt(world(his), AT, null, false);
        assertNotNull(p);
        assertTrue(p.ok(), p.why());
        assertTrue(p.adopted());
        assertEquals(Farm.Crop.SUGAR_CANE, p.crop(), "the crop he has most of");
        assertEquals(4, p.plants().size());
        assertTrue(p.plants().stream().allMatch(x -> x.y() == -60));
        assertFalse(his.containsKey(p.chest()), "the chest stands in air, never on his things");
        assertEquals(2, p.cells().size(), "a chest and its hopper: nothing of his is replaced");
        // asking for wheat takes the wheat
        Farm.Plan w = Farm.adopt(world(his), AT, Farm.Crop.WHEAT, false);
        assertEquals(1, w.plants().size());
        // nothing planted: nothing to adopt
        assertNull(Farm.adopt(world(Map.of()), AT, null, false));
        assertEquals(Set.of(), Set.copyOf(Farm.adopt(world(his), AT, null, false).cells().stream()
                .map(RsCell::pos).filter(his::containsKey).toList()));
    }
}
