package com.mcmiddleearth.architect.slabSmooth.core;

/**
 * Thrown by the algorithm when a {@link WorkBudget} runs out. Nothing has been changed when it is thrown: the
 * algorithm only returns blocks at the very end. {@link #limit} says which limit was hit, for the reply to the player;
 * the message says it too, for the log.
 */
public final class TooMuchWork extends RuntimeException {

    /** What ran out: the time, the surfaces one pass may have, or the thread, which was interrupted. */
    public enum Limit { TIME, SURFACES, INTERRUPTED }

    private final Limit limit;

    public TooMuchWork(Limit limit, String message) {
        super(message);
        this.limit = limit;
    }

    public Limit limit() {
        return limit;
    }
}
