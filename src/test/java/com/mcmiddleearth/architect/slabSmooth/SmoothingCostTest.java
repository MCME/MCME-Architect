package com.mcmiddleearth.architect.slabSmooth;

import com.mcmiddleearth.architect.slabSmooth.core.GoldenScenes;
import com.mcmiddleearth.architect.slabSmooth.core.Options;
import com.mcmiddleearth.architect.slabSmooth.core.Smoother;
import com.mcmiddleearth.architect.slabSmooth.core.TestTables;
import com.mcmiddleearth.architect.slabSmooth.core.Tiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.lang.management.ManagementFactory;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prints what smoothing the largest default area costs in memory and time, so a change to the algorithm can be compared
 * with the one before. Skipped unless run with -Dslabsmooth.measure=true.
 */
class SmoothingCostTest {

    private static final int SIZE = 246;
    private static final int HEIGHT = 122;

    @Test
    @EnabledIfSystemProperty(named = "slabsmooth.measure", matches = "true")
    void reportsWhatTheLargestDefaultAreaCosts() throws Exception {
        GoldenScenes.Scene scene = GoldenScenes.scene("hillside");
        int extra = HEIGHT - scene.height();
        int[] blocks = new int[HEIGHT * SIZE * SIZE];
        for (int y = 0; y < HEIGHT; y++) {
            int sy = Math.max(0, y - extra);
            for (int z = 0; z < SIZE; z++) {
                for (int x = 0; x < SIZE; x++) {
                    blocks[(y * SIZE + z) * SIZE + x] =
                            scene.blocks()[(sy * scene.length() + z % scene.length()) * scene.width() + x % scene.width()];
                }
            }
        }
        Options opts = new Options();
        var table = TestTables.handMade();

        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        long bytesBefore = threads.getThreadAllocatedBytes(thread);
        long start = System.nanoTime();
        Smoother.Result result = Tiles.smooth(blocks, HEIGHT, SIZE, SIZE, scene.palette(), table, opts, null,
                WorldArea.TILE, Tiles.margin(opts), null);
        long millis = (System.nanoTime() - start) / 1_000_000;
        long bytes = threads.getThreadAllocatedBytes(thread) - bytesBefore;

        int changed = result.report().changedColumns();
        System.out.printf(Locale.ROOT, "SlabSmooth cost: %.1f MB allocated, %d ms, %d columns changed%n",
                bytes / (1024.0 * 1024.0), millis, changed);
        assertTrue(changed > 0, "some columns should change");
    }
}
