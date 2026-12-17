package com.mcmiddleearth.architect.slabSmooth.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/** The supported-ground search must give the same answer as the simple version with scratch arrays and a boxed queue. */
class SupportTest {

    private static final List<String> PALETTE = List.of("minecraft:air", "minecraft:stone");

    @Test
    void supportedAgreesWithTheVersionBefore() {
        for (int seed = 1; seed <= 300; seed++) {
            SplittableRandom rnd = new SplittableRandom(seed);
            int w = 1 + rnd.nextInt(9), l = 1 + rnd.nextInt(9), h = 1 + rnd.nextInt(9);
            boolean[] ground = ground(rnd, w * l * h);
            int minThickness = 1 + rnd.nextInt(12);
            assertArrayEquals(referenceSupported(ground, h, l * w, minThickness),
                    Smoother.supported(ground, h, l * w, minThickness), "seed " + seed);
        }
    }

    @Test
    void worldSupportAgreesWithTheVersionBefore() throws Exception {
        Table table = TestTables.handMade();
        for (int seed = 1; seed <= 300; seed++) {
            SplittableRandom rnd = new SplittableRandom(seed);
            int w = 1 + rnd.nextInt(9), l = 1 + rnd.nextInt(9), h = 1 + rnd.nextInt(9);
            int n = w * l * h;
            boolean[] ground = ground(rnd, n);
            int[] blocks = new int[n];
            for (int i = 0; i < n; i++) {
                blocks[i] = ground[i] ? 1 : 0;
            }
            int minThickness = 1 + rnd.nextInt(12);
            Directional.World world = new Directional.World(blocks, h, l, w, PALETTE, table);
            boolean[] first = world.support(minThickness);
            assertArrayEquals(referenceSupport(ground, h, l, w, minThickness), first, "first call, seed " + seed);
            // Change some blocks, as the directions before one do, and ask again on the same World.
            for (int k = 0; k < 1 + n / 4; k++) {
                int i = rnd.nextInt(n);
                world.blocks[i] = rnd.nextBoolean() ? 1 : 0;
                ground[i] = world.blocks[i] == 1;
            }
            boolean[] second = world.support(minThickness);
            assertArrayEquals(referenceSupport(ground, h, l, w, minThickness), second, "second call, seed " + seed);
            assertNotSame(first, second);
            // The first answer is kept by the caller: a later call must not have changed it.
            boolean[] firstCopy = first.clone();
            int j = rnd.nextInt(n);
            world.blocks[j] = 1 - world.blocks[j];
            ground[j] = world.blocks[j] == 1;
            boolean[] third = world.support(1 + rnd.nextInt(12));
            assertArrayEquals(firstCopy, first, "first answer kept, seed " + seed);
            assertNotSame(second, third);
        }
    }

    private static boolean[] ground(SplittableRandom rnd, int n) {
        double chance = 0.2 + 0.6 * rnd.nextDouble();
        boolean[] ground = new boolean[n];
        for (int i = 0; i < n; i++) {
            ground[i] = rnd.nextDouble() < chance;
        }
        return ground;
    }

    // The 3.4.0 bodies, as they were.

    private static boolean[] referenceSupported(boolean[] ground, int height, int cols, int minThickness) {
        boolean[] out = new boolean[ground.length];
        int[] below = new int[ground.length];
        int[] above = new int[ground.length];
        for (int y = 0; y < height; y++) {
            for (int c = 0; c < cols; c++) {
                int i = y * cols + c;
                below[i] = ground[i] ? (y > 0 ? below[i - cols] : 0) + 1 : 0;
            }
        }
        for (int y = height - 1; y >= 0; y--) {
            for (int c = 0; c < cols; c++) {
                int i = y * cols + c;
                above[i] = ground[i] ? (y + 1 < height ? above[i + cols] : 0) + 1 : 0;
            }
        }
        for (int y = 0; y < height; y++) {
            for (int c = 0; c < cols; c++) {
                int i = y * cols + c;
                int run = below[i] + above[i] - 1;
                out[i] = ground[i] && (run >= minThickness || below[i] == y + 1);
            }
        }
        return out;
    }

    private static boolean[] referenceSupport(boolean[] ground, int h, int l, int w, int minThickness) {
        int n = h * l * w;
        boolean[] out = referenceSupported(ground, h, l * w, minThickness);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int i = 0; i < n; i++) {
            if (out[i]) {
                queue.add(i);
            }
        }
        while (!queue.isEmpty()) {
            int i = queue.poll();
            int x = i % w, z = (i / w) % l, y = i / (w * l);
            for (int d = 0; d < 6; d++) {
                int nx = x + Octants.DX[d], ny = y + Octants.DY[d], nz = z + Octants.DZ[d];
                if (nx < 0 || nx >= w || ny < 0 || ny >= h || nz < 0 || nz >= l) {
                    continue;
                }
                int j = (ny * l + nz) * w + nx;
                if (ground[j] && !out[j]) {
                    out[j] = true;
                    queue.add(j);
                }
            }
        }
        return out;
    }
}
