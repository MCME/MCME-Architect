package com.mcmiddleearth.architect.slabSmooth.core;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vines hang, also where they reach the ground, and hold on only to the sides they are on. The other tests use a poppy
 * for a hanging plant, which hangs only with air under it; a vine's block state says more.
 */
class VineTest {

    private static final String AIR = "minecraft:air", GRASS = "minecraft:grass_block[snowy=false]", STONE = "minecraft:stone";
    /** Vines on the block to their west, to their east, and on the block over them. */
    private static final String WEST_VINE = vine("west"), EAST_VINE = vine("east"), CEILING_VINE = vine("up");
    private static final String STAIRS_UP_WEST = "minecraft:stone_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]",
            STAIRS_UP_EAST = "minecraft:stone_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]";
    private static final List<String> PALETTE = List.of(AIR, GRASS, STONE, WEST_VINE, EAST_VINE, CEILING_VINE);
    /** The cliffs: SIZE x HEIGHT x SIZE blocks, the floor's top at y FLOOR and the cliff's at y TOP. */
    private static final int SIZE = 24, HEIGHT = 22, FLOOR = 4, TOP = 17;
    /** The tile size and margin of the tiles run. */
    private static final int TILE = 64, MARGIN = 5;
    /** The octants on a block's east side, the side that a vine to its east is on. */
    private static final int EAST_SIDE = 0b10101010;

    private static Table table;

    @BeforeAll
    static void loadTable() throws Exception {
        table = TestTables.handMade();
    }

    /**
     * On rough cliffs whose vines run down to the ground or to a ledge, every vine block left after the smoothing has a
     * hold: it, or a vine block over it in the same unbroken column, is on a block that was there before and still fills
     * the side the vine is on. A second smoothing of the result leaves none without a hold either. The paths: every
     * direction, with and without a mask that leaves the lowest layers out, and in tiles. With plants keep, every vine stays.
     */
    @Test
    void noVineThatReachesTheGroundLosesItsHold() {
        Options remove = new Options(), keep = new Options();
        keep.set("plants", "keep");
        List<String> loose = new ArrayList<>(), gone = new ArrayList<>(), counts = new ArrayList<>();
        Map<String, Integer> taken = new LinkedHashMap<>(), left = new LinkedHashMap<>(), changed = new LinkedHashMap<>();
        for (long seed = 1; seed <= 4; seed++) {
            int[] before = cliffs(seed);
            assertEquals(List.of(), withoutHold(before, PALETTE, before, PALETTE), "vines without a hold in the scene itself");
            for (Map.Entry<String, Options> plants : Map.of("remove", remove, "keep", keep).entrySet()) {
                for (String mode : List.of("directional", "directional with a mask", "tiles")) {
                    String path = mode + ", plants " + plants.getKey(), label = "cliff " + seed + ", " + path;
                    Smoother.Result once = run(mode, before, PALETTE, plants.getValue());
                    withoutHold(before, PALETTE, once.blocks(), once.palette()).forEach(v -> loose.add(label + ": " + v));
                    Smoother.Result twice = run(mode, once.blocks(), once.palette(), plants.getValue());
                    withoutHold(once.blocks(), once.palette(), twice.blocks(), twice.palette())
                            .forEach(v -> loose.add(label + ", second time: " + v));
                    int had = vines(before, PALETTE), has = vines(once.blocks(), once.palette());
                    if (once.report().plantsRemoved() != had - has) {
                        counts.add(label + ": " + (had - has) + " went, " + once.report().plantsRemoved() + " reported");
                    }
                    taken.merge(path, had - has, Integer::sum);
                    left.merge(path, has, Integer::sum);
                    changed.merge(path, once.report().changedColumns(), Integer::sum);
                    if (plants.getKey().equals("keep") && has != had) {
                        gone.add(label + ": " + (had - has));
                    }
                }
            }
        }
        assertAll(
                () -> assertTrue(changed.values().stream().allMatch(n -> n > 0), "something changed in every path: " + changed),
                () -> assertTrue(taken.get("directional, plants remove") > 0, "vines were taken: " + taken),
                () -> assertTrue(left.values().stream().allMatch(n -> n > 0), "vines were left in every path: " + left),
                () -> assertEquals(List.of(), gone, "plants keep: vines that went"),
                () -> assertEquals(List.of(), counts, "the report counts every vine block that went"),
                () -> assertTrue(loose.isEmpty(), loose.size() + " vine blocks without a hold, such as "
                        + loose.subList(0, Math.min(8, loose.size()))));
    }

    /**
     * A vine down to the ground on the east face of a plateau. The block it is on belongs to no direction but the east
     * walls, which face the vine and apply the plants option to it. Without the vine, the tops have the plateau's edge.
     */
    @Test
    void aBlockWithAVineToTheGroundBesideItBelongsOnlyToTheWallFacingIt() {
        int w = 14, h = 12, l = 9;
        int[] bare = new int[w * h * l];
        for (int z = 0; z < l; z++) {
            for (int x = 0; x < w; x++) {
                for (int y = 0; y <= (x <= 7 ? 6 : 4); y++) {
                    bare[(y * l + z) * w + x] = PALETTE.indexOf(STONE);
                }
            }
        }
        int[] vine = bare.clone();
        for (int y = 5; y <= 6; y++) {
            vine[(y * l + 4) * w + 8] = PALETTE.indexOf(WEST_VINE);
        }
        int edge = (6 * l + 4) * w + 7;
        byte without = Directional.owners(new Directional.World(bare, h, l, w, PALETTE, table), new Options())[edge];
        byte with = Directional.owners(new Directional.World(vine, h, l, w, PALETTE, table), new Options())[edge];
        assertAll(
                () -> assertEquals(Directional.UP, without, "without the vine"),
                () -> assertTrue(with == Directional.EAST || with == -1, "with a vine east of it: direction " + with));
    }

    /**
     * A vine down to the ground at the foot of a cliff, on the cliff to its west, and a step of one block on its other
     * side. The vine isn't on the step, so the tops have the step's edge, as without the vine, in both smoothers; and
     * they smooth it without taking the vine.
     */
    @Test
    void aStepThatAVineIsNotOnIsSmoothedAsUsual() {
        int w = 14, h = 16, l = 9;
        int[] bare = new int[w * h * l];
        for (int z = 0; z < l; z++) {
            for (int x = 0; x < w; x++) {
                int top = x <= 3 ? 12 : x == 4 ? 4 : 5 + (x - 5) / 2;
                for (int y = 0; y <= top; y++) {
                    bare[(y * l + z) * w + x] = PALETTE.indexOf(y == top ? GRASS : STONE);
                }
            }
        }
        int[] vine = bare.clone();
        for (int y = 5; y <= 12; y++) {
            vine[(y * l + 4) * w + 4] = PALETTE.indexOf(WEST_VINE);
        }
        int step = (5 * l + 4) * w + 5;
        Options cut = new Options();
        cut.set("mode", "cut");
        byte without = Directional.owners(new Directional.World(bare, h, l, w, PALETTE, table), cut)[step];
        byte with = Directional.owners(new Directional.World(vine, h, l, w, PALETTE, table), cut)[step];
        Smoother.Result top = Smoother.smooth(vine, h, l, w, PALETTE, table, cut, null, null);
        Smoother.Result topBare = Smoother.smooth(bare, h, l, w, PALETTE, table, cut, null, null);
        assertAll(
                () -> assertEquals(Directional.UP, without, "without the vine"),
                () -> assertEquals(without, with, "with the vine"),
                () -> assertNotEquals(GRASS, topBare.palette().get(topBare.blocks()[step]), "tops only, without the vine"),
                () -> assertNotEquals(GRASS, top.palette().get(top.blocks()[step]), "tops only, with the vine"),
                () -> assertEquals(8, vines(top.blocks(), top.palette()), "tops only: the vine"));
    }

    /**
     * Three vine blocks under one another, with stone to the north of the lower two. Vines that are on their west side
     * don't hold on to it, nor does a vine that is only on the block over it: they all hang from the first. A vine that
     * is on its west side, with stone there, holds. A bare "minecraft:vine", which names no side, holds on any. A piece
     * holds a vine only where it fills the whole side the vine is on, as in the game: a slab doesn't.
     */
    @Test
    void aVineHoldsOnlyOnTheSidesItIsOn() {
        assertAll(
                () -> assertEquals(2, hangingUnderTheFirst(WEST_VINE, STONE, false), "on the west, stone to the north"),
                () -> assertEquals(2, hangingUnderTheFirst(CEILING_VINE, STONE, false), "on the block over it, stone to the north"),
                () -> assertEquals(0, hangingUnderTheFirst(WEST_VINE, STONE, true), "on the west, stone to the west"),
                () -> assertEquals(0, hangingUnderTheFirst("minecraft:vine", STONE, false), "no side named, stone to the north"),
                () -> assertEquals(2, hangingUnderTheFirst(WEST_VINE, "minecraft:stone_slab[type=bottom,waterlogged=false]", true),
                        "on the west, a slab to the west"),
                () -> assertEquals(2, hangingUnderTheFirst(WEST_VINE, STAIRS_UP_WEST, true),
                        "on the west, stairs to the west with their low half to the vine"),
                () -> assertEquals(0, hangingUnderTheFirst(WEST_VINE, STAIRS_UP_EAST, true),
                        "on the west, stairs to the west with their high half to the vine"),
                () -> assertEquals(0, hangingUnderTheFirst(WEST_VINE, "minecraft:oak_log[axis=y]", true),
                        "on the west, a log to the west"));
    }

    private static int hangingUnderTheFirst(String vine, String block, boolean stoneToTheWest) {
        int size = 3, h = 5;
        List<String> palette = List.of(AIR, block, vine);
        int[] blocks = new int[size * size * h];
        for (int y = 1; y <= 3; y++) {
            int middle = (y * size + 1) * size + 1;
            blocks[middle] = 2;
            if (y < 3) {
                blocks[stoneToTheWest ? middle - 1 : middle - size] = 1;
            }
        }
        Directional.World world = new Directional.World(blocks, h, size, size, palette, table);
        return world.hangingUnder((3 * size + 1) * size + 1);
    }

    /**
     * The tops-only smoother, only cutting: a grass slope with steps of one block, and a vine one block high on a step,
     * down to the ground before it. The step's block keeps its shape; without the vine it is cut.
     */
    @Test
    void theTopOnlySmootherKeepsTheStepAVineOnTheGroundIsOn() {
        int w = 14, h = 12, l = 9;
        int[] bare = new int[w * h * l];
        for (int z = 0; z < l; z++) {
            for (int x = 0; x < w; x++) {
                for (int y = 0; y <= 3 + Math.max(0, x - 3) / 2; y++) {
                    bare[(y * l + z) * w + x] = PALETTE.indexOf(GRASS);
                }
            }
        }
        int step = (5 * l + 4) * w + 7;
        int[] vine = bare.clone();
        vine[step - 1] = PALETTE.indexOf(EAST_VINE);
        Options cut = new Options();
        cut.set("mode", "cut");
        Smoother.Result without = Smoother.smooth(bare, h, l, w, PALETTE, table, cut, null, null);
        Smoother.Result with = Smoother.smooth(vine, h, l, w, PALETTE, table, cut, null, null);
        assertAll(
                () -> assertNotEquals(GRASS, without.palette().get(without.blocks()[step]), "without the vine"),
                () -> assertEquals(GRASS, with.palette().get(with.blocks()[step]), "with the vine"),
                () -> assertEquals(EAST_VINE, with.palette().get(with.blocks()[step - 1]), "the vine"));
    }

    private static String vine(String side) {
        StringBuilder state = new StringBuilder("minecraft:vine[");
        for (String s : List.of("east", "north", "south", "up", "west")) {
            state.append(s).append('=').append(s.equals(side)).append(s.equals("west") ? "]" : ",");
        }
        return state.toString();
    }

    private static Smoother.Result run(String mode, int[] blocks, List<String> palette, Options opts) {
        boolean[] mask = new boolean[blocks.length];
        for (int i = at(0, FLOOR + 4, 0); i < mask.length; i++) {
            mask[i] = true;
        }
        return mode.equals("tiles")
                ? Tiles.smooth(blocks, HEIGHT, SIZE, SIZE, palette, table, opts, null, TILE, MARGIN, null)
                : Directional.smooth(blocks, HEIGHT, SIZE, SIZE, palette, table, opts,
                        mode.equals("directional") ? null : mask, null);
    }

    /**
     * Stone up to y TOP with grass on top, west of a face that runs along z and faces east, over a floor with its top at
     * y FLOOR. The face's depth changes every two layers and every two rows of z, by 0 to 3 blocks, so it has ledges,
     * recesses and corners. In two of every three rows a vine is on the face's top block and runs down from there to the
     * first block that isn't air: a ledge or the floor.
     */
    private static int[] cliffs(long seed) {
        SplittableRandom rng = new SplittableRandom(seed);
        int[] blocks = new int[HEIGHT * SIZE * SIZE];
        int[][] depth = new int[HEIGHT / 2][SIZE / 2];
        for (int[] layer : depth) {
            for (int z = 0; z < layer.length; z++) {
                layer[z] = 8 + rng.nextInt(4);
            }
        }
        for (int z = 0; z < SIZE; z++) {
            for (int y = 0; y <= TOP; y++) {
                for (int x = 0; x < (y <= FLOOR ? SIZE : depth[y / 2][z / 2]); x++) {
                    blocks[at(x, y, z)] = PALETTE.indexOf(y == TOP ? GRASS : STONE);
                }
            }
            if (z % 3 != 0) {
                int x = depth[TOP / 2][z / 2];
                for (int y = TOP; blocks[at(x, y, z)] == 0; y--) {
                    blocks[at(x, y, z)] = PALETTE.indexOf(WEST_VINE);
                }
            }
        }
        return blocks;
    }

    /**
     * The vine blocks of the result with no hold: neither they nor a vine block over them, up to the first block that
     * isn't a vine, have a block to their west that was solid before and fills the whole side the vine is on.
     */
    private static List<String> withoutHold(int[] before, List<String> paletteBefore, int[] after, List<String> paletteAfter) {
        List<String> out = new ArrayList<>();
        for (int z = 0; z < SIZE; z++) {
            for (int x = 1; x < SIZE; x++) {
                boolean held = false;
                for (int y = HEIGHT - 1; y >= 0; y--) {
                    if (!WEST_VINE.equals(paletteAfter.get(after[at(x, y, z)]))) {
                        held = false;
                        continue;
                    }
                    int had = table.kind3(paletteBefore.get(before[at(x - 1, y, z)])).mask();
                    int has = table.kind3(paletteAfter.get(after[at(x - 1, y, z)])).mask();
                    held |= had != 0 && (has & EAST_SIDE) == EAST_SIDE;
                    if (!held) {
                        out.add(x + "," + y + "," + z + " behind it " + paletteAfter.get(after[at(x - 1, y, z)]));
                    }
                }
            }
        }
        return out;
    }

    private static int vines(int[] blocks, List<String> palette) {
        int count = 0;
        for (int b : blocks) {
            count += palette.get(b).startsWith("minecraft:vine") ? 1 : 0;
        }
        return count;
    }

    private static int at(int x, int y, int z) {
        return (y * SIZE + z) * SIZE + x;
    }
}
