package com.mcmiddleearth.architect.slabSmooth.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DirectionalTest {

    private static final String AIR = "minecraft:air", GRASS = "minecraft:grass_block", STONE = "minecraft:stone",
            CHEST = "minecraft:chest[facing=north,type=single,waterlogged=false]",
            LANTERN = "minecraft:lantern[hanging=true,waterlogged=false]", POPPY = "minecraft:poppy";
    /** The small scenes below: W x H x L blocks (x, y, z), as indices into SCENE; the hill is W x H x HILL. */
    private static final int W = 14, H = 12, L = 9, HILL = 14;
    private static final List<String> SCENE = List.of(AIR, GRASS, STONE, CHEST, LANTERN, POPPY);
    private static final String[] DIRECTIONS = {"tops", "undersides", "east walls", "west walls", "south walls",
            "north walls"};

    /** octants.json: masks of the table's states (and derived top slabs and upside-down stairs), read from the
     *  RP-Human pack and the 26.2 client jar by the prototype's model probe. */
    @Test
    void everyPieceHasTheShapeOfItsModel() throws Exception {
        JsonObject probed;
        try (Reader r = new InputStreamReader(getClass().getResourceAsStream("/slabSmooth/octants.json"), StandardCharsets.UTF_8)) {
            probed = JsonParser.parseReader(r).getAsJsonObject();
        }
        Map<String, Integer> byState = new java.util.HashMap<>();
        probed.entrySet().forEach(e -> byState.put(BlockStates.normalize(e.getKey()), e.getValue().getAsInt()));
        Table table = TestTables.handMade();
        int checked = 0;
        for (Table.Material m : table.materials) {
            for (Map.Entry<Integer, String> e : m.shapes.entrySet()) {
                Integer expected = byState.get(BlockStates.normalize(e.getValue()));
                assertNotNull(expected, "not probed: " + e.getValue());
                assertEquals(expected.intValue(), e.getKey().intValue(), m.name + " " + e.getValue());
                assertEquals(e.getKey().intValue(), table.kind3(e.getValue()).mask(), "reads back: " + e.getValue());
                checked++;
            }
        }
        assertTrue(checked > 100, "checked " + checked);
    }

    @Test
    void framesPointOutOfTheirSurfaces() {
        int w = 5, h = 7, l = 6;
        for (int dir = 0; dir < 6; dir++) {
            Directional.Frame f = new Directional.Frame(dir, w, h, l);
            int wd = f.worldDirection();
            int step = Octants.DX[wd] + Octants.DY[wd] * w * l + Octants.DZ[wd] * w;
            assertEquals(step, f.world(1, 2, 1) - f.world(1, 1, 1), "block up, dir " + dir);
            // The frame's upper octant layer lies on the world side "up" points to.
            int upperFrame = 0xF0, upperWorld = f.toWorld(upperFrame);
            int expected = switch (wd) {
                case 0 -> 0xAA;  // east half
                case 1 -> 0x55;
                case 2 -> 0xCC;  // south half
                case 3 -> 0x33;
                case 4 -> 0xF0;
                default -> 0x0F;
            };
            assertEquals(expected, upperWorld, "octants up, dir " + dir);
            for (int m = 0; m < 256; m++) {
                assertEquals(m, f.toFrame(f.toWorld(m)));
            }
        }
    }

    @Test
    void frameWorldAgreesWithMapInEveryDirection() {
        int w = 3, h = 4, l = 5;
        for (int dir = 0; dir < 6; dir++) {
            Directional.Frame f = new Directional.Frame(dir, w, h, l);
            for (int fy = 0; fy < f.fh; fy++) {
                for (int fz = 0; fz < f.fl; fz++) {
                    for (int fx = 0; fx < f.fw; fx++) {
                        int[] p = f.map(fx, fy, fz, w, h, l);
                        assertEquals((p[1] * l + p[2]) * w + p[0], f.world(fx, fy, fz),
                                "dir " + dir + " cell " + fx + "," + fy + "," + fz);
                    }
                }
            }
        }
    }

    /**
     * Brush-style run on the golden hillside, with large ferns on its grass: only blocks in the sphere change, in
     * every direction. Where the sphere ends between a fern's halves, the fern stays whole.
     */
    @Test
    void sphereLimitsChanges() throws Exception {
        GoldenScenes.Scene hillside = GoldenScenes.scene("hillside");
        int h = hillside.height(), l = hillside.length(), w = hillside.width();
        int[] blocks = hillside.blocks().clone();
        List<String> palette = new ArrayList<>(hillside.palette());
        // The brush clicked on the ground in the middle of the slope.
        int cx = w / 2, cz = l / 2, cy = surface(blocks, h, l, w, cx, cz);
        int grass = palette.indexOf("minecraft:grass_block"), lower = palette.size(), upper = lower + 1;
        palette.add("minecraft:large_fern[half=lower]");
        palette.add("minecraft:large_fern[half=upper]");
        for (int z = 0; z < l; z++) {
            for (int x = 0; x < w; x++) {
                int top = surface(blocks, h, l, w, x, z);
                if (blocks[(top * l + z) * w + x] == grass && top + 2 < h) {
                    blocks[((top + 1) * l + z) * w + x] = lower;
                    blocks[((top + 2) * l + z) * w + x] = upper;
                }
            }
        }
        boolean[] inside = new boolean[blocks.length];
        for (int i = 0; i < blocks.length; i++) {
            int x = i % w, z = (i / w) % l, y = i / (w * l);
            inside[i] = (x - cx) * (x - cx) + (y - cy) * (y - cy) + (z - cz) * (z - cz) <= 100;
        }
        Smoother.Result r = Directional.smooth(blocks, h, l, w, palette, TestTables.handMade(), new Options(), inside, null);
        assertTrue(r.report().changedColumns() > 0, "something changed");
        for (int i = 0; i < blocks.length; i++) {
            if (r.blocks()[i] != blocks[i] && !BlockStates.normalize(r.palette().get(r.blocks()[i]))
                    .equals(BlockStates.normalize(palette.get(blocks[i])))) {
                int x = i % w, z = (i / w) % l, y = i / (w * l);
                assertTrue(inside[i], "changed outside the sphere at " + x + "," + y + "," + z);
            }
        }
    }

    /**
     * A one-block crevice that zig-zags sideways and with height, in stone (which has every piece): nothing may
     * close it. Only a plain slab on its floor may go in; no stairs or vertical slabs reaching across.
     */
    @Test
    void tightCrevicesStayOpen() throws Exception {
        int w = 24, h = 26, l = 28;
        List<String> palette = List.of("minecraft:air", "minecraft:stone");
        int[] blocks = new int[w * h * l];
        int[] gap = new int[blocks.length];
        for (int y = 0; y < h; y++) {
            for (int z = 0; z < l; z++) {
                int cx = 11 + (int) Math.round(1.5 * Math.sin(z / 3.0) + 0.8 * Math.sin(y / 2.5));
                for (int x = 0; x < w; x++) {
                    int i = (y * l + z) * w + x;
                    boolean crevice = y >= 4 && y <= 21 && x == cx;
                    blocks[i] = y <= 21 && !crevice ? 1 : 0;
                    gap[i] = crevice ? 1 : 0;
                }
            }
        }
        Smoother.Result r = Directional.smooth(blocks, h, l, w, palette, TestTables.handMade(), new Options(), null, null);
        assertTrue(r.report().changedColumns() > 0);
        Table table = TestTables.handMade();
        for (int i = 0; i < blocks.length; i++) {
            if (gap[i] == 1 && r.blocks()[i] != 0) {
                Table.Kind3 k = table.kind3(r.palette().get(r.blocks()[i]));
                int below = i - w * l;
                assertEquals(Octants.SLAB, k.mask(), "only floor slabs in the crevice: " + r.palette().get(r.blocks()[i]));
                assertTrue(table.kind3(r.palette().get(r.blocks()[below])).mask() == Octants.FULL, "slab on solid ground");
            }
        }
    }

    /**
     * Seen in game: a chest on the edge of a two-block step of grass, with air west of the grass block it stands on.
     * The cell above that block isn't open, so the tops pass leaves the block alone; the west walls pass took it and
     * cut its top half, and the chest floated half a block. A block that holds up something built belongs to no
     * direction, so no pass changes it.
     */
    @Test
    void aBlockUnderABuiltBlockKeepsItsShapeAtACliffEdge() throws Exception {
        Table table = TestTables.handMade();
        int edge = at(5, 6, 4), above = at(5, 7, 4);
        int[] withChest = step();
        withChest[above] = SCENE.indexOf(CHEST);
        Smoother.Result r = smooth(withChest, table);
        assertEquals(GRASS, state(r, edge), "the block under the chest");
        assertEquals(CHEST, state(r, above));
        assertEquals(-1, owners(withChest, table)[edge], "the direction of the block under the chest");

        // Control: without the chest, the same block does change; the tops pass cuts it to a slab.
        assertNotEquals(GRASS, state(smooth(step(), table), edge), "the same block without the chest");
        // And the west walls pass, given the block as it was before this rule, cuts its top half: a side pass would
        // have cut it.
        Directional.World world = new Directional.World(withChest, H, L, W, SCENE, table);
        byte[] owner = Directional.owners(world, new Options());
        owner[edge] = Directional.WEST;
        new Directional.Pass(world, new Directional.Frame(Directional.WEST, W, H, L), new Options(), null, owner,
                WorkBudget.NONE).run(null, new Directional.Totals());
        assertEquals(Octants.SLAB, table.kind3(world.palette.get(world.blocks[edge])).mask(),
                "the block under the chest, after the west walls pass owning it");
    }

    /**
     * A lantern hanging under the front of an overhang, on a stone cliff that faces west. A wall pass can cut a
     * block's lower half (or its west half), which would leave the lantern hanging under air, so no wall pass gets a
     * block with something built under it. The tops pass still may.
     */
    @Test
    void aBlockOverABuiltBlockIsNotCutFromTheSide() throws Exception {
        Table table = TestTables.handMade();
        int front = at(3, 7, 4);
        byte[] thinFront = owners(overhang(true), table), thickFront = owners(overhang(false), table);
        assertAll(
                () -> assertEquals(Directional.UP, thinFront[front], "open above and west: the tops pass may have it"),
                () -> assertEquals(-1, thickFront[front], "open only to the west: no pass may have it"));
    }

    /**
     * A stone step two blocks down, with a row of lanterns hanging under its lip. Only the tops may have the lip, and
     * a vertical slab there would empty its west half down to its bottom, which holds the lanterns up at its centre.
     * In every path the lip keeps its four bottom octants, while its top may still be smoothed. The top-only smoother
     * sees the lip, a run of one block of ground, only with min_thickness 1, and in this scene it would rather make a
     * slab of it, so the shapes it may choose there are checked as well.
     */
    @Test
    void aBlockOverABuiltBlockKeepsItsBottomInEveryPath() throws Exception {
        Table table = TestTables.handMade();
        int[] blocks = lip();
        Options thin = new Options();
        thin.set("min_thickness", "1");
        Map<String, Smoother.Result> runs = Map.of(
                "directional", smooth(blocks, table),
                "tiles", Tiles.smooth(blocks, H, L, W, SCENE, table, new Options(), null, 4, Tiles.margin(new Options()), null),
                "top", Smoother.smooth(blocks, H, L, W, SCENE, table, thin, null, null));
        List<String> cut = new ArrayList<>();
        runs.forEach((path, r) -> {
            for (int z = 0; z < L; z++) {
                String lip = state(r, at(5, 6, z));
                if ((table.kind3(lip).mask() & Octants.SLAB) != Octants.SLAB) {
                    cut.add(path + " z " + z + ": " + lip);
                }
            }
        });
        Smoother.Terrain terrain = new Smoother.Terrain(blocks, H, L, W, SCENE, table, thin, null);
        Smoother.Problem problem = new Smoother.Problem(terrain, thin, WorkBudget.NONE);
        List<String> mayEmpty = new ArrayList<>();
        int free = 0;
        for (int z = 0; z < L; z++) {
            int c = z * W + 5;
            if (terrain.status[c] != Smoother.FREE) {
                continue; // at the area's border: kept, and given no energies
            }
            free++;
            for (int i = 0; i < problem.k; i++) {
                if (problem.configs.get(i).hasZero() && i != problem.currentChoice[c]
                        && problem.unary[c * problem.k + i] != Double.POSITIVE_INFINITY) {
                    mayEmpty.add("z " + z + ": " + Arrays.toString(problem.configs.get(i).d()));
                }
            }
        }
        int freeLips = free;
        assertAll(
                () -> assertTrue(cut.isEmpty(), cut.size() + " lips lost part of their bottom: " + cut),
                () -> assertTrue(freeLips > 0, "the top-only smoother sees the lip as a top it may change"),
                () -> assertTrue(mayEmpty.isEmpty(), "the top-only smoother may empty a quadrant of the lip: "
                        + mayEmpty.subList(0, Math.min(4, mayEmpty.size()))),
                () -> assertTrue(IntStream.range(0, L).anyMatch(z -> !STONE.equals(state(runs.get("directional"), at(5, 6, z)))),
                        "the lip's top is smoothed"));
    }

    /**
     * A grass hill that rises two blocks for every block, with a poppy on every top. A wall pass that took a block on
     * its flanks could cut the block's top half and leave the poppy floating half a block up, whatever the plants
     * option says, so no wall pass takes a block with a plant on it. The tops may: with plants remove, the poppy goes
     * where they lower its block; with plants keep, every block with a poppy on it stays.
     */
    @Test
    void aBlockWithAPlantOnItBelongsToNoWallPass() throws Exception {
        Table table = TestTables.handMade();
        int[] blocks = hill();
        byte[] owner = Directional.owners(new Directional.World(blocks, H, HILL, W, SCENE, table), new Options());
        Options keep = new Options();
        keep.set("plants", "keep");
        Smoother.Result removing = Directional.smooth(blocks, H, HILL, W, SCENE, table, new Options(), null, null);
        Smoother.Result keeping = Directional.smooth(blocks, H, HILL, W, SCENE, table, keep, null, null);
        List<String> walls = new ArrayList<>(), floating = new ArrayList<>(), changed = new ArrayList<>();
        int lowered = 0;
        for (int z = 0; z < HILL; z++) {
            for (int x = 0; x < W; x++) {
                int top = hillTop(x, z), ground = hillAt(x, top, z), plant = hillAt(x, top + 1, z);
                String where = x + "," + top + "," + z;
                if (owner[ground] >= Directional.EAST) {
                    walls.add(where + " " + DIRECTIONS[owner[ground]]);
                }
                boolean cut = !GRASS.equals(state(removing, ground)), poppy = POPPY.equals(state(removing, plant));
                if (cut && poppy) {
                    floating.add(where + ": " + state(removing, ground));
                }
                lowered += cut && !poppy ? 1 : 0;
                if (!GRASS.equals(state(keeping, ground)) || !POPPY.equals(state(keeping, plant))) {
                    changed.add(where + ": " + state(keeping, ground));
                }
            }
        }
        int loweredWithTheirPoppies = lowered;
        assertAll(
                () -> assertEquals(List.of(), walls, "blocks with a poppy on them that a wall pass may change"),
                () -> assertEquals(List.of(), floating, "plants remove: poppies left on ground that changed"),
                () -> assertTrue(loweredWithTheirPoppies > 0, "plants remove: the tops lower blocks and take their poppies"),
                () -> assertEquals(List.of(), changed, "plants keep: blocks with a poppy on them that changed"));
    }

    /**
     * A plant hangs under the front of a thick overhang, with air under it, as a vine does. Without the plant the west
     * walls pass takes the front, and it could cut the front's lower half and leave the plant hanging under air. A block
     * with a loose plant under it belongs to no wall pass, as a block with a lantern under it.
     */
    @Test
    void aBlockOverAHangingPlantBelongsToNoWall() throws Exception {
        Table table = TestTables.handMade();
        int front = at(3, 7, 4);
        int[] bare = overhang(false), hanging = overhang(false);
        bare[at(3, 6, 4)] = SCENE.indexOf(AIR);
        hanging[at(3, 6, 4)] = SCENE.indexOf(POPPY);
        assertEquals(Directional.WEST, owners(bare, table)[front], "without the plant");
        byte owner = owners(hanging, table)[front];
        assertTrue(owner == Directional.UP || owner == Directional.DOWN || owner == -1,
                "with a plant hanging under it: " + name(owner));
    }

    /**
     * A plant on the east side of the plateau's edge, with air under it, as a vine on a cliff. Without the plant the
     * tops take the edge, and could cut its top half away from the plant. With it, only the east walls pass may have
     * the edge: that pass applies the plants option to the plant.
     */
    @Test
    void aBlockWithALoosePlantBesideItBelongsOnlyToTheWallFacingIt() throws Exception {
        Table table = TestTables.handMade();
        int edge = at(7, 8, 2);
        int[] vine = plateau();
        vine[at(8, 8, 2)] = SCENE.indexOf(POPPY);
        assertEquals(Directional.UP, owners(plateau(), table)[edge], "without the plant");
        byte owner = owners(vine, table)[edge];
        assertTrue(owner == Directional.EAST || owner == -1, "with a loose plant east of it: " + name(owner));
    }

    /** The plateau's corner with a loose plant east of it and one south of it: no pass may have it. */
    @Test
    void aBlockWithLoosePlantsOnTwoSidesBelongsToNoDirection() throws Exception {
        Table table = TestTables.handMade();
        int corner = at(7, 8, 4);
        int[] vines = plateau();
        vines[at(8, 8, 4)] = SCENE.indexOf(POPPY);
        vines[at(7, 8, 5)] = SCENE.indexOf(POPPY);
        assertEquals(Directional.UP, owners(plateau(), table)[corner], "without the plants");
        assertEquals(-1, owners(vines, table)[corner], "with loose plants east and south of it");
    }

    /**
     * A poppy standing on the lower block of the grass step, at the foot of the step's face. It stands on ground, so
     * it isn't loose, and the blocks of the step keep the directions they have without it.
     */
    @Test
    void aPlantStandingBesideAStepChangesNoOwner() throws Exception {
        Table table = TestTables.handMade();
        int[] withPoppy = step();
        withPoppy[at(4, 5, 4)] = SCENE.indexOf(POPPY);
        byte[] without = owners(step(), table), with = owners(withPoppy, table);
        assertAll(
                () -> assertEquals(name(without[at(5, 5, 4)]), name(with[at(5, 5, 4)]), "the block beside the poppy"),
                () -> assertEquals(name(without[at(5, 6, 4)]), name(with[at(5, 6, 4)]), "the step's edge"));
    }

    /**
     * A plant hangs on the west face of the grass step's edge, with air under it. Without the plants, the tops put a
     * piece in that air at the foot of the step. With them, nothing goes there: the plant would then count as standing,
     * and a later pass could cut the block it hangs from.
     */
    @Test
    void nothingGoesUnderAHangingPlant() throws Exception {
        Table table = TestTables.handMade();
        assertNotEquals(AIR, state(smooth(step(), table), at(4, 5, 4)), "without the plants, a piece at the foot of the step");
        Smoother.Result r = smooth(stepWithVines(), table);
        List<String> under = new ArrayList<>();
        for (int z = 0; z < L; z++) {
            if (!AIR.equals(state(r, at(4, 5, z)))) {
                under.add("z " + z + ": " + state(r, at(4, 5, z)));
            }
        }
        assertEquals(List.of(), under, "pieces under a hanging plant");
    }

    /**
     * The same rule in the top-only smoother. A piece under the plant would also matter at the next smoothing: there
     * the plant would count as standing, so the tops could cut the step's edge it hangs from. So the scene is smoothed
     * with the top-only smoother and then again in every direction: every plant still there keeps the edge whole.
     */
    @Test
    void theTopOnlySmootherPutsNothingUnderAHangingPlant() throws Exception {
        Table table = TestTables.handMade();
        Options opts = new Options();
        assertNotEquals(AIR, state(Smoother.smooth(step(), H, L, W, SCENE, table, opts, null, null), at(4, 5, 4)),
                "without the plants, a piece at the foot of the step");
        Smoother.Result once = Smoother.smooth(stepWithVines(), H, L, W, SCENE, table, opts, null, null);
        Smoother.Result twice = Directional.smooth(once.blocks(), H, L, W, once.palette(), table, opts, null, null);
        List<String> under = new ArrayList<>(), cut = new ArrayList<>();
        for (int z = 0; z < L; z++) {
            if (!AIR.equals(state(once, at(4, 5, z)))) {
                under.add("z " + z + ": " + state(once, at(4, 5, z)));
            }
            if (POPPY.equals(state(twice, at(4, 6, z))) && table.kind3(state(twice, at(5, 6, z))).mask() != Octants.FULL) {
                cut.add("z " + z + ": " + state(twice, at(5, 6, z)));
            }
        }
        assertAll(
                () -> assertEquals(List.of(), under, "pieces under a hanging plant"),
                () -> assertEquals(List.of(), cut, "at the next smoothing, edges cut under a plant that stays"));
    }

    /**
     * Plants hang from the west face of a grass lip, down past the hollow under it, to a cell beside the grass below the
     * hollow, with air under them. The lip belongs to the west walls. With plants remove, where that pass cuts the lip
     * it takes the plant in front of it and the plants hanging from it, down to the one that holds on to the grass
     * beside it, which stays.
     */
    @Test
    void aCutWallTakesTheLoosePlantAndWhatHangsFromIt() throws Exception {
        Table table = TestTables.handMade();
        Directional.Totals totals = new Directional.Totals();
        Directional.World world = westWalls(vineUnderALip(), table, null, totals);
        List<String> wrong = new ArrayList<>();
        int cut = 0;
        for (int z = 0; z < L; z++) {
            if (GRASS.equals(state(world, at(5, 6, z)))) {
                continue;
            }
            cut++;
            String column = state(world, at(4, 6, z)) + ", " + state(world, at(4, 5, z)) + ", "
                    + state(world, at(4, 4, z)) + ", " + state(world, at(4, 3, z));
            if (!column.equals(AIR + ", " + AIR + ", " + AIR + ", " + POPPY)) {
                wrong.add("z " + z + ": " + column);
            }
        }
        int cutLips = cut;
        assertAll(
                () -> assertTrue(cutLips > 0, "the west walls cut the lip"),
                () -> assertEquals(List.of(), wrong, "the plant column, top down, where the lip was cut"),
                () -> assertEquals(3 * cutLips, totals.result(world).report().plantsRemoved(), "plant blocks reported"));
    }

    /**
     * That scene with the plant cells at y 4 outside the mask: the west walls pass leaves the lip and the whole plant as
     * they were, where without the mask it cuts the lip.
     */
    @Test
    void aHangingPlantPartlyOutsideTheMaskStaysWhole() throws Exception {
        Table table = TestTables.handMade();
        int[] blocks = vineUnderALip();
        boolean[] inside = new boolean[blocks.length];
        Arrays.fill(inside, true);
        for (int z = 0; z < L; z++) {
            inside[at(4, 4, z)] = false;
        }
        Directional.World unmasked = westWalls(blocks, table, null, new Directional.Totals());
        Directional.World masked = westWalls(blocks, table, inside, new Directional.Totals());
        List<String> changed = new ArrayList<>();
        for (int z = 0; z < L; z++) {
            for (int i : new int[] {at(5, 6, z), at(4, 6, z), at(4, 5, z), at(4, 4, z), at(4, 3, z)}) {
                if (!state(masked, i).equals(SCENE.get(blocks[i]))) {
                    changed.add("z " + z + " y " + i / (W * L) + ": " + state(masked, i));
                }
            }
        }
        assertAll(
                () -> assertTrue(IntStream.range(0, L).anyMatch(z -> !GRASS.equals(state(unmasked, at(5, 6, z)))),
                        "without the mask, the west walls cut the lip"),
                () -> assertEquals(List.of(), changed, "the lip and its plant"));
    }

    /**
     * Vines hang on the ridge's north face down to the bottom of the area. The mask is a brush's sphere, which leaves
     * the lowest layers out, as a brush or a selection reads more below than it may change. Without the vines the tops
     * cut the ridge's top beside them. With them, and with either plants option, no block a vine still hangs on changes
     * shape: each block beside a vine block that stays keeps its shape, and the block over it keeps its bottom.
     */
    @Test
    void aVineDownToTheBottomOfTheAreaKeepsWhatItHangsOn() throws Exception {
        Table table = TestTables.handMade();
        boolean[] brush = new boolean[W * H * L];
        for (int i = 0; i < brush.length; i++) {
            int x = i % W, z = (i / W) % L, y = i / (W * L);
            brush[i] = (x - 7) * (x - 7) + (y - 8) * (y - 8) + (z - 3) * (z - 3) <= 25;
        }
        assertTrue(!brush[at(7, 2, 3)] && brush[at(7, 3, 3)], "the mask leaves out y 0 to 2");
        Smoother.Result bare = Directional.smooth(ridge(7, false), H, L, W, SCENE, table, new Options(), brush, null);
        assertTrue(IntStream.rangeClosed(6, 9).anyMatch(x -> !STONE.equals(state(bare, at(x, 7 + x - 6, 3)))),
                "without the vines, the tops cut the ridge's top");
        Options keep = new Options();
        keep.set("plants", "keep");
        int[] vines = ridge(7, true);
        List<String> changed = new ArrayList<>();
        for (Options opts : List.of(new Options(), keep)) {
            Smoother.Result r = Directional.smooth(vines, H, L, W, SCENE, table, opts, brush, null);
            assertTrue(r.report().changedColumns() > 0, "plants " + opts.plants + ": something changed");
            changed.addAll(hangsOnChanged(vines, r, table, "plants " + opts.plants));
        }
        assertEquals(List.of(), changed, "blocks a vine still hangs on that changed shape");
    }

    /**
     * A vine hangs from a ledge one block thick, past a step below it. Where the walls cut the ledge they take the vine
     * cell in front of it, and the cells under it go too unless something that was there before the smoothing holds
     * them: a piece the smoothing has just put beside one doesn't. Afterwards no cell of the vine hangs from nothing.
     */
    @Test
    void noEndOfAVineIsLeftInTheAir() throws Exception {
        Table table = TestTables.handMade();
        int[] blocks = ledgeWithAVine();
        Smoother.Result r = smooth(blocks, table);
        assertTrue(r.report().changedColumns() > 0, "something changed");
        List<String> loose = new ArrayList<>();
        for (int y = 6; y <= 8; y++) {
            if (POPPY.equals(state(r, at(6, y, 4))) && !held(blocks, r, table, 6, y, 4)) {
                loose.add("y " + y + ": " + column(r, 6, 4));
            }
        }
        assertEquals(List.of(), loose, "vine cells that hang from nothing");
    }

    /**
     * Stone: a wall at x 0 to 4 up to y 8; at x 5, a ledge one block thick at y 8 and a step from y 0 to 5, at every z.
     * A vine hangs at x 6, z 4, from y 8 down to y 6, with air under it.
     */
    private static int[] ledgeWithAVine() {
        int[] blocks = new int[W * H * L];
        for (int z = 0; z < L; z++) {
            for (int y = 0; y <= 8; y++) {
                for (int x = 0; x <= 5; x++) {
                    if (x <= 4 || y == 8 || y <= 5) {
                        blocks[at(x, y, z)] = SCENE.indexOf(STONE);
                    }
                }
            }
        }
        for (int y = 6; y <= 8; y++) {
            blocks[at(6, y, 4)] = SCENE.indexOf(POPPY);
        }
        return blocks;
    }

    /**
     * Whether the plant at (x, y, z) in the result has a hold: going up through the plants of its column, one of them
     * has a block beside it, or the last has a block over it, that was neither air nor a plant before and still isn't.
     */
    private static boolean held(int[] blocks, Smoother.Result r, Table table, int x, int y, int z) {
        for (int yy = y; yy < H && POPPY.equals(state(r, at(x, yy, z))); yy++) {
            int[][] around = {{x - 1, yy, z}, {x + 1, yy, z}, {x, yy, z - 1}, {x, yy, z + 1}, {x, yy + 1, z}};
            for (int[] c : around) {
                if (c[0] >= 0 && c[0] < W && c[2] >= 0 && c[2] < L && c[1] < H) {
                    int j = at(c[0], c[1], c[2]);
                    if (solid(table, SCENE.get(blocks[j])) && solid(table, state(r, j))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean solid(Table table, String state) {
        int category = table.kind3(state).category();
        return category != Table.AIR && category != Table.DECOR;
    }

    private static String column(Smoother.Result r, int x, int z) {
        List<String> out = new ArrayList<>();
        for (int y = 8; y >= 5; y--) {
            out.add(state(r, at(x, y, z)));
        }
        return String.join(", ", out);
    }

    /**
     * In the top-only smoother nothing is read below the selection, so a plant on the lowest layer is mostly grass. A
     * plant column that reaches the bottom of the area is loose there only when it is 3 or more blocks high. In the
     * hole of the grass slope, plants 2 high don't change what happens to the low top beside them; plants 4 high keep
     * it, and the step's tops beside their upper end, as they are.
     */
    @Test
    void theTopOnlySmootherKeepsWhatAVineOfThreeOrMoreToTheBottomHangsOn() throws Exception {
        Table table = TestTables.handMade();
        Options opts = new Options();
        Smoother.Result bare = Smoother.smooth(hole(0), H, L, W, SCENE, table, opts, null, null);
        Smoother.Result low = Smoother.smooth(hole(2), H, L, W, SCENE, table, opts, null, null);
        Smoother.Result vine = Smoother.smooth(hole(4), H, L, W, SCENE, table, opts, null, null);
        int lowTop = at(4, 1, 4), overIt = at(4, 2, 4);
        assertAll(
                () -> assertTrue(!GRASS.equals(state(bare, lowTop)) || !AIR.equals(state(bare, overIt)),
                        "without plants, the low top beside the hole is smoothed"),
                () -> assertNotEquals(GRASS, state(bare, at(5, 3, 3)), "without plants, the step's top is smoothed"),
                () -> assertEquals(state(bare, lowTop) + ", " + state(bare, overIt),
                        state(low, lowTop) + ", " + state(low, overIt),
                        "plants 2 high: the low top and the block over it"),
                () -> assertEquals(List.of(GRASS, AIR, GRASS, GRASS),
                        List.of(state(vine, lowTop), state(vine, overIt), state(vine, at(5, 3, 3)),
                                state(vine, at(5, 3, 5))),
                        "plants 4 high: the low top, the block over it, and the step's tops beside the plants' upper end"));
    }

    /**
     * That overhang without the lantern, and a chest on its lower layer: on the thin front, or on the block behind it
     * in place of the overhang's upper block, where only the underside is open. The undersides pass may not have
     * either block: no pass changes a block with something built on it.
     */
    @Test
    void aBlockUnderABuiltBlockIsNotCutFromBelow() throws Exception {
        Table table = TestTables.handMade();
        int[] onTheFront = overhang(true), behindIt = overhang(true);
        onTheFront[at(3, 6, 4)] = SCENE.indexOf(AIR);
        onTheFront[at(3, 8, 4)] = SCENE.indexOf(CHEST);
        behindIt[at(3, 6, 4)] = SCENE.indexOf(AIR);
        behindIt[at(4, 8, 4)] = SCENE.indexOf(CHEST);
        byte[] front = owners(onTheFront, table), behind = owners(behindIt, table);
        assertAll(
                () -> assertEquals(-1, front[at(3, 7, 4)], "a chest on it, open below and to the west"),
                () -> assertEquals(-1, behind[at(4, 7, 4)], "a chest on it, open only below"));
    }

    /**
     * A selection inside a mountain: ground in the area's top layer, over a cave. What is above the area is unknown,
     * so it counts as nothing built, and nothing outside the area is read.
     */
    @Test
    void groundInTheTopLayerIsSmoothedWithoutReadingAboveTheArea() throws Exception {
        Table table = TestTables.handMade();
        int[] blocks = cave();
        assertEquals(SCENE.indexOf(STONE), blocks[at(5, H - 1, 4)], "ground in the top layer");
        assertDoesNotThrow(() -> owners(blocks, table));
        Smoother.Result r = assertDoesNotThrow(() -> smooth(blocks, table));
        assertTrue(r.report().changedColumns() > 0, "the cave floor's step is smoothed");
    }

    /**
     * Grass on a two-block step, the same at every z: west of x 5 its top is at y 4; from x 5 east it is at y 6 and
     * one block higher every two blocks. The step's edge is the grass block at x 5, y 6.
     */
    private static int[] step() {
        int[] blocks = new int[W * H * L];
        for (int z = 0; z < L; z++) {
            for (int x = 0; x < W; x++) {
                int top = x < 5 ? 4 : 6 + (x - 5) / 2;
                for (int y = 0; y <= top; y++) {
                    blocks[at(x, y, z)] = SCENE.indexOf(GRASS);
                }
            }
        }
        return blocks;
    }

    /**
     * Stone on a two-block step, the same at every z: west of x 5 its top is at y 4, from x 5 east at y 6. The lip,
     * at x 5 and y 6, has air above it and to its west, and a lantern hangs under it in place of the stone at y 5.
     */
    private static int[] lip() {
        int[] blocks = new int[W * H * L];
        for (int z = 0; z < L; z++) {
            for (int x = 0; x < W; x++) {
                for (int y = 0; y <= (x < 5 ? 4 : 6); y++) {
                    blocks[at(x, y, z)] = SCENE.indexOf(STONE);
                }
            }
            blocks[at(5, 5, z)] = SCENE.indexOf(LANTERN);
        }
        return blocks;
    }

    /**
     * Stone: a floor at y 0 to 2, a cliff facing west from x 6 east, up to y 9, and an overhang at y 7 and 8 that
     * reaches out to x 3, the same at every z. With a thin front, the overhang is one block thick at x 3 (y 7 only).
     * A lantern hangs under the overhang's front at (3, 6, 4).
     */
    private static int[] overhang(boolean thinFront) {
        int[] blocks = new int[W * H * L];
        for (int y = 0; y < H; y++) {
            for (int z = 0; z < L; z++) {
                for (int x = 0; x < W; x++) {
                    boolean stone = y <= 2 || x >= 6 && y <= 9
                            || x >= 3 && x < 6 && (y == 7 || y == 8 && (!thinFront || x > 3));
                    blocks[at(x, y, z)] = SCENE.indexOf(stone ? STONE : AIR);
                }
            }
        }
        blocks[at(3, 6, 4)] = SCENE.indexOf(LANTERN);
        return blocks;
    }

    /**
     * Stone: a floor at y 0 to 2, and a plateau up to y 8 at x 0 to 7 and z 0 to 4, whose cliffs face east and south.
     * Its corner at (7, 8, 4) has air above it, east of it and south of it.
     */
    private static int[] plateau() {
        int[] blocks = new int[W * H * L];
        for (int y = 0; y < H; y++) {
            for (int z = 0; z < L; z++) {
                for (int x = 0; x < W; x++) {
                    boolean stone = y <= 2 || x <= 7 && z <= 4 && y <= 8;
                    blocks[at(x, y, z)] = SCENE.indexOf(stone ? STONE : AIR);
                }
            }
        }
        return blocks;
    }

    /** The grass step with a plant hanging on the west face of its edge, at (4, 6, z), with air under it. */
    private static int[] stepWithVines() {
        int[] blocks = step();
        for (int z = 0; z < L; z++) {
            blocks[at(4, 6, z)] = SCENE.indexOf(POPPY);
        }
        return blocks;
    }

    /**
     * Grass, the same at every z: west of x 5 its top is at y 1; from x 5 east it is at y 6 and one block higher every
     * two blocks, but at x 5, y 4 and 5 are air, so the edge at y 6 is a lip over a hollow. Plants hang at x 4 from y 6
     * down to y 3, the last beside the grass at (5, 3, z), with air under them.
     */
    private static int[] vineUnderALip() {
        int[] blocks = new int[W * H * L];
        for (int z = 0; z < L; z++) {
            for (int x = 0; x < W; x++) {
                int top = x < 5 ? 1 : 6 + (x - 5) / 2;
                for (int y = 0; y <= top; y++) {
                    blocks[at(x, y, z)] = SCENE.indexOf(x == 5 && (y == 4 || y == 5) ? AIR : GRASS);
                }
            }
            for (int y = 3; y <= 6; y++) {
                blocks[at(4, y, z)] = SCENE.indexOf(POPPY);
            }
        }
        return blocks;
    }

    /**
     * Stone at z 3 and up, from y 0 to a top that is at y foot at x 6 and one block higher for every block east, up to
     * y 10. West of x 6 and north of z 3 there is only air. With vines, plants hang on its north face at z 2 for x 6 to
     * 9, from the height of the top beside them down to y 0, the bottom of the area.
     */
    private static int[] ridge(int foot, boolean vines) {
        int[] blocks = new int[W * H * L];
        for (int x = 6; x < W; x++) {
            int top = Math.min(foot + x - 6, H - 2);
            for (int y = 0; y <= top; y++) {
                for (int z = 3; z < L; z++) {
                    blocks[at(x, y, z)] = SCENE.indexOf(STONE);
                }
                if (vines && x <= 9) {
                    blocks[at(x, y, 2)] = SCENE.indexOf(POPPY);
                }
            }
        }
        return blocks;
    }

    /**
     * Grass, the same at every z: west of x 5 its top is at y 1; from x 5 east it is at y 3 and one block higher every
     * two blocks. But at x 5, z 4 there is no ground: a hole down to the bottom of the area, with plants in it from
     * y 0, the given number high.
     */
    private static int[] hole(int plants) {
        int[] blocks = new int[W * H * L];
        for (int z = 0; z < L; z++) {
            for (int x = 0; x < W; x++) {
                boolean hole = x == 5 && z == 4;
                int top = x < 5 ? 1 : 3 + (x - 5) / 2;
                for (int y = 0; y <= top; y++) {
                    blocks[at(x, y, z)] = SCENE.indexOf(!hole ? GRASS : y < plants ? POPPY : AIR);
                }
            }
        }
        return blocks;
    }

    /**
     * For every plant of the input that is still there in the result: each block beside it that was ground and changed
     * shape, and the block over it, if it was ground and lost part of its bottom.
     */
    private static List<String> hangsOnChanged(int[] blocks, Smoother.Result r, Table table, String label) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < blocks.length; i++) {
            if (!POPPY.equals(SCENE.get(blocks[i])) || !POPPY.equals(state(r, i))) {
                continue;
            }
            int x = i % W, z = (i / W) % L, y = i / (W * L);
            int[] sides = {x > 0 ? i - 1 : -1, x + 1 < W ? i + 1 : -1, z > 0 ? i - W : -1, z + 1 < L ? i + W : -1};
            for (int j : sides) {
                if (j >= 0 && isGround(table, SCENE.get(blocks[j]))
                        && table.kind3(SCENE.get(blocks[j])).mask() != table.kind3(state(r, j)).mask()) {
                    out.add(label + ", beside " + x + "," + y + "," + z + ": " + state(r, j));
                }
            }
            int over = i + W * L;
            if (y + 1 < H && isGround(table, SCENE.get(blocks[over]))
                    && (table.kind3(state(r, over)).mask() & Octants.SLAB) != Octants.SLAB) {
                out.add(label + ", over " + x + "," + y + "," + z + ": " + state(r, over));
            }
        }
        return out;
    }

    private static boolean isGround(Table table, String state) {
        int category = table.kind3(state).category();
        return category == Table.TERRAIN || category == Table.PIECE;
    }

    /** A direction's name, or "none". */
    private static String name(byte owner) {
        return owner < 0 ? "none" : DIRECTIONS[owner];
    }

    /**
     * A hill of stone under grass, W x H x HILL, a cone around the middle of the area: its top is at y 1 at the foot
     * and rises two blocks for every block towards the middle, up to y 8 ({@link #hillTop}). A poppy grows on every top.
     */
    private static int[] hill() {
        int[] blocks = new int[W * H * HILL];
        for (int z = 0; z < HILL; z++) {
            for (int x = 0; x < W; x++) {
                int top = hillTop(x, z);
                for (int y = 0; y <= top; y++) {
                    blocks[hillAt(x, y, z)] = SCENE.indexOf(y == top ? GRASS : STONE);
                }
                blocks[hillAt(x, top + 1, z)] = SCENE.indexOf(POPPY);
            }
        }
        return blocks;
    }

    private static int hillTop(int x, int z) {
        return (int) Math.max(1, Math.round(9 - 2 * Math.hypot(x - (W - 1) / 2.0, z - (HILL - 1) / 2.0)));
    }

    private static int hillAt(int x, int y, int z) {
        return (y * HILL + z) * W + x;
    }

    /** Stone filling the whole area, its top layer included, around a cave at x 2 to 11, y 3 to 8 and z 1 to 7, whose
     *  floor steps up a block from x 7. */
    private static int[] cave() {
        int[] blocks = new int[W * H * L];
        for (int y = 0; y < H; y++) {
            for (int z = 0; z < L; z++) {
                for (int x = 0; x < W; x++) {
                    boolean air = x >= 2 && x <= 11 && y >= 3 && y <= 8 && z >= 1 && z <= 7 && !(x >= 7 && y == 3);
                    blocks[at(x, y, z)] = SCENE.indexOf(air ? AIR : STONE);
                }
            }
        }
        return blocks;
    }

    private static int at(int x, int y, int z) {
        return (y * L + z) * W + x;
    }

    private static Smoother.Result smooth(int[] blocks, Table table) {
        return Directional.smooth(blocks, H, L, W, SCENE, table, new Options(), null, null);
    }

    private static byte[] owners(int[] blocks, Table table) {
        return Directional.owners(new Directional.World(blocks, H, L, W, SCENE, table), new Options());
    }

    private static String state(Smoother.Result r, int i) {
        return r.palette().get(r.blocks()[i]);
    }

    private static String state(Directional.World world, int i) {
        return world.palette.get(world.blocks[i]);
    }

    /** The west walls pass alone on the blocks, with the directions owners gives them; the lip must be the pass's. */
    private static Directional.World westWalls(int[] blocks, Table table, boolean[] editable, Directional.Totals totals) {
        Directional.World world = new Directional.World(blocks, H, L, W, SCENE, table);
        byte[] owner = Directional.owners(world, new Options());
        assertEquals(Directional.WEST, owner[at(5, 6, 4)], "the lip belongs to the west walls");
        new Directional.Pass(world, new Directional.Frame(Directional.WEST, W, H, L), new Options(), editable, owner,
                WorkBudget.NONE).run(null, totals);
        return world;
    }

    private static int surface(int[] blocks, int h, int l, int w, int x, int z) {
        for (int y = h - 1; y >= 0; y--) {
            if (blocks[(y * l + z) * w + x] != 0) {
                return y;
            }
        }
        return 0;
    }
}
