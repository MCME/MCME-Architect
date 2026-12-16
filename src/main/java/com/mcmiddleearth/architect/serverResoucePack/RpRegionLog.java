package com.mcmiddleearth.architect.serverResoucePack;

import com.mcmiddleearth.architect.Log;
import org.bukkit.command.CommandSender;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Writes to the log who made, changed or deleted an RP region, with the old values. Every change is saved at once and
 * can't be undone, so the log is where a region's earlier pack, weight and border can be found again.
 */
public final class RpRegionLog {

    private static final String NONE = "none";

    private RpRegionLog() {
    }

    public static void created(CommandSender by, RpRegion region) {
        Log.info(by.getName() + " created RP region " + region.getName() + ": " + allBut("name", describe(region)));
    }

    public static void removed(CommandSender by, RpRegion region) {
        Log.info(by.getName() + " removed RP region " + region.getName() + ": " + allBut("name", describe(region)));
    }

    /** Logs what differs between a region now and {@code before}, its earlier description; or nothing, if nothing does. */
    public static void changed(CommandSender by, Map<String, String> before, RpRegion region) {
        Map<String, String> now = describe(region);
        Set<String> keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(now.keySet());
        String changes = keys.stream()
                .filter(key -> !Objects.equals(before.get(key), now.get(key)))
                .map(key -> key + " " + before.getOrDefault(key, NONE) + " -> " + now.getOrDefault(key, NONE))
                .collect(Collectors.joining("; "));
        if (!changes.isEmpty()) {
            Log.info(by.getName() + " changed RP region " + before.get("name") + ": " + changes);
        }
    }

    /** A region's name, pack, weight and border, under the names its file uses. */
    @SuppressWarnings("unchecked")
    public static Map<String, String> describe(RpRegion region) {
        Map<String, String> description = new LinkedHashMap<>();
        description.put("name", region.getName());
        description.put("rp", text(region.getRp()));
        description.put("weight", text(region.getWeight()));
        try {
            new TreeMap<>((Map<String, Object>) region.saveToMap().get("region"))
                    .forEach((key, value) -> description.put(key, text(value)));
        } catch (RuntimeException e) {
            // WorldEdit has no name for a world that was unloaded. The region can still be looked at and deleted, so
            // its border is left out.
        }
        return description;
    }

    private static String allBut(String left, Map<String, String> description) {
        return description.entrySet().stream()
                .filter(entry -> !entry.getKey().equals(left))
                .map(entry -> entry.getKey() + " " + entry.getValue())
                .collect(Collectors.joining("; "));
    }

    private static String text(Object value) {
        if (value instanceof List<?> points) {
            return points.stream().map(String::valueOf).collect(Collectors.joining(" "));
        }
        return value == null || value.equals("") ? NONE : value.toString();
    }
}
