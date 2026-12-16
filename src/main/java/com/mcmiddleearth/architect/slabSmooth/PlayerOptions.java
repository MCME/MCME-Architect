package com.mcmiddleearth.architect.slabSmooth;

import com.mcmiddleearth.architect.slabSmooth.core.Options;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Each player's smoothing options and named pack. A brush click reads them from FAWE's threads while commands change
 * them on the main thread, so nothing handed out is ever changed afterwards. A player's entry holds only what the
 * player changed, option name to value, as an unmodifiable map that is replaced as a whole on every change, so a
 * reader sees the old entry or the new one and never half a change. Every reader gets a copy of the options, built from
 * the defaults and that entry. A value the player set stays theirs, also when it equals the default; the rest follows
 * the defaults. A player who changed nothing has no entry.
 */
final class PlayerOptions {

    private final Options defaults;
    private final Map<UUID, Map<String, String>> changes = new ConcurrentHashMap<>();
    private final Map<UUID, String> packs = new ConcurrentHashMap<>();

    /** @param defaults copied, so later changes to it don't reach anyone */
    PlayerOptions(Options defaults) {
        this.defaults = defaults.copy();
    }

    /**
     * New defaults, with every player's own changes from previous kept on top of them. A player's named pack is kept
     * only if packKnown accepts it. Previous is only read. Main thread.
     *
     * @param defaults copied, so later changes to it don't reach anyone
     */
    PlayerOptions(Options defaults, PlayerOptions previous, Predicate<String> packKnown) {
        this(defaults);
        previous.changes.forEach((player, own) -> {
            Options probe = this.defaults.copy();
            Map<String, String> kept = new HashMap<>();
            own.forEach((name, value) -> {
                try {
                    probe.set(name, value);
                    kept.put(name, value);
                } catch (IllegalArgumentException e) {
                    // an option or value this build no longer takes: the player gets the default
                }
            });
            if (!kept.isEmpty()) {
                changes.put(player, Map.copyOf(kept));
            }
        });
        previous.packs.forEach((player, pack) -> {
            if (packKnown.test(pack)) {
                packs.put(player, pack);
            }
        });
    }

    /** A copy of the player's options: the defaults until the player sets something. Any thread. */
    Options of(UUID player) {
        Options result = defaults.copy();
        Map<String, String> own = changes.get(player);
        if (own != null) {
            own.forEach(result::set);
        }
        return result;
    }

    /**
     * Stores the value as Options spells it, so "3" for sigma is kept as "3.0".
     *
     * @throws IllegalArgumentException for an unknown name or a bad value; nothing changes then
     */
    void set(UUID player, String name, String value) {
        changes.compute(player, (id, old) -> {
            Options probe = defaults.copy();
            if (old != null) {
                old.forEach(probe::set);
            }
            probe.set(name, value);
            Map<String, String> next = new HashMap<>(old == null ? Map.of() : old);
            next.put(name, probe.values().get(name));
            return Map.copyOf(next);
        });
    }

    /** Back to the defaults and to the automatic pack. */
    void reset(UUID player) {
        changes.remove(player);
        packs.remove(player);
    }

    /** The pack this player named, or null for the automatic choice. */
    String namedPack(UUID player) {
        return packs.get(player);
    }

    /** @param pack null for the automatic choice */
    void namePack(UUID player, String pack) {
        if (pack == null) {
            packs.remove(player);
        } else {
            packs.put(player, pack);
        }
    }
}
