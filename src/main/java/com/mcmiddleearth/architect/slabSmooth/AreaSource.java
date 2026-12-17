package com.mcmiddleearth.architect.slabSmooth;

import com.sk89q.worldedit.math.BlockVector3;
import org.bukkit.World;

import java.util.concurrent.CompletableFuture;

/** Where a smoothing job reads its terrain. A fake stands in for it in tests. */
interface AreaSource {

    /**
     * Starts reading min..max (inclusive) of a world. Call on the main thread; the future completes on the main thread.
     * It fails with a {@link NotGenerated} when part of the area hasn't been generated.
     */
    CompletableFuture<LoadedArea> load(World world, BlockVector3 min, BlockVector3 max);

    /** A chunk of the area that hasn't been generated. The job tells the player where it is, and what it is to their request. */
    final class NotGenerated extends Refusal {
        private final int chunkX, chunkZ;

        NotGenerated(int chunkX, int chunkZ) {
            super("Part of the area (chunk " + chunkX + ", " + chunkZ
                    + ") hasn't been generated; SlabSmooth only smooths existing terrain.");
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        int chunkX() {
            return chunkX;
        }

        int chunkZ() {
            return chunkZ;
        }
    }

    /** An area that has been read. Its chunks stay loaded until {@link #release}, so writing doesn't load them again. */
    interface LoadedArea {

        /** The blocks, clamped to the world's height, in a new WorldArea each time. Any thread. */
        WorldArea read();

        /** Lets the chunks unload. Main thread; a second call does nothing. */
        void release();
    }
}
