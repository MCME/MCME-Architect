package com.mcmiddleearth.architect.slabSmooth;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlabSmoothSettingsTest {

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(text);
        return config;
    }

    @Test
    void aMissingSectionGivesTheDefaults() {
        List<String> warnings = new ArrayList<>();
        assertSame(SlabSmoothSettings.DEFAULTS, SlabSmoothSettings.from(null, warnings::add));
        SlabSmoothSettings d = SlabSmoothSettings.DEFAULTS;
        assertEquals("Human", d.defaultPack());
        assertTrue(d.download());
        assertEquals(List.of("Terra"), d.terrainCategories());
        assertEquals(List.of("Plant", "Crop"), d.plantCategories());
        assertEquals(10, d.lookTolerance());
        assertEquals("", d.clientJar());
        assertEquals(12, d.maxBrushRadius());
        assertEquals(65536, d.maxColumns());
        assertEquals(8_000_000L, d.maxCells());
        assertEquals(120, d.maxSeconds());
        assertTrue(d.overrides().isEmpty());
        assertTrue(d.defaults().isEmpty());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void anEmptySectionGivesTheDefaultsWithoutWarnings() throws Exception {
        List<String> warnings = new ArrayList<>();
        SlabSmoothSettings s = SlabSmoothSettings.from(yaml("a: 1").createSection("x"), warnings::add);
        assertEquals(SlabSmoothSettings.DEFAULTS, s);
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void valuesAreRead() throws Exception {
        List<String> warnings = new ArrayList<>();
        SlabSmoothSettings s = SlabSmoothSettings.from(yaml("""
                defaultPack: Elven
                download: false
                terrainCategories: [Terra, Rock]
                plantCategories: []
                lookTolerance: 0
                vanilla:
                  clientJar: C:/mc/client.jar
                brush:
                  maxRadius: 20
                selection:
                  maxColumns: 1000
                  maxCells: 20000000
                  maxSeconds: 30
                defaults:
                  band: 2
                  sigma: 1.5
                  mode: cut
                """), warnings::add);
        assertEquals("Elven", s.defaultPack());
        assertEquals(false, s.download());
        assertEquals(List.of("Terra", "Rock"), s.terrainCategories());
        assertEquals(List.of(), s.plantCategories());
        assertEquals(0, s.lookTolerance());
        assertEquals("C:/mc/client.jar", s.clientJar());
        assertEquals(20, s.maxBrushRadius());
        assertEquals(1000, s.maxColumns());
        assertEquals(20_000_000L, s.maxCells());
        assertEquals(30, s.maxSeconds());
        assertEquals(Map.of("band", "2", "sigma", "1.5", "mode", "cut"), s.defaults());
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void aNonPositiveLimitFallsBackAndWarns() throws Exception {
        List<String> warnings = new ArrayList<>();
        SlabSmoothSettings s = SlabSmoothSettings.from(yaml("""
                brush:
                  maxRadius: 0
                selection:
                  maxColumns: -5
                  maxCells: lots
                  maxSeconds: 0.5
                lookTolerance: -1
                """), warnings::add);
        assertEquals(12, s.maxBrushRadius());
        assertEquals(65536, s.maxColumns());
        assertEquals(8_000_000L, s.maxCells());
        assertEquals(120, s.maxSeconds());
        assertEquals(10, s.lookTolerance());
        assertEquals(5, warnings.size(), warnings.toString());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("brush.maxRadius")), warnings.toString());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("selection.maxColumns")), warnings.toString());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("selection.maxCells")), warnings.toString());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("selection.maxSeconds")), warnings.toString());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("lookTolerance")), warnings.toString());
    }

    /** The limit at a key, as the settings have it. */
    private static long limit(SlabSmoothSettings s, String path) {
        return switch (path) {
            case "brush.maxRadius" -> s.maxBrushRadius();
            case "selection.maxColumns" -> s.maxColumns();
            case "selection.maxCells" -> s.maxCells();
            case "selection.maxSeconds" -> s.maxSeconds();
            default -> throw new AssertionError(path);
        };
    }

    // A brush click works on FAWE's thread, a smoothing counts its blocks in an int, and a job holds the server's one
    // lock: a limit set higher than is safe is cut to its cap, and the log says so.
    @ParameterizedTest(name = "{0} at most {1}")
    @CsvSource({"brush.maxRadius, 32", "selection.maxColumns, 1048576", "selection.maxCells, 32000000",
            "selection.maxSeconds, 600"})
    void aLimitAboveItsCapIsCutToItAndWarns(String path, long cap) {
        for (long tooHigh : new long[] {cap + 1, 5_000_000_000L}) {
            List<String> warnings = new ArrayList<>();
            YamlConfiguration config = new YamlConfiguration();
            config.set(path, tooHigh);
            assertEquals(cap, limit(SlabSmoothSettings.from(config, warnings::add), path), tooHigh + " is cut to the cap");
            assertEquals(1, warnings.size(), warnings.toString());
            assertTrue(warnings.get(0).contains(path) && warnings.get(0).contains("at most " + cap), warnings.get(0));
        }
        List<String> warnings = new ArrayList<>();
        YamlConfiguration config = new YamlConfiguration();
        config.set(path, cap);
        assertEquals(cap, limit(SlabSmoothSettings.from(config, warnings::add), path), "the cap itself is allowed");
        assertEquals(List.of(), warnings);
    }

    @Test
    void aBadDefaultOptionIsLeftOutAndWarns() throws Exception {
        List<String> warnings = new ArrayList<>();
        SlabSmoothSettings s = SlabSmoothSettings.from(yaml("""
                defaults:
                  band: 2
                  band2: 1
                  sigma: 99
                  mode: sideways
                """), warnings::add);
        assertEquals(Map.of("band", "2"), s.defaults());
        assertEquals(3, warnings.size(), warnings.toString());
    }

    @Test
    void overridesAreRead() throws Exception {
        List<String> warnings = new ArrayList<>();
        SlabSmoothSettings s = SlabSmoothSettings.from(yaml("""
                overrides:
                  Human:
                    terrain: [moss, mud]
                    exclude: [lava_rock]
                    pairs:
                      grass: [grass_slab, grass_stairs]
                      sand: sand_slab
                  Elven:
                    exclude: [x]
                """), warnings::add);
        SlabSmoothSettings.PackOverride human = s.overrides().get("Human");
        assertEquals(Set.of("moss", "mud"), human.terrain());
        assertEquals(Set.of("lava_rock"), human.exclude());
        assertEquals(Map.of("grass", List.of("grass_slab", "grass_stairs"), "sand", List.of("sand_slab")), human.pairs());
        SlabSmoothSettings.PackOverride elven = s.overrides().get("Elven");
        assertEquals(Set.of(), elven.terrain());
        assertEquals(Set.of("x"), elven.exclude());
        assertEquals(Map.of(), elven.pairs());
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    private static final String TOP_KEYS = "defaultPack, download, terrainCategories, plantCategories, lookTolerance, vanilla, "
            + "overrides, brush, selection, defaults";

    private static List<String> warningsFor(String text) throws Exception {
        List<String> warnings = new ArrayList<>();
        SlabSmoothSettings.from(yaml(text), warnings::add);
        return warnings;
    }

    @Test
    void aMisspeltKeyIsReported() throws Exception {
        assertEquals(List.of("selection.maxColums is not a setting, so it is ignored "
                        + "(settings here: maxColumns, maxCells, maxSeconds)"),
                warningsFor("""
                        selection:
                          maxColums: 100
                          maxCells: 1000
                        """));
        assertEquals(List.of("vanilla.clientjar is not a setting, so it is ignored (settings here: clientJar)"),
                warningsFor("vanilla:\n  clientjar: x\n"));
        assertEquals(List.of("brush.radius is not a setting, so it is ignored (settings here: maxRadius)"),
                warningsFor("brush:\n  radius: 4\n"));
    }

    @Test
    void anUnknownKeyAtTheTopIsReported() throws Exception {
        assertEquals(List.of("defaultpack is not a setting, so it is ignored (settings here: " + TOP_KEYS + ")"),
                warningsFor("defaultpack: Elven\ndownload: false\n"));
    }

    @Test
    void anUnknownKeyUnderAnOverrideIsReported() throws Exception {
        assertEquals(List.of("overrides.Human.terain is not a setting, so it is ignored "
                        + "(settings here: terrain, exclude, pairs)"),
                warningsFor("""
                        overrides:
                          Human:
                            terain: [moss]
                            exclude: [lava_rock]
                        """));
    }

    @Test
    void anUnknownKeyIsStillKeptOutOfTheSettings() throws Exception {
        SlabSmoothSettings s = SlabSmoothSettings.from(yaml("download: false\nbogus: 1\n"), w -> { });
        assertEquals(false, s.download());
    }

    @Test
    void theUnknownKeysUnderDefaultsKeepTheirOwnWarning() throws Exception {
        List<String> warnings = warningsFor("defaults:\n  band2: 1\n");
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).startsWith("defaults.band2: "), warnings.get(0));
    }

    @Test
    void everyKnownKeyTogetherGivesNoWarning() throws Exception {
        // The example in config.yml, with its # taken off, and what that example leaves out: the keys of an override.
        List<String> warnings = new ArrayList<>();
        SlabSmoothSettings.from(configYmlExample().getConfigurationSection("slabSmooth"), warnings::add);
        assertEquals(List.of(), warnings);
        assertEquals(List.of(), warningsFor("""
                defaultPack: Human
                download: true
                terrainCategories: [Terra]
                plantCategories: []
                lookTolerance: 10
                vanilla:
                  clientJar: ''
                brush:
                  maxRadius: 12
                selection:
                  maxColumns: 65536
                  maxCells: 8000000
                  maxSeconds: 120
                overrides:
                  Human:
                    terrain: [moss]
                    exclude: [lava_rock]
                    pairs:
                      grass: [grass_slab]
                defaults:
                  band: 3
                """));
    }

    /** The slabSmooth block that config.yml shows, as YAML without its first #. */
    private static YamlConfiguration configYmlExample() throws Exception {
        String text;
        try (java.io.InputStream in = SlabSmoothSettings.class.getClassLoader().getResourceAsStream("config.yml")) {
            assertTrue(in != null, "config.yml is not on the class path");
            text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        List<String> lines = text.lines().toList();
        int start = lines.indexOf("#slabSmooth:");
        assertTrue(start >= 0, "config.yml shows the slabSmooth section");
        StringBuilder section = new StringBuilder(lines.get(start).substring(1)).append('\n');
        for (int i = start + 1; i < lines.size() && lines.get(i).startsWith("#    "); i++) {
            section.append(lines.get(i).substring(1)).append('\n');
        }
        return yaml(section.toString());
    }

    @Test
    void aKeyThatShouldHoldASectionButHoldsSomethingElseIsReported() throws Exception {
        for (String key : List.of("vanilla", "brush", "selection", "overrides", "defaults")) {
            assertEquals(List.of(key + " must hold settings of its own, not '12'; left out"), warningsFor(key + ": 12\n"), key);
        }
        assertEquals(List.of("overrides.Human.pairs must hold settings of its own, not 'grass'; left out"),
                warningsFor("overrides:\n  Human:\n    pairs: grass\n"));
    }

    @Test
    void anOverrideListThatIsNoListIsReported() throws Exception {
        List<String> warnings = new ArrayList<>();
        SlabSmoothSettings s = SlabSmoothSettings.from(yaml("""
                overrides:
                  Human:
                    terrain: moss
                    exclude: 5
                """), warnings::add);
        assertEquals(List.of("overrides.Human.terrain must be a list of inventory keys; left out",
                "overrides.Human.exclude must be a list of inventory keys; left out"), warnings);
        assertEquals(Set.of(), s.overrides().get("Human").terrain());
    }

    @Test
    void emptyThingsStayQuiet() throws Exception {
        assertEquals(List.of(), warningsFor("overrides:\ndefaults:\nbrush:\n"));
        assertEquals(List.of(), warningsFor("overrides: {}\ndefaults: {}\n"));
        assertEquals(List.of(), warningsFor("overrides:\n  Human:\n    terrain:\n    exclude: []\n"));
    }
}
