package com.mcmiddleearth.architect.slabSmooth.core;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the smoother promises builders, on the golden scenes' inputs and on random hills: only blocks inside the
 * selection or brush change; only terrain, its pieces, and the air and plants next to it change; a plant goes with
 * the ground under it, or keeps it, as the plants option says; what is built keeps the blocks it stands on and hangs
 * from; loose plants, such as vines, keep the blocks they hang from; and the same seed gives the same result.
 */
class AlgorithmPropertiesTest {

    private static final String AIR = "minecraft:air";
    /** A two-high plant from the table's decor list, and a one-high one. */
    private static final String PLANT_LOWER = "minecraft:large_fern[half=lower]", PLANT_UPPER = "minecraft:large_fern[half=upper]",
            POPPY = "minecraft:poppy";
    /** Built blocks: something standing on the ground, and something hanging under it. */
    private static final String CHEST = "minecraft:chest[facing=north,type=single,waterlogged=false]",
            LANTERN = "minecraft:lantern[hanging=true,waterlogged=false]";
    /** A block entity, a log, water, a waterlogged stair and bedrock: never changed. */
    private static final List<String> LEFT_ALONE = List.of(CHEST,
            "minecraft:oak_log[axis=y]", "minecraft:water[level=0]",
            "minecraft:stone_stairs[facing=east,half=bottom,shape=straight,waterlogged=true]", "minecraft:bedrock");
    /** The golden tiles run's tile size and margin. */
    private static final int TILE = 16, MARGIN = 5;
    /** The layers at the bottom of the area that a mask of the loose-plant test leaves out. */
    private static final int LOWEST_LAYERS_OUT = 3;

    private static Table table;

    @BeforeAll
    static void loadTable() throws Exception {
        table = TestTables.handMade();
    }

    /** Below a mask a block's colour can change, and above it a plant's top half can go; neither may happen. */
    @Test
    void nothingChangesOutsideTheMask() throws IOException {
        List<GoldenScenes.Scene> scenes = new ArrayList<>(scenes());
        scenes.addAll(scenes.stream().map(AlgorithmPropertiesTest::withTallPlants).toList());
        List<String> outside = new ArrayList<>();
        int changed = 0;
        for (GoldenScenes.Scene s : scenes) {
            for (Map.Entry<String, boolean[]> mask : List.of(Map.entry("box", box(s)), Map.entry("sphere", sphere(s)))) {
                boolean[] inside = mask.getValue();
                for (String mode : List.of("directional", "tiles")) {
                    Smoother.Result r = run(s, mode, new Options(), inside);
                    changed += r.report().changedColumns();
                    outside.addAll(changes(s, r, i -> !inside[i], s.name() + "/" + mode + "/" + mask.getKey()));
                }
            }
            boolean[] columns = disc(s);
            Smoother.Result r = run(s, "top", new Options(), columns);
            changed += r.report().changedColumns();
            outside.addAll(changes(s, r, i -> !columns[i % (s.length() * s.width())], s.name() + "/top"));
        }
        assertTrue(changed > 0, "nothing changed at all");
        assertTrue(outside.isEmpty(), outside.size() + " blocks changed outside the mask, such as " + first(outside));
    }

    @Test
    void aPlantWhoseTopIsOutsideTheMaskStaysWhole() throws IOException {
        assertEquals(Table.DECOR, table.kind3(PLANT_LOWER).category());
        assertEquals(Table.DECOR, table.kind3(PLANT_UPPER).category());
        List<String> broken = new ArrayList<>();
        int changed = 0;
        for (GoldenScenes.Scene ground : scenes()) {
            GoldenScenes.Scene s = withTallPlants(ground);
            int lower = s.palette().indexOf(PLANT_LOWER), upper = s.palette().indexOf(PLANT_UPPER);
            // Every column up to the block above its ground: the mask ends between a plant's halves.
            int[] tops = tops(ground);
            int cols = s.length() * s.width();
            boolean[] mask = new boolean[s.blocks().length];
            for (int i = 0; i < mask.length; i++) {
                mask[i] = i / cols <= tops[i % cols] + 1;
            }
            for (String mode : List.of("directional", "tiles")) {
                Smoother.Result r = run(s, mode, new Options(), mask);
                changed += r.report().changedColumns();
                broken.addAll(changes(s, r, i -> s.blocks()[i] == lower || s.blocks()[i] == upper, s.name() + "/" + mode));
            }
        }
        assertTrue(changed > 0, "nothing changed at all");
        assertTrue(broken.isEmpty(), broken.size() + " plant halves changed, such as " + first(broken));
    }

    /** The report counts every plant block that went, the upper block of a tall plant included, in every path. */
    @Test
    void theReportCountsEveryPlantBlockThatWent() throws IOException {
        List<String> wrong = new ArrayList<>();
        int gone = 0;
        for (String name : GoldenScenes.NAMES) {
            GoldenScenes.Scene s = withTallPoppiesOnGrass(GoldenScenes.scene(name));
            int poppy = s.palette().indexOf(POPPY);
            for (String mode : List.of("directional", "tiles", "top")) {
                Smoother.Result r = run(s, mode, new Options(), null);
                int went = changes(s, r, i -> s.blocks()[i] == poppy, "").size();
                gone += went;
                if (went != r.report().plantsRemoved()) {
                    wrong.add(s.name() + "/" + mode + ": " + went + " went, " + r.report().plantsRemoved() + " reported");
                }
            }
        }
        int goneCount = gone;
        assertAll(
                () -> assertTrue(goneCount > 0, "plants went"),
                () -> assertEquals(List.of(), wrong));
    }

    /**
     * Plants follow the plants option in every path. On each golden scene with a poppy on every block of grass with
     * air above it: with plants remove, no poppy is left on ground that changed; with plants keep, no ground under a
     * poppy changes. A wall pass cutting the top half of the grass under a poppy breaks both.
     */
    @Test
    void plantsFollowThePlantsOptionInEveryPath() throws IOException {
        assertEquals(Table.DECOR, table.kind3(POPPY).category());
        Options keep = new Options();
        keep.set("plants", "keep");
        List<String> floating = new ArrayList<>(), changedUnderAPoppy = new ArrayList<>();
        int poppies = 0, removed = 0;
        for (String name : GoldenScenes.NAMES) {
            GoldenScenes.Scene s = withPoppiesOnGrass(GoldenScenes.scene(name));
            int cols = s.length() * s.width(), poppy = s.palette().indexOf(POPPY);
            IntPredicate underAPoppy = i -> i + cols < s.blocks().length && s.blocks()[i + cols] == poppy;
            poppies += count(s.blocks().length, underAPoppy);
            for (String mode : List.of("directional", "tiles", "top")) {
                Smoother.Result r = run(s, mode, new Options(), null);
                removed += r.report().plantsRemoved();
                IntPredicate poppyStays = i -> underAPoppy.test(i) && POPPY.equals(r.palette().get(r.blocks()[i + cols]));
                floating.addAll(changes(s, r, poppyStays, s.name() + "/" + mode));
                changedUnderAPoppy.addAll(changes(s, run(s, mode, keep, null), underAPoppy, s.name() + "/" + mode));
            }
        }
        int poppyCount = poppies, removedCount = removed;
        assertTrue(poppyCount > 0 && removedCount > 0, poppyCount + " poppies, " + removedCount + " removed");
        assertAll(
                () -> assertTrue(floating.isEmpty(), "plants remove: " + floating.size()
                        + " poppies left on ground that changed, such as " + first(floating)),
                () -> assertTrue(changedUnderAPoppy.isEmpty(), "plants keep: " + changedUnderAPoppy.size()
                        + " blocks under a poppy changed, such as " + first(changedUnderAPoppy)));
    }

    @Test
    void onlyTerrainPiecesAirAndPlantsChange() throws IOException {
        List<String> changed = new ArrayList<>();
        int changedColumns = 0;
        for (GoldenScenes.Scene ground : scenes()) {
            GoldenScenes.Scene s = withBlocksToLeaveAlone(ground);
            for (String mode : List.of("directional", "tiles", "top")) {
                Smoother.Result r = run(s, mode, new Options(), null);
                changedColumns += r.report().changedColumns();
                changed.addAll(changes(s, r, i -> LEFT_ALONE.contains(s.palette().get(s.blocks()[i])), s.name() + "/" + mode));
            }
        }
        assertTrue(changedColumns > 0, "nothing changed at all");
        assertTrue(changed.isEmpty(), changed.size() + " blocks changed that aren't terrain, pieces, air or plants, such as "
                + first(changed));
    }

    /**
     * What is built keeps its support, in every path. With chests on the tops of every third column of each golden
     * scene, no block under a chest changes. With hanging lanterns under every block of ground with air under it in
     * every third column of each golden scene, and in place of the block under the top of every third column of the
     * random hills, every block over a lantern keeps its four bottom octants: the tops may still smooth it. The
     * top-only smoother sees a top over a lantern, one block of ground, only with min_thickness 1, so it runs that way
     * too.
     */
    @Test
    void whatIsBuiltKeepsItsSupportInEveryPath() throws IOException {
        Options thin = new Options();
        thin.set("min_thickness", "1");
        List<Map.Entry<String, Options>> paths = List.of(Map.entry("directional", new Options()),
                Map.entry("tiles", new Options()), Map.entry("top", new Options()), Map.entry("top", thin));
        List<String> underChests = new ArrayList<>(), overLanterns = new ArrayList<>();
        List<GoldenScenes.Scene> withLanterns = new ArrayList<>();
        int chests = 0, lanterns = 0, changedColumns = 0, smoothedOverALantern = 0;
        for (String name : GoldenScenes.NAMES) {
            GoldenScenes.Scene ground = GoldenScenes.scene(name), s = withChestsOnTops(ground);
            int cols = s.length() * s.width(), chest = s.palette().indexOf(CHEST);
            IntPredicate underAChest = i -> i + cols < s.blocks().length && s.blocks()[i + cols] == chest;
            chests += count(s.blocks().length, underAChest);
            for (Map.Entry<String, Options> path : paths.subList(0, 3)) {
                Smoother.Result r = run(s, path.getKey(), path.getValue(), null);
                changedColumns += r.report().changedColumns();
                underChests.addAll(changes(s, r, underAChest, s.name() + "/" + path.getKey()));
            }
            withLanterns.add(withLanternsUnder(ground));
        }
        for (long seed = 1; seed <= 3; seed++) {
            withLanterns.add(withLanternsUnderTops(randomHills(seed)));
        }
        for (GoldenScenes.Scene s : withLanterns) {
            int cols = s.length() * s.width(), lantern = s.palette().indexOf(LANTERN);
            IntPredicate overALantern = i -> i >= cols && s.blocks()[i - cols] == lantern;
            lanterns += count(s.blocks().length, overALantern);
            for (Map.Entry<String, Options> path : paths) {
                Smoother.Result r = run(s, path.getKey(), path.getValue(), null);
                String label = s.name() + "/" + path.getKey() + (path.getValue() == thin ? " min_thickness 1" : "");
                List<String> changed = changes(s, r, overALantern, label);
                smoothedOverALantern += changed.size();
                overLanterns.addAll(changes(s, r, overALantern.and(i -> !wholeBottom(r, i)), label));
            }
        }
        int chestCount = chests, lanternCount = lanterns, smoothed = smoothedOverALantern;
        assertTrue(chestCount > 0 && lanternCount > 0,
                chestCount + " blocks under chests, " + lanternCount + " over lanterns");
        assertTrue(changedColumns > 0, "nothing changed at all");
        assertAll(
                () -> assertTrue(underChests.isEmpty(), underChests.size() + " changes to the " + chestCount
                        + " blocks under a chest, over the paths, such as " + first(underChests)),
                () -> assertTrue(overLanterns.isEmpty(), overLanterns.size() + " blocks over a lantern lost part of "
                        + "their bottom, such as " + first(overLanterns)),
                () -> assertTrue(smoothed > 0, "the tops still smooth blocks over a lantern"));
    }

    /**
     * Loose plants keep what holds them, in every path and with either plants option. A loose plant stands on nothing:
     * going down through plants, the first other block is air, as with vines; how a plant that reaches the bottom of
     * the area counts is in {@link #loosePlant}. The scenes: each golden scene and the random hills, with a poppy in
     * every air cell of every third column that has ground beside it or over it and air under it; and a scene of plants
     * that hang below one another ({@link #hangingPlants}). The paths that take a mask run with one that leaves the
     * lowest layers out, as a brush or a selection reads more below than it may change. For every loose plant still
     * there after smoothing, the block over it, if it was ground, keeps its four bottom octants, and each block beside
     * it that was ground keeps its shape. And no plant floats because of the smoothing: of what held it (something
     * solid or a plant directly above it, something solid on one of its sides), something still does.
     */
    @Test
    void loosePlantsKeepWhatHoldsThem() throws IOException {
        Options keep = new Options(), thin = new Options(), thinKeep = new Options();
        keep.set("plants", "keep");
        thin.set("min_thickness", "1");
        thinKeep.set("min_thickness", "1");
        thinKeep.set("plants", "keep");
        Map<String, Path> paths = new LinkedHashMap<>();
        paths.put("directional", new Path("directional", new Options(), false));
        paths.put("directional plants keep", new Path("directional", keep, false));
        paths.put("directional with a mask", new Path("directional", new Options(), true));
        paths.put("directional with a mask, plants keep", new Path("directional", keep, true));
        paths.put("tiles", new Path("tiles", new Options(), false));
        paths.put("tiles plants keep", new Path("tiles", keep, false));
        paths.put("tiles with a mask", new Path("tiles", new Options(), true));
        paths.put("tiles with a mask, plants keep", new Path("tiles", keep, true));
        paths.put("top", new Path("top", new Options(), false));
        paths.put("top plants keep", new Path("top", keep, false));
        paths.put("top min_thickness 1", new Path("top", thin, false));
        paths.put("top min_thickness 1 plants keep", new Path("top", thinKeep, false));
        List<String> over = new ArrayList<>(), beside = new ArrayList<>(), floating = new ArrayList<>();
        Map<String, Integer> changedPerPath = new LinkedHashMap<>(), checkedPerPath = new LinkedHashMap<>();
        int loose = 0, hangingLoose = 0;
        List<GoldenScenes.Scene> scenes = new ArrayList<>();
        for (GoldenScenes.Scene ground : scenes()) {
            scenes.add(withLoosePlants(ground));
        }
        scenes.add(hangingPlants());
        for (GoldenScenes.Scene s : scenes) {
            int cols = s.length() * s.width(), n = s.blocks().length;
            int looseHere = count(n, i -> loosePlant(s.palette(), s.blocks(), cols, i, 1));
            loose += looseHere;
            hangingLoose += s == scenes.getLast() ? looseHere : 0;
            boolean[] mask = new boolean[n];
            for (int i = 0; i < n; i++) {
                mask[i] = i / cols >= LOWEST_LAYERS_OUT;
            }
            for (Map.Entry<String, Path> path : paths.entrySet()) {
                String mode = path.getValue().mode();
                int atTheBottom = "top".equals(mode) ? 3 : 1;
                IntPredicate isLoose = i -> loosePlant(s.palette(), s.blocks(), cols, i, atTheBottom);
                Smoother.Result r = run(s, mode, path.getValue().options(), path.getValue().masked() ? mask : null);
                changedPerPath.merge(path.getKey(), r.report().changedColumns(), Integer::sum);
                checkedPerPath.putIfAbsent(path.getKey(), 0);
                String label = s.name() + "/" + path.getKey();
                for (int i = 0; i < n; i++) {
                    if (!isLoose.test(i) || !POPPY.equals(r.palette().get(r.blocks()[i]))) {
                        continue;
                    }
                    checkedPerPath.merge(path.getKey(), 1, Integer::sum);
                    String where = label + " " + i % s.width() + "," + i / cols + "," + (i / s.width()) % s.length();
                    if (i + cols < n && isGround(s, i + cols) && !wholeBottom(r, i + cols)) {
                        over.add(where + ": " + r.palette().get(r.blocks()[i + cols]));
                    }
                    for (int j : sides(s, i)) {
                        if (isGround(s, j) && mask(s.palette().get(s.blocks()[j])) != mask(r.palette().get(r.blocks()[j]))) {
                            beside.add(where + ": " + s.palette().get(s.blocks()[j]) + " -> " + r.palette().get(r.blocks()[j]));
                        }
                    }
                    boolean aboveBefore = i + cols < n && !isAir(s.palette().get(s.blocks()[i + cols]));
                    boolean aboveAfter = i + cols < n && !isAir(r.palette().get(r.blocks()[i + cols]));
                    boolean sideBefore = false, sideAfter = false;
                    for (int j : sides(s, i)) {
                        sideBefore |= solid(s.palette().get(s.blocks()[j]));
                        sideAfter |= solid(r.palette().get(r.blocks()[j]));
                    }
                    if ((aboveBefore || sideBefore) && !(aboveBefore && aboveAfter || sideBefore && sideAfter)) {
                        floating.add(where);
                    }
                }
            }
        }
        int looseCount = loose, hangingCount = hangingLoose;
        List<String> unchanged = changedPerPath.entrySet().stream().filter(e -> e.getValue() == 0).map(Map.Entry::getKey).toList();
        List<String> unchecked = checkedPerPath.entrySet().stream().filter(e -> e.getValue() == 0).map(Map.Entry::getKey).toList();
        assertTrue(looseCount > 0 && hangingCount > 0, looseCount + " loose plants in the scenes, " + hangingCount
                + " of them in the scene of plants that hang below one another");
        assertAll(
                () -> assertEquals(List.of(), unchanged, "paths in which nothing changed"),
                () -> assertEquals(List.of(), unchecked, "paths that left no loose plant to check"),
                () -> assertTrue(over.isEmpty(), over.size() + " blocks over a loose plant lost part of their bottom, such as "
                        + first(over)),
                () -> assertTrue(beside.isEmpty(), beside.size() + " blocks beside a loose plant changed shape, such as "
                        + first(beside)),
                () -> assertTrue(floating.isEmpty(), floating.size() + " loose plants lost what held them, such as "
                        + first(floating)));
    }

    /**
     * A vine cell left under a taken one keeps a hold of its own. On rough cliffs with vines ({@link #roughCliffs}), in
     * every direction and in tiles, with and without a mask that leaves the lowest layers out, plants remove: where a
     * plant cell was taken and the cell straight under it is still a plant, that cell has a block on one of its four
     * sides that was neither air nor a plant before the smoothing, and still isn't. A piece the smoothing put there
     * doesn't hold it.
     */
    @Test
    void aVineCellLeftUnderATakenOneHasAHoldOfItsOwn() {
        List<String> loose = new ArrayList<>();
        Map<String, Integer> takenPerPath = new LinkedHashMap<>();
        for (long seed = 1; seed <= 3; seed++) {
            GoldenScenes.Scene s = roughCliffs(seed);
            int cols = s.length() * s.width(), n = s.blocks().length;
            boolean[] mask = new boolean[n];
            for (int i = 0; i < n; i++) {
                mask[i] = i / cols >= LOWEST_LAYERS_OUT;
            }
            for (String mode : List.of("directional", "tiles")) {
                for (boolean masked : new boolean[] {false, true}) {
                    String path = mode + (masked ? " with a mask" : "");
                    Smoother.Result r = run(s, mode, new Options(), masked ? mask : null);
                    takenPerPath.putIfAbsent(path, 0);
                    for (int i = cols; i < n; i++) {
                        if (!plantBefore(s, i) || POPPY.equals(r.palette().get(r.blocks()[i]))) {
                            continue;
                        }
                        takenPerPath.merge(path, 1, Integer::sum);
                        int j = i - cols;
                        if (!plantBefore(s, j) || !POPPY.equals(r.palette().get(r.blocks()[j]))) {
                            continue;
                        }
                        boolean held = false;
                        for (int k : sides(s, j)) {
                            held |= solid(s.palette().get(s.blocks()[k])) && solid(r.palette().get(r.blocks()[k]));
                        }
                        if (!held) {
                            loose.add(s.name() + "/" + path + " " + j % s.width() + "," + j / cols + ","
                                    + (j / s.width()) % s.length());
                        }
                    }
                }
            }
        }
        List<String> nothingTaken = takenPerPath.entrySet().stream().filter(e -> e.getValue() == 0)
                .map(Map.Entry::getKey).toList();
        assertAll(
                () -> assertEquals(List.of(), nothingTaken, "paths that took no plant cell"),
                () -> assertTrue(loose.isEmpty(), loose.size() + " vine cells left under a taken one without a hold of "
                        + "their own, such as " + first(loose)));
    }

    private static boolean plantBefore(GoldenScenes.Scene s, int i) {
        return POPPY.equals(s.palette().get(s.blocks()[i]));
    }

    /**
     * Rough cliffs, 24 x 24 and 22 high: stone up to y 17 with grass on top, west of a face that runs along z and
     * facing east. Its depth changes every two layers and every two rows of z, by 0 to 3 blocks, so it has steps and
     * ledges of varying depth. Vines hang in the air just east of the face's top, in every other row of z, and one
     * block further out in every third row: from the top layer down to the first block that isn't air, or to y 1.
     */
    private static GoldenScenes.Scene roughCliffs(long seed) {
        int h = 22, l = 24, w = 24, top = 17, stone = 1, grass = 2, poppy = 3;
        SplittableRandom rng = new SplittableRandom(seed);
        int[][] depth = new int[h][l];
        for (int y = 0; y < h; y += 2) {
            for (int z = 0; z < l; z += 2) {
                int d = 8 + rng.nextInt(4);
                for (int dy = 0; dy < 2 && y + dy < h; dy++) {
                    for (int dz = 0; dz < 2 && z + dz < l; dz++) {
                        depth[y + dy][z + dz] = d;
                    }
                }
            }
        }
        int[] blocks = new int[h * l * w];
        for (int z = 0; z < l; z++) {
            for (int y = 0; y <= top; y++) {
                for (int x = 0; x < depth[y][z]; x++) {
                    blocks[(y * l + z) * w + x] = y == top ? grass : stone;
                }
            }
        }
        for (int z = 0; z < l; z++) {
            for (int out = 0; out <= 1; out++) {
                if (out == 0 ? z % 2 != 0 : z % 3 != 0) {
                    continue;
                }
                int x = depth[top][z] + out;
                for (int y = top; y >= 1 && blocks[(y * l + z) * w + x] == 0; y--) {
                    blocks[(y * l + z) * w + x] = poppy;
                }
            }
        }
        return new GoldenScenes.Scene("rough cliffs " + seed, h, l, w,
                List.of(AIR, "minecraft:stone", "minecraft:grass_block", POPPY), blocks);
    }

    /**
     * Whether the block at i is a loose plant. Going down from it through plants: if the first other block is air, it
     * is. If the plants reach the bottom of the area, it is when their column, above and below i, is at least
     * atTheBottom blocks high: 1 in every direction, where more is read below than may change, and 3 in the top-only
     * smoother, where a plant on the lowest layer is mostly grass.
     */
    private static boolean loosePlant(List<String> palette, int[] blocks, int cols, int i, int atTheBottom) {
        if (table.kind3(palette.get(blocks[i])).category() != Table.DECOR) {
            return false;
        }
        for (int j = i - cols; j >= 0; j -= cols) {
            int category = table.kind3(palette.get(blocks[j])).category();
            if (category != Table.DECOR) {
                return category == Table.AIR;
            }
        }
        int high = 0;
        for (int j = i % cols; j < blocks.length; j += cols) {
            if (table.kind3(palette.get(blocks[j])).category() != Table.DECOR) {
                break;
            }
            high++;
        }
        return high >= atTheBottom;
    }

    /** A path of the loose-plant test: the mode, its options, and whether it runs with a mask. */
    private record Path(String mode, Options options, boolean masked) {
    }

    /** The blocks east, west, south and north of i, inside the area. */
    private static List<Integer> sides(GoldenScenes.Scene s, int i) {
        int w = s.width(), l = s.length(), x = i % w, z = (i / w) % l;
        List<Integer> out = new ArrayList<>();
        if (x + 1 < w) {
            out.add(i + 1);
        }
        if (x > 0) {
            out.add(i - 1);
        }
        if (z + 1 < l) {
            out.add(i + w);
        }
        if (z > 0) {
            out.add(i - w);
        }
        return out;
    }

    private static int mask(String state) {
        return table.kind3(state).mask();
    }

    private static boolean isAir(String state) {
        return table.kind3(state).category() == Table.AIR;
    }

    /** Neither air nor a plant. */
    private static boolean solid(String state) {
        int category = table.kind3(state).category();
        return category != Table.AIR && category != Table.DECOR;
    }

    /** Whether the block at i in the result fills its four bottom octants. */
    private static boolean wholeBottom(Smoother.Result r, int i) {
        return (table.kind3(r.palette().get(r.blocks()[i])).mask() & Octants.SLAB) == Octants.SLAB;
    }

    @Test
    void theSameSeedGivesTheSameResult() throws IOException {
        Options opts = new Options();
        opts.set("seed", "7");
        for (GoldenScenes.Scene s : scenes()) {
            for (String mode : List.of("directional", "tiles", "top")) {
                Smoother.Result first = run(s, mode, opts, null), again = run(s, mode, opts.copy(), null);
                assertArrayEquals(first.blocks(), again.blocks(), s.name() + "/" + mode);
                assertEquals(first.palette(), again.palette(), s.name() + "/" + mode);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------

    /** The golden scenes' inputs and three random hills. */
    private static List<GoldenScenes.Scene> scenes() throws IOException {
        List<GoldenScenes.Scene> out = new ArrayList<>();
        for (String name : GoldenScenes.NAMES) {
            out.add(GoldenScenes.scene(name));
        }
        for (long seed = 1; seed <= 3; seed++) {
            out.add(randomHills(seed));
        }
        return out;
    }

    /**
     * Hills in steps of two blocks, 32 x 32 and 24 high: stone, one to three blocks of dirt, and on top grass, or
     * stone in 8-block patches. Where a stone top at a step is cut to a vertical slab, the dirt under it shows, so
     * it takes the stone's colour.
     */
    private static GoldenScenes.Scene randomHills(long seed) {
        int h = 24, l = 32, w = 32;
        SplittableRandom rng = new SplittableRandom(seed);
        double[][] waves = new double[3][];
        for (int k = 0; k < waves.length; k++) {
            waves[k] = new double[] {1 + 2 * rng.nextDouble(), 0.6 * (rng.nextDouble() - 0.5), 0.6 * (rng.nextDouble() - 0.5),
                    2 * Math.PI * rng.nextDouble()};
        }
        int[] blocks = new int[h * l * w];
        for (int z = 0; z < l; z++) {
            for (int x = 0; x < w; x++) {
                double y = 10;
                for (double[] wave : waves) {
                    y += wave[0] * Math.sin(wave[1] * x + wave[2] * z + wave[3]);
                }
                int top = Math.clamp(2 * Math.round(y / 2), 4, h - 4);
                int dirt = 1 + rng.nextInt(3);
                boolean stoneTop = (x / 8 + z / 8) % 2 == 0;
                for (int yy = 0; yy <= top; yy++) {
                    blocks[(yy * l + z) * w + x] = yy == top ? (stoneTop ? 1 : 3) : yy >= top - dirt ? 2 : 1;
                }
            }
        }
        return new GoldenScenes.Scene("hills" + seed, h, l, w,
                List.of(AIR, "minecraft:stone", "minecraft:dirt", "minecraft:grass_block"), blocks);
    }

    /** Large ferns on a third of the tops that have room for them. */
    private static GoldenScenes.Scene withTallPlants(GoldenScenes.Scene s) {
        List<String> palette = new ArrayList<>(s.palette());
        int lower = palette.size(), upper = lower + 1;
        palette.add(PLANT_LOWER);
        palette.add(PLANT_UPPER);
        int[] blocks = s.blocks().clone(), tops = tops(s);
        int cols = s.length() * s.width();
        SplittableRandom rng = new SplittableRandom(11);
        for (int c = 0; c < cols; c++) {
            int top = tops[c];
            if (top >= 0 && top + 2 < s.height() && rng.nextInt(3) == 0
                    && table.kind3(s.palette().get(s.blocks()[top * cols + c])).category() == Table.TERRAIN
                    && AIR.equals(s.palette().get(s.blocks()[(top + 1) * cols + c]))
                    && AIR.equals(s.palette().get(s.blocks()[(top + 2) * cols + c]))) {
                blocks[(top + 1) * cols + c] = lower;
                blocks[(top + 2) * cols + c] = upper;
            }
        }
        return new GoldenScenes.Scene(s.name() + "+plants", s.height(), s.length(), s.width(), palette, blocks);
    }

    /** A poppy on every block of grass with air above it. */
    private static GoldenScenes.Scene withPoppiesOnGrass(GoldenScenes.Scene s) {
        List<String> palette = new ArrayList<>(s.palette());
        int poppy = palette.size(), grass = s.palette().indexOf("minecraft:grass_block");
        palette.add(POPPY);
        int[] blocks = s.blocks().clone();
        int cols = s.length() * s.width();
        for (int i = 0; i + cols < blocks.length; i++) {
            if (s.blocks()[i] == grass && AIR.equals(s.palette().get(s.blocks()[i + cols]))) {
                blocks[i + cols] = poppy;
            }
        }
        return new GoldenScenes.Scene(s.name() + "+poppies", s.height(), s.length(), s.width(), palette, blocks);
    }

    /** That scene with a second poppy on each poppy that has air above it: plants two blocks tall. */
    private static GoldenScenes.Scene withTallPoppiesOnGrass(GoldenScenes.Scene scene) {
        GoldenScenes.Scene s = withPoppiesOnGrass(scene);
        int[] blocks = s.blocks().clone();
        int cols = s.length() * s.width(), poppy = s.palette().indexOf(POPPY);
        for (int i = 0; i + cols < blocks.length; i++) {
            if (s.blocks()[i] == poppy && AIR.equals(s.palette().get(s.blocks()[i + cols]))) {
                blocks[i + cols] = poppy;
            }
        }
        return new GoldenScenes.Scene(s.name() + ", tall", s.height(), s.length(), s.width(), s.palette(), blocks);
    }

    /** The blocks of LEFT_ALONE on a quarter of the tops: chests and water on them, logs and waterlogged stairs in
     *  their place, bedrock under them. */
    private static GoldenScenes.Scene withBlocksToLeaveAlone(GoldenScenes.Scene s) {
        List<String> palette = new ArrayList<>(s.palette());
        int first = palette.size();
        palette.addAll(LEFT_ALONE);
        int[] blocks = s.blocks().clone(), tops = tops(s);
        int cols = s.length() * s.width();
        int[] dy = {1, 0, 1, 0, -1}; // where each goes, from the top
        SplittableRandom rng = new SplittableRandom(13);
        for (int c = 0; c < cols; c++) {
            int top = tops[c], kind = rng.nextInt(LEFT_ALONE.size());
            if (top >= 1 && top + 1 < s.height() && rng.nextInt(4) == 0) {
                blocks[(top + dy[kind]) * cols + c] = first + kind;
            }
        }
        return new GoldenScenes.Scene(s.name() + "+others", s.height(), s.length(), s.width(), palette, blocks);
    }

    /** A chest on the top of every third column: on its highest block of ground with air above it. */
    private static GoldenScenes.Scene withChestsOnTops(GoldenScenes.Scene s) {
        List<String> palette = new ArrayList<>(s.palette());
        int chest = palette.size();
        palette.add(CHEST);
        int[] blocks = s.blocks().clone();
        int cols = s.length() * s.width();
        for (int c = 0; c < cols; c++) {
            if (!everyThird(s, c)) {
                continue;
            }
            for (int y = s.height() - 2; y >= 0; y--) {
                int i = y * cols + c;
                if (isGround(s, i) && AIR.equals(s.palette().get(s.blocks()[i + cols]))) {
                    blocks[i + cols] = chest;
                    break;
                }
            }
        }
        return new GoldenScenes.Scene(s.name() + "+chests", s.height(), s.length(), s.width(), palette, blocks);
    }

    /** A hanging lantern under every block of ground with air under it, in every third column. */
    private static GoldenScenes.Scene withLanternsUnder(GoldenScenes.Scene s) {
        List<String> palette = new ArrayList<>(s.palette());
        int lantern = palette.size();
        palette.add(LANTERN);
        int[] blocks = s.blocks().clone();
        int cols = s.length() * s.width();
        for (int c = 0; c < cols; c++) {
            if (!everyThird(s, c)) {
                continue;
            }
            for (int y = 1; y < s.height(); y++) {
                int i = y * cols + c;
                if (isGround(s, i) && AIR.equals(s.palette().get(s.blocks()[i - cols]))) {
                    blocks[i - cols] = lantern;
                }
            }
        }
        return new GoldenScenes.Scene(s.name() + "+lanterns", s.height(), s.length(), s.width(), palette, blocks);
    }

    /** A hanging lantern in place of the block under the top of every third column, so the top hangs over it. */
    private static GoldenScenes.Scene withLanternsUnderTops(GoldenScenes.Scene s) {
        List<String> palette = new ArrayList<>(s.palette());
        int lantern = palette.size();
        palette.add(LANTERN);
        int[] blocks = s.blocks().clone(), tops = tops(s);
        int cols = s.length() * s.width();
        for (int c = 0; c < cols; c++) {
            if (everyThird(s, c) && tops[c] >= 1) {
                blocks[(tops[c] - 1) * cols + c] = lantern;
            }
        }
        return new GoldenScenes.Scene(s.name() + "+lanterns", s.height(), s.length(), s.width(), palette, blocks);
    }

    /** A poppy in every air cell of every third column that has ground beside it or over it and air under it. */
    private static GoldenScenes.Scene withLoosePlants(GoldenScenes.Scene s) {
        List<String> palette = new ArrayList<>(s.palette());
        int poppy = palette.size();
        palette.add(POPPY);
        int[] blocks = s.blocks().clone();
        int cols = s.length() * s.width();
        for (int i = cols; i < blocks.length; i++) {
            if (!everyThird(s, i % cols) || !isAir(s.palette().get(s.blocks()[i]))
                    || !isAir(s.palette().get(s.blocks()[i - cols]))) {
                continue;
            }
            boolean held = i + cols < blocks.length && isGround(s, i + cols);
            for (int j : sides(s, i)) {
                held |= isGround(s, j);
            }
            if (held) {
                blocks[i] = poppy;
            }
        }
        return new GoldenScenes.Scene(s.name() + "+loose plants", s.height(), s.length(), s.width(), palette, blocks);
    }

    /**
     * Plants that hang below one another, as vines do, 24 x 24 and 20 high. West of x 12, ground (grass on dirt on
     * stone) rises in steps from y 10 to y 13, one block higher where z / 6 is odd. East of it there is no ground down
     * to the bottom of the area, but a lip of ground two blocks thick sticks out at y 13 and 14, to x 12 to 15 as z
     * goes. The plants:
     * <ul>
     *   <li>on the cliff under the lip, at x 12 from y 12 down, in two rows of z in three: to the bottom of the area,
     *   or to y 6;</li>
     *   <li>in chains under the lip, in every other column, from y 12 down: to the bottom, 3 long, or 8 long;</li>
     *   <li>on the lip's front, from y 14 down past the lip into the air: to the bottom, or 6 long.</li>
     * </ul>
     */
    private static GoldenScenes.Scene hangingPlants() {
        int h = 20, l = 24, w = 24, stone = 1, dirt = 2, grass = 3, poppy = 4;
        int[] blocks = new int[h * l * w];
        for (int z = 0; z < l; z++) {
            int lipEnd = 13 + z % 4; // the first column east of the lip
            for (int x = 0; x < w; x++) {
                int top = x < 12 ? 10 + x / 3 + (z / 6) % 2 : x < lipEnd ? 14 : -1;
                int bottom = x < 12 ? 0 : 13;
                for (int y = bottom; y <= top; y++) {
                    blocks[(y * l + z) * w + x] = y == top ? grass : y >= top - 1 ? dirt : stone;
                }
            }
            int cliff = z % 3 == 0 ? 0 : z % 3 == 1 ? 6 : 13;
            for (int y = 12; y >= cliff; y--) {
                blocks[(y * l + z) * w + 12] = poppy;
            }
            for (int x = 13; x < lipEnd; x++) {
                if ((x + z) % 2 == 0) {
                    int end = switch ((x + z / 2) % 3) {
                        case 0 -> 0;
                        case 1 -> 10;
                        default -> 5;
                    };
                    for (int y = 12; y >= end; y--) {
                        blocks[(y * l + z) * w + x] = poppy;
                    }
                }
            }
            int front = z % 2 == 0 ? 0 : 9;
            for (int y = 14; y >= front; y--) {
                blocks[(y * l + z) * w + lipEnd] = poppy;
            }
        }
        return new GoldenScenes.Scene("hanging plants", h, l, w,
                List.of(AIR, "minecraft:stone", "minecraft:dirt", "minecraft:grass_block", POPPY), blocks);
    }

    /** One column in three, in a diagonal pattern. */
    private static boolean everyThird(GoldenScenes.Scene s, int column) {
        return (column % s.width() + 2 * (column / s.width())) % 3 == 0;
    }

    private static boolean isGround(GoldenScenes.Scene s, int i) {
        int category = table.kind3(s.palette().get(s.blocks()[i])).category();
        return category == Table.TERRAIN || category == Table.PIECE;
    }

    private static int count(int n, IntPredicate where) {
        int count = 0;
        for (int i = 0; i < n; i++) {
            count += where.test(i) ? 1 : 0;
        }
        return count;
    }

    /** Per column, the height of the highest block that is neither air nor a plant, or -1. */
    private static int[] tops(GoldenScenes.Scene s) {
        int cols = s.length() * s.width();
        int[] tops = new int[cols];
        for (int c = 0; c < cols; c++) {
            tops[c] = -1;
            for (int y = s.height() - 1; y >= 0; y--) {
                int category = table.kind3(s.palette().get(s.blocks()[y * cols + c])).category();
                if (category != Table.AIR && category != Table.DECOR) {
                    tops[c] = y;
                    break;
                }
            }
        }
        return tops;
    }

    /** A selection over the middle half of the area, from the median top there up to six blocks higher. */
    private static boolean[] box(GoldenScenes.Scene s) {
        int l = s.length(), w = s.width();
        int[] tops = tops(s);
        List<Integer> heights = new ArrayList<>();
        for (int z = l / 4; z < 3 * l / 4; z++) {
            for (int x = w / 4; x < 3 * w / 4; x++) {
                heights.add(tops[z * w + x]);
            }
        }
        Collections.sort(heights);
        int y0 = heights.get(heights.size() / 2);
        boolean[] inside = new boolean[s.blocks().length];
        for (int i = 0; i < inside.length; i++) {
            int x = i % w, z = (i / w) % l, y = i / (w * l);
            inside[i] = x >= w / 4 && x < 3 * w / 4 && z >= l / 4 && z < 3 * l / 4 && y >= y0 && y <= y0 + 6;
        }
        return inside;
    }

    /** A brush of radius 10 clicked on the top in the middle of the area. */
    private static boolean[] sphere(GoldenScenes.Scene s) {
        int l = s.length(), w = s.width(), cx = w / 2, cz = l / 2, cy = tops(s)[cz * w + cx];
        boolean[] inside = new boolean[s.blocks().length];
        for (int i = 0; i < inside.length; i++) {
            int x = i % w, z = (i / w) % l, y = i / (w * l);
            inside[i] = (x - cx) * (x - cx) + (y - cy) * (y - cy) + (z - cz) * (z - cz) <= 100;
        }
        return inside;
    }

    /** The tops-only brush: the columns within 10 of the middle of the area. */
    private static boolean[] disc(GoldenScenes.Scene s) {
        int l = s.length(), w = s.width(), cx = w / 2, cz = l / 2;
        boolean[] inside = new boolean[l * w];
        for (int c = 0; c < inside.length; c++) {
            int x = c % w, z = c / w;
            inside[c] = (x - cx) * (x - cx) + (z - cz) * (z - cz) <= 100;
        }
        return inside;
    }

    private static Smoother.Result run(GoldenScenes.Scene s, String mode, Options opts, boolean[] editable) {
        return switch (mode) {
            case "directional" -> Directional.smooth(s.blocks(), s.height(), s.length(), s.width(), s.palette(), table, opts,
                    editable, null);
            case "tiles" -> Tiles.smooth(s.blocks(), s.height(), s.length(), s.width(), s.palette(), table, opts, editable,
                    TILE, MARGIN, null);
            case "top" -> Smoother.smooth(s.blocks(), s.height(), s.length(), s.width(), s.palette(), table, opts, editable, null);
            default -> throw new IllegalArgumentException(mode);
        };
    }

    /** The blocks where says whose state the run changed, as "label x,y,z: before -> after". */
    private static List<String> changes(GoldenScenes.Scene s, Smoother.Result r, IntPredicate where, String label) {
        List<String> out = new ArrayList<>();
        int l = s.length(), w = s.width();
        for (int i = 0; i < s.blocks().length; i++) {
            if (!where.test(i)) {
                continue;
            }
            String before = BlockStates.normalize(s.palette().get(s.blocks()[i]));
            String after = BlockStates.normalize(r.palette().get(r.blocks()[i]));
            if (!before.equals(after)) {
                out.add(label + " " + i % w + "," + i / (w * l) + "," + (i / w) % l + ": " + before + " -> " + after);
            }
        }
        return out;
    }

    private static String first(List<String> lines) {
        return String.join("; ", lines.subList(0, Math.min(5, lines.size())));
    }
}
