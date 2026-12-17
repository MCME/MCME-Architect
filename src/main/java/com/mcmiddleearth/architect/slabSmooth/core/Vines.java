package com.mcmiddleearth.architect.slabSmooth.core;

import java.util.List;

/**
 * What a vine is on. The table knows a plant only as a plant, so a plant hangs when there is air under it. A vine's block
 * state says more: a vine always hangs, also where it reaches the ground, and its properties name the sides it is on.
 */
final class Vines {

    private Vines() {
    }

    static final int EAST = 1, WEST = 2, SOUTH = 4, NORTH = 8, ANY = EAST | WEST | SOUTH | NORTH;
    /** For every other block: its state doesn't say what it is on. */
    static final int NO_VINE = -1;

    /**
     * The sides a vine is on, or {@link #NO_VINE}. 0 is a vine that is only on the block over it. A state that names no
     * properties could be on any side.
     */
    static int sides(String state) {
        BlockStates.Parsed parsed = BlockStates.parse(state);
        if (!parsed.name().equals("minecraft:vine")) {
            return NO_VINE;
        }
        if (parsed.props().isEmpty()) {
            return ANY;
        }
        int sides = 0;
        List<String> names = List.of("east", "west", "south", "north");
        for (int side = 0; side < names.size(); side++) {
            if ("true".equals(parsed.props().get(names.get(side)))) {
                sides |= 1 << side;
            }
        }
        return sides;
    }

    /** Whether a plant is on the given side: of a vine those its state names, of any other plant every side. */
    static boolean on(int sides, int side) {
        return sides == NO_VINE || (sides & side) != 0;
    }

    /**
     * The octants ({@link Octants}) that a piece must fill to hold a vine that has it on the given side. They are on the
     * piece's opposite side: a vine with the piece to its west is on the piece's east side.
     */
    static int facing(int side) {
        return switch (side) {
            case WEST -> 0b10101010;
            case EAST -> 0b01010101;
            case NORTH -> 0b11001100;
            case SOUTH -> 0b00110011;
            default -> throw new IllegalArgumentException("side " + side);
        };
    }
}
