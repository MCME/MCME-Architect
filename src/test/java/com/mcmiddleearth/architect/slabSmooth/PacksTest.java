package com.mcmiddleearth.architect.slabSmooth;

import com.mcmiddleearth.architect.slabSmooth.core.Table;
import com.sk89q.worldedit.math.BlockVector3;
import com.sun.net.httpserver.HttpServer;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Packs on a tiny pack (a zip), a tiny client jar (a zip) and an inventory folder, with a fake source of packs. The
 * pack holds stone and its model; the jar holds the slab pieces (so both zips are needed); more.yml adds bricks.
 */
class PacksTest {

    private static final String WORKER = "Architect SlabSmooth packs";
    private static final String MC = "26.2", ARCHITECT = "3.4.0";

    @TempDir
    Path dir;
    private Path data, zip, jar, inventory;
    private final List<Packs> opened = new ArrayList<>();
    private final List<String> infos = Collections.synchronizedList(new ArrayList<>());
    private final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
    private Logger log;
    private Fake fake;
    private final AtomicLong clock = new AtomicLong(1_000_000);
    /** Whether packs may be downloaded; the client jar is always the one in the test folder. */
    private boolean download;
    /** The default pack and the overrides of the next Packs made. */
    private String defaultPack = "Human";
    private Map<String, SlabSmoothSettings.PackOverride> overrides = Map.of();

    /** The made-up source of packs: one pack, Human, whose zip is already in the data folder. */
    private final class Fake implements PackSources {
        final Set<String> inventoryThreads = ConcurrentHashMap.newKeySet(), sourceThreads = ConcurrentHashMap.newKeySet();
        /** The priorities of the threads that ran a check: each check asks for the pack's source first. */
        final Set<Integer> checkPriorities = ConcurrentHashMap.newKeySet();
        final AtomicInteger regionCalls = new AtomicInteger(), sourceCalls = new AtomicInteger();
        volatile CountDownLatch gate; // while set, asking for the inventory waits for it
        volatile CountDownLatch entered; // counted down when something waits at the gate
        volatile String region, current;
        volatile Set<String> inBoxes = Set.of();
        volatile Source source; // null: no download address
        volatile List<String> known = List.of("Human");

        @Override
        public List<String> packs() {
            return known;
        }

        @Override
        public Path inventory(String pack) {
            inventoryThreads.add(Thread.currentThread().getName());
            CountDownLatch g = gate;
            if (g != null) {
                CountDownLatch e = entered;
                if (e != null) {
                    e.countDown();
                }
                try {
                    g.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            return inventory;
        }

        @Override
        public Source source(String pack) {
            sourceThreads.add(Thread.currentThread().getName());
            checkPriorities.add(Thread.currentThread().getPriority());
            sourceCalls.incrementAndGet();
            return source;
        }

        @Override
        public String regionPack(Location location) {
            regionCalls.incrementAndGet();
            return region;
        }

        @Override
        public Set<String> regionPacksIn(World world, BlockVector3 min, BlockVector3 max) {
            return inBoxes;
        }

        @Override
        public String currentPack(Player player) {
            return current;
        }
    }

    @BeforeEach
    void setUp() throws IOException {
        data = dir.resolve("data");
        zip = data.resolve("packs").resolve("Human.zip");
        jar = dir.resolve("client.jar");
        inventory = dir.resolve("inventory");
        Files.createDirectories(zip.getParent());
        Files.createDirectories(inventory);
        writeZip(zip, Map.of(
                "pack.mcmeta", "{}",
                "assets/minecraft/blockstates/stone.json", "{\"variants\": {\"\": {\"model\": \"block/rock\"}}}",
                "assets/minecraft/models/block/rock.json", model("block/rock", 16)));
        writeZip(jar, Map.of(
                "assets/minecraft/blockstates/comparator.json", "{\"variants\": {\"facing=north\": {\"model\": \"block/rock_slab\"}}}",
                "assets/minecraft/models/block/rock_slab.json", model("block/rock", 8),
                "assets/minecraft/blockstates/bricks.json", "{\"variants\": {\"\": {\"model\": \"block/brick\"}}}",
                "assets/minecraft/models/block/brick.json", model("block/brick", 16),
                "assets/minecraft/blockstates/purpur_slab.json", "{\"variants\": {\"type=bottom\": {\"model\": \"block/brick_slab\"}}}",
                "assets/minecraft/models/block/brick_slab.json", model("block/brick", 8)));
        Files.writeString(inventory.resolve("terra.yml"), """
                Items:
                  rock:
                    type: VANILLA
                    itemMaterial: stone
                    category: Terra
                    display: Rock
                  rock_slab:
                    type: BLOCK
                    blockData: "minecraft:comparator[facing=north]"
                    display: Rock slab
                    collection:
                      indirect: rock
                """);
        fake = new Fake();
        log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        log.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                (r.getLevel().intValue() >= Level.WARNING.intValue() ? warnings : infos).add(r.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
    }

    @AfterEach
    void closePacks() {
        opened.forEach(Packs::close);
    }

    private static String model(String texture, int top) {
        return """
                {"textures": {"t": "%s"}, "elements": [{"from": [0, 0, 0], "to": [16, %d, 16], "faces": {
                  "up": {"texture": "#t"}, "down": {"texture": "#t"}, "north": {"texture": "#t"},
                  "south": {"texture": "#t"}, "east": {"texture": "#t"}, "west": {"texture": "#t"}}}]}""".formatted(texture, top);
    }

    private static void writeZip(Path file, Map<String, String> entries) throws IOException {
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> e : new LinkedHashMap<>(entries).entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
    }

    /** Adds a second terrain material, bricks, to the inventory. */
    private void addBricks() throws IOException {
        Files.writeString(inventory.resolve("more.yml"), """
                Items:
                  bricks:
                    type: VANILLA
                    itemMaterial: bricks
                    category: Terra
                    display: Bricks
                  brick_slab:
                    type: BLOCK
                    blockData: "minecraft:purpur_slab[type=bottom]"
                    display: Brick slab
                    collection:
                      indirect: bricks
                """);
    }

    private SlabSmoothSettings settings() {
        return new SlabSmoothSettings(defaultPack, download, List.of("Terra"), List.of("Plant", "Crop"), 10, jar.toString(),
                overrides, 12, 65536, 8_000_000L, 120, Map.of());
    }

    private Packs packs() {
        return packs(MC, s -> true, s -> false);
    }

    private Packs packs(String minecraft, Predicate<String> validState, Predicate<String> hasBlockEntity) {
        return packs(new Packs.Versions(minecraft, ARCHITECT), validState, hasBlockEntity);
    }

    private Packs packs(Packs.Versions versions, Predicate<String> validState, Predicate<String> hasBlockEntity) {
        Packs p = new Packs(log, data, settings(), fake, versions, validState, hasBlockEntity, clock::get);
        opened.add(p);
        return p;
    }

    private static Packs.Choice human() {
        return new Packs.Choice("Human", "default");
    }

    /** Asks until the table is there (the first asks say to try again). */
    private Table await(Packs packs) {
        return await(packs, t -> true);
    }

    private Table await(Packs packs, Predicate<Table> wanted) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        String last = "";
        while (System.nanoTime() < end) {
            try {
                Table t = packs.table(human(), false);
                if (wanted.test(t)) {
                    return t;
                }
            } catch (Refusal e) {
                last = e.getMessage();
            }
            sleep(10);
        }
        return fail("no table after 30 s; " + last + "; " + packs.status() + "; " + warnings);
    }

    /**
     * Waits until no check of Human is under way. The worker publishes a table, or says a build failed, a moment before
     * its check ends, and a check under way keeps another from starting.
     */
    private void awaitCheckEnded(Packs packs) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (packs.checking("Human")) {
            if (System.nanoTime() > end) {
                fail("the check of Human didn't end in 30 s: " + packs.status() + "; " + warnings);
            }
            sleep(5);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static List<String> names(Table table) {
        return table.materials.stream().map(m -> m.name).toList();
    }

    private long count(List<String> lines, String start) {
        synchronized (lines) {
            return lines.stream().filter(l -> l.startsWith(start)).count();
        }
    }

    /** Overwrites a file with garbage of the same size and gives it back its date. */
    private static void spoil(Path file) throws IOException {
        FileTime time = Files.getLastModifiedTime(file);
        Files.write(file, new byte[(int) Files.size(file)]);
        Files.setLastModifiedTime(file, time);
    }

    /** Writes every inventory file again with the bytes it has, as Architect does at every start, and a later date. */
    private void rewriteUnchanged() throws IOException {
        try (Stream<Path> files = Files.list(inventory)) {
            for (Path file : files.toList()) {
                FileTime before = Files.getLastModifiedTime(file);
                Files.write(file, Files.readAllBytes(file));
                Files.setLastModifiedTime(file, FileTime.fromMillis(before.toMillis() + 60_000));
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------

    @Test
    void noThreadStartsUntilItIsNeeded() {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (workerThreads() > 0 && System.nanoTime() < end) {
            sleep(20); // one of an earlier test, still ending
        }
        Packs packs = packs();
        packs.names();
        packs.status();
        packs.choose(null, null, null);
        assertEquals(0, workerThreads(), "after the constructor and calls that read nothing");
        assertThrows(Refusal.class, () -> packs.table(human(), false));
        await(packs);
        assertEquals(1, workerThreads(), "started by the first table");
    }

    private static long workerThreads() {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals(WORKER) && t.isAlive()).count();
    }

    @Test
    void aPackIsBuiltOnTheWorkerThreadNotTheCaller() {
        Packs packs = packs();
        await(packs);
        String caller = Thread.currentThread().getName();
        assertFalse(fake.inventoryThreads.isEmpty());
        assertFalse(fake.sourceThreads.isEmpty());
        assertEquals(Set.of(WORKER), fake.inventoryThreads, "caller was " + caller);
        assertEquals(Set.of(WORKER), fake.sourceThreads, "caller was " + caller);
    }

    // A build takes seconds of CPU. The worker's thread is made by the first ask, and a new thread takes the priority of
    // the one that makes it: on the server Paper's main thread, at 8. It must run at the lowest, as the job worker does.
    @Test
    void theWorkerRunsAtTheLowestPriority() throws InterruptedException {
        Packs packs = packs();
        Thread mainLike = new Thread(() -> {
            try {
                packs.table(human(), false);
            } catch (Refusal firstAsk) {
                // try again: the worker has started
            }
        }, "main-like");
        mainLike.setPriority(8);
        mainLike.start();
        mainLike.join();
        await(packs);

        assertEquals(Set.of(Thread.MIN_PRIORITY), fake.checkPriorities);
    }

    @Test
    void theFirstAskSaysWhereToSeeWhenItIsReady() {
        fake.gate = new CountDownLatch(1); // the worker has started but can't get on
        Packs packs = packs();
        Refusal e = assertThrows(Refusal.class, () -> packs.table(human(), false));
        assertEquals("Reading the Human pack (default) for the first time; /sls packs shows when it is ready.", e.getMessage());
        assertThrows(Refusal.class, () -> packs.table(human(), true), "still reading");
        fake.gate.countDown();
        Table table = await(packs);
        assertEquals(1, table.materials.size());
        assertEquals(Table.TERRAIN, table.kind3("minecraft:stone").category());
    }

    @Test
    void aSavedTableLoadsWithoutOpeningTheZipOrTheJar() throws IOException {
        Packs first = packs();
        List<String> built = names(await(first));
        first.close();
        assertEquals(1, count(infos, "Pack Human:"));
        assertTrue(Files.isRegularFile(data.resolve("tables").resolve("Human.json")));
        assertTrue(Files.isRegularFile(data.resolve("tables").resolve("Human-report.txt")));
        assertTrue(Files.isRegularFile(data.resolve("tables").resolve("Human.fingerprint")));
        spoil(zip);
        spoil(jar); // opening either now would fail

        infos.clear();
        warnings.clear();
        Packs second = packs();
        Table table = await(second);

        assertEquals(built, names(table));
        assertEquals(Table.TERRAIN, table.kind3("minecraft:stone").category());
        assertTrue(infos.stream().anyMatch(l -> l.startsWith("Pack Human: loaded the saved table (")), infos.toString());
        assertEquals(1, count(infos, "Pack Human:"), infos.toString());
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals(built, names(second.table(human(), true)), "the blocks-all table too");
    }

    // Architect writes every inventory file again at each start, with a later date and the same bytes. A restart still
    // loads the saved table, and opens neither the zip nor the jar.
    @Test
    void aRewrittenButUnchangedInventoryLoadsTheSavedTable() throws IOException {
        Packs first = packs();
        List<String> built = names(await(first));
        first.close();
        rewriteUnchanged();
        spoil(zip);
        spoil(jar); // opening either now would fail

        infos.clear();
        warnings.clear();
        Table table = await(packs());

        assertEquals(built, names(table));
        assertTrue(infos.stream().anyMatch(l -> l.startsWith("Pack Human: loaded the saved table (")), infos.toString());
        assertEquals(1, count(infos, "Pack Human:"), infos.toString());
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    // The same size and date, but other bytes: only the content tells, and the table is built again.
    @Test
    void aChangedInventoryContentStillBuildsAgain() throws IOException {
        Packs first = packs();
        await(first);
        first.close();
        Path terra = inventory.resolve("terra.yml");
        FileTime time = Files.getLastModifiedTime(terra);
        String text = Files.readString(terra, StandardCharsets.UTF_8);
        String changed = text.replace("display: Rock slab", "display: Rock half");
        assertFalse(changed.equals(text));
        assertEquals(text.length(), changed.length(), "the same size");
        Files.writeString(terra, changed, StandardCharsets.UTF_8);
        Files.setLastModifiedTime(terra, time);
        infos.clear();

        assertEquals(1, await(packs()).materials.size());

        assertEquals(1, count(infos, "Pack Human: 1 terrain materials"), infos.toString());
        assertEquals(0, count(infos, "Pack Human: loaded"), infos.toString());
    }

    // The check every few seconds uses the same fingerprint, so a rewrite with the same bytes is no change.
    @Test
    void aRewriteWithTheSameContentIsNoChange() throws Exception {
        Packs packs = packs();
        Table old = await(packs);
        awaitCheckEnded(packs);
        rewriteUnchanged();

        clock.addAndGet(6_000); // past the pause between change checks
        assertSame(old, packs.table(human(), false), "this ask starts a check");
        awaitCheckEnded(packs);

        assertEquals(1, count(infos, "Pack Human:"), "built once, not again: " + infos);
        assertSame(old, packs.table(human(), false));
    }

    @Test
    void prewarmLoadsTheSavedTableOfTheDefaultPack() {
        Packs first = packs();
        await(first);
        first.close();
        infos.clear();

        Packs second = packs();
        second.prewarm();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (count(infos, "Pack Human: loaded") == 0 && System.nanoTime() < end) {
            sleep(10);
        }
        assertEquals(1, count(infos, "Pack Human: loaded the saved table"), infos.toString());
        assertEquals(1, second.table(human(), false).materials.size());
    }

    @Test
    void theReportSaysWhichConfigKeysChangeTheTable() throws IOException {
        await(packs());

        String report = Files.readString(data.resolve("tables").resolve("Human-report.txt"), StandardCharsets.UTF_8);
        for (String key : List.of("slabSmooth.overrides.Human.terrain", "slabSmooth.overrides.Human.exclude",
                "slabSmooth.overrides.Human.pairs")) {
            assertTrue(report.contains(key), key + " in\n" + report);
        }
    }

    @Test
    void aDamagedSavedTableBuildsAgain() throws IOException {
        Packs first = packs();
        await(first);
        first.close();
        Files.writeString(data.resolve("tables").resolve("Human.json"), "{\"materials\": [", StandardCharsets.UTF_8);
        infos.clear();

        Table table = await(packs());

        assertEquals(1, table.materials.size());
        assertEquals(1, count(infos, "Pack Human: 1 terrain materials"), infos.toString());
        assertEquals(0, count(infos, "Pack Human: loaded"), infos.toString());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("saved table can't be used")), warnings.toString());
    }

    @Test
    void aSavedTableOfTheWrongShapeBuildsAgain() throws IOException {
        Packs first = packs();
        await(first);
        first.close();
        Files.writeString(data.resolve("tables").resolve("Human.json"), "{\"name\": \"x\"}", StandardCharsets.UTF_8);
        infos.clear();

        assertEquals(1, await(packs()).materials.size());
        assertEquals(1, count(infos, "Pack Human: 1 terrain materials"), infos.toString());
    }

    @Test
    void aDifferentServerVersionBuildsAgain() {
        Packs first = packs();
        await(first);
        first.close();
        infos.clear();

        Table table = await(packs("26.3", s -> true, s -> false));

        assertEquals(1, table.materials.size());
        assertEquals(1, count(infos, "Pack Human: 1 terrain materials"), infos.toString());
        assertEquals(0, count(infos, "Pack Human: loaded"), infos.toString());
    }

    // A fix to how tables are built comes with a new Architect, so a table saved by the one before isn't trusted.
    @Test
    void aDifferentArchitectVersionBuildsAgain() {
        Packs first = packs();
        await(first);
        first.close();
        infos.clear();

        Table table = await(packs(new Packs.Versions(MC, "3.4.1"), s -> true, s -> false));

        assertEquals(1, table.materials.size());
        assertEquals(1, count(infos, "Pack Human: 1 terrain materials"), infos.toString());
        assertEquals(0, count(infos, "Pack Human: loaded"), infos.toString());
    }

    @Test
    void aRebuildSaysWhetherItStartedOne() throws Exception {
        Packs packs = packs();
        await(packs);
        awaitCheckEnded(packs);
        fake.gate = new CountDownLatch(1);
        fake.entered = new CountDownLatch(1);
        try {
            assertTrue(packs.rebuild("Human"), "started");
            assertTrue(fake.entered.await(30, TimeUnit.SECONDS), "the worker is checking the pack");
            assertFalse(packs.rebuild("Human"), "a check is under way, so nothing new starts");
        } finally {
            fake.gate.countDown();
            fake.gate = null;
        }
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (count(infos, "Pack Human:") < 2 && System.nanoTime() < end) {
            sleep(10);
        }
        assertEquals(2, count(infos, "Pack Human:"), "built once more, not twice: " + infos);

        packs.close();
        assertFalse(packs.rebuild("Human"), "closed: nothing starts");
    }

    // Another pack's name can start with this one's, as Human-Night's does with Human: a download of Human deletes only
    // Human's own older zips. The pack is served from this machine only.
    @Test
    void aDownloadDeletesOnlyThisPacksOlderZips() throws Exception {
        byte[] served = Files.readAllBytes(zip);
        Files.delete(zip); // not in the data folder, so it is downloaded
        Path cache = data.resolve("cache").resolve("packs");
        Files.createDirectories(cache);
        Path night = Files.writeString(cache.resolve("Human-Night-0123456789ab.zip"), "another pack's zip");
        Path older = Files.writeString(cache.resolve("Human-aaaaaaaaaaaa.zip"), "an older Human zip");
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/Human.zip", exchange -> {
            exchange.sendResponseHeaders(200, served.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(served);
            }
        });
        server.start();
        try {
            fake.source = new PackSources.Source("http://127.0.0.1:" + server.getAddress().getPort() + "/Human.zip", "");
            download = true;

            assertEquals(1, await(packs()).materials.size(), "built from the download");

            assertTrue(Files.exists(night), "another pack's zip stays");
            assertFalse(Files.exists(older), "this pack's older zip goes");
            try (Stream<Path> files = Files.list(cache)) {
                assertEquals(1, files.filter(p -> p.getFileName().toString().matches("Human-[0-9a-f]{12}\\.zip")).count(),
                        "and the new one is there");
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void aChangedClientJarBuildsAgain() throws IOException {
        Packs first = packs();
        await(first);
        first.close();
        Files.setLastModifiedTime(jar, FileTime.fromMillis(Files.getLastModifiedTime(jar).toMillis() + 60_000));
        infos.clear();

        await(packs());

        assertEquals(1, count(infos, "Pack Human: 1 terrain materials"), infos.toString());
    }

    @Test
    void aChangedInventoryBuildsAgainAndKeepsTheOldTableMeanwhile() throws Exception {
        Packs packs = packs();
        Table old = await(packs);
        assertEquals(1, old.materials.size());

        addBricks();
        fake.entered = new CountDownLatch(1);
        fake.gate = new CountDownLatch(1);
        clock.addAndGet(6_000); // past the pause between change checks
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!fake.entered.await(10, TimeUnit.MILLISECONDS) && System.nanoTime() < end) {
            assertSame(old, packs.table(human(), false), "the check hasn't started");
        }
        assertEquals(0, fake.entered.getCount(), "the worker reached the inventory");

        assertSame(old, packs.table(human(), false), "the old table stays while the new one is made");
        fake.gate.countDown();
        fake.gate = null;
        Table rebuilt = await(packs, t -> t != old);

        assertEquals(2, rebuilt.materials.size());
        assertEquals(1, old.materials.size());
    }

    @Test
    void changesAreLookedForAtMostEveryFiveSeconds() throws Exception {
        Packs packs = packs();
        Table old = await(packs);
        awaitCheckEnded(packs);
        addBricks();

        for (int i = 0; i < 5; i++) {
            assertSame(old, packs.table(human(), false), "no check inside the pause");
            sleep(50);
        }
        clock.addAndGet(5_001);
        Table rebuilt = await(packs, t -> t != old);
        assertEquals(2, rebuilt.materials.size());
    }

    @Test
    void aFailedBuildKeepsTheOldTable() throws Exception {
        Packs packs = packs();
        Table old = await(packs);
        awaitCheckEnded(packs);
        Files.write(zip, new byte[] {1, 2, 3}); // not a zip

        clock.addAndGet(6_000);
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (count(warnings, "Pack Human:") == 0 && System.nanoTime() < end) {
            assertSame(old, packs.table(human(), false));
            sleep(10);
        }

        assertEquals(1, count(warnings, "Pack Human:"), warnings.toString());
        assertSame(old, packs.table(human(), false));
        assertTrue(packs.status().get(0).contains("still using the previous table"), packs.status().toString());
        // not tried again every few seconds
        clock.addAndGet(6_000);
        for (int i = 0; i < 6; i++) {
            assertSame(old, packs.table(human(), false));
            sleep(50);
        }
        assertEquals(1, count(warnings, "Pack Human:"), warnings.toString());
    }

    @Test
    void errorsInABuildAreCaught() {
        AtomicBoolean explode = new AtomicBoolean(true);
        Packs packs = packs(MC, s -> {
            if (explode.get()) {
                throw new OutOfMemoryError("test");
            }
            return true;
        }, s -> false);
        assertThrows(Refusal.class, () -> packs.table(human(), false));
        awaitCheckEnded(packs); // the status shows the error once the check has ended
        assertTrue(packs.status().get(0).contains("failed"), packs.status().toString());
        assertTrue(packs.status().get(0).contains("test"), packs.status().toString());
        Refusal e = assertThrows(Refusal.class, () -> packs.table(human(), false));
        assertTrue(e.getMessage().contains("can't be used"), e.getMessage());

        explode.set(false);
        awaitCheckEnded(packs);
        packs.rebuild("Human");

        assertEquals(1, await(packs).materials.size(), "the worker thread survived the error");
        assertTrue(packs.status().get(0).contains("ready"), packs.status().toString());
    }

    // The worker is held up at the inventory, so every ask comes while the first check is still under way: only one
    // check may have been handed over, however many threads ask (a single worker would hide a second build, so the
    // number of checks is what is counted).
    @Test
    void twoThreadsAskingAtOnceBuildOnce() throws Exception {
        fake.gate = new CountDownLatch(1);
        fake.entered = new CountDownLatch(1);
        Packs packs = packs();
        int askers = 8;
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < askers; i++) {
            Thread t = new Thread(() -> {
                try {
                    start.await();
                    packs.table(human(), false);
                } catch (Refusal | InterruptedException e) {
                    // the first ask: try again
                }
            });
            t.start();
            threads.add(t);
        }
        start.countDown();
        for (Thread t : threads) {
            t.join(60_000);
        }
        assertTrue(fake.entered.await(30, TimeUnit.SECONDS), "the worker started its check");
        fake.gate.countDown();
        Table table = await(packs);
        sleep(300); // a second check, if one was handed over, would run now
        assertSame(table, await(packs));
        assertEquals(1, fake.sourceCalls.get(), "one check for eight asks");
        assertEquals(1, count(infos, "Pack Human:"), infos.toString());
    }

    @Test
    void validStateAndHasBlockEntityReachTheBuilder() {
        Set<String> valid = ConcurrentHashMap.newKeySet(), entity = ConcurrentHashMap.newKeySet();
        Table all = await(packs(MC, s -> {
            valid.add(s);
            return true;
        }, s -> {
            entity.add(s);
            return false;
        }));
        assertEquals(1, all.materials.size());
        assertTrue(valid.stream().anyMatch(s -> s.startsWith("minecraft:stone")), valid.toString());
        assertTrue(entity.stream().anyMatch(s -> s.startsWith("minecraft:stone")), entity.toString());

        // a server that doesn't know stone, or one that says it has a block entity, gets no material from it
        setUpAnotherDataFolder();
        assertEquals(0, await(packs(MC, s -> !s.startsWith("minecraft:stone"), s -> false)).materials.size());
        setUpAnotherDataFolder();
        assertEquals(0, await(packs(MC, s -> true, s -> s.startsWith("minecraft:stone"))).materials.size());
    }

    /** A new data folder, so no saved table of an earlier Packs is used. */
    private void setUpAnotherDataFolder() {
        try {
            Path moved = dir.resolve("data" + opened.size());
            Files.createDirectories(moved.resolve("packs"));
            Files.copy(zip, moved.resolve("packs").resolve("Human.zip"));
            data = moved;
            zip = moved.resolve("packs").resolve("Human.zip");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // /architect reload makes new packs, which take the old packs' tables: no pack is read again, and nobody is told to
    // try again.
    @Test
    void anAdoptedTableIsUsedAtOnceAndNotBuiltAgain() {
        Packs first = packs();
        Table old = await(first);
        Table oldAll = first.table(human(), true);
        awaitCheckEnded(first);
        infos.clear();
        int checks = fake.sourceCalls.get();

        Packs second = packs();
        second.adopt(first);
        first.close();

        assertSame(old, second.table(human(), false), "at once, without a refusal");
        assertSame(oldAll, second.table(human(), true), "the blocks-all table too");
        awaitCheckEnded(second);
        assertTrue(fake.sourceCalls.get() > checks, "the first use checked the pack");
        assertEquals(0, count(infos, "Pack Human:"), "neither built nor loaded from the saved file: " + infos);
        assertSame(old, second.table(human(), false));
        assertTrue(second.status().get(0).startsWith("Human: ready, 1 terrain materials"), second.status().toString());
    }

    @Test
    void anAdoptedPackWhoseSettingsChangedKeepsItsTableUntilTheRebuildIsReady() throws Exception {
        Packs first = packs();
        Table old = await(first);
        awaitCheckEnded(first);
        infos.clear();
        overrides = Map.of("Human", new SlabSmoothSettings.PackOverride(Set.of(), Set.of("rock"), Map.of()));

        Packs second = packs();
        second.adopt(first);
        first.close();
        fake.entered = new CountDownLatch(1);
        fake.gate = new CountDownLatch(1);
        try {
            assertSame(old, second.table(human(), false), "the first answer is the old table");
            assertTrue(fake.entered.await(30, TimeUnit.SECONDS), "the worker is checking the pack");
            assertSame(old, second.table(human(), false), "the old table stays while the new one is made");
        } finally {
            fake.gate.countDown();
            fake.gate = null;
        }
        Table rebuilt = await(second, t -> t != old);

        assertEquals(0, rebuilt.materials.size(), "built with the new override");
        assertEquals(1, count(infos, "Pack Human:"), infos.toString());
        assertTrue(infos.stream().anyMatch(l -> l.contains("(inventory, pack or settings changed, ")), infos.toString());
    }

    @Test
    void aPackThatIsGoneIsNotAdopted() {
        Packs first = packs();
        await(first);
        awaitCheckEnded(first);
        fake.known = List.of("Elven");

        Packs second = packs();
        second.adopt(first);
        first.close();

        assertFalse(second.names().contains("Human"), second.names().toString());
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        String message = "";
        while (!message.contains("can't be used") && System.nanoTime() < end) {
            try {
                second.table(human(), false);
                fail("the table of a pack that is gone");
            } catch (Refusal e) {
                message = e.getMessage();
            }
            sleep(10);
        }
        assertTrue(message.contains("no such pack"), message);
    }

    // The last build failed after a change, so the old packs wouldn't try again before the retry time. The new packs
    // try at their first check, since the pack's fingerprint isn't the one its table was built from.
    @Test
    void anAdoptedPackWhoseLastBuildFailedIsTriedAgainAndKeepsItsTable() throws Exception {
        AtomicBoolean explode = new AtomicBoolean();
        Predicate<String> validState = s -> {
            if (explode.get()) {
                throw new IllegalStateException("test");
            }
            return true;
        };
        Packs first = packs(MC, validState, s -> false);
        Table old = await(first);
        awaitCheckEnded(first);
        addBricks();
        explode.set(true);
        clock.addAndGet(6_000);
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (count(warnings, "Pack Human:") == 0 && System.nanoTime() < end) {
            assertSame(old, first.table(human(), false));
            sleep(10);
        }
        awaitCheckEnded(first);
        assertEquals(1, count(warnings, "Pack Human:"), warnings.toString());
        explode.set(false);
        infos.clear();

        Packs second = packs(MC, validState, s -> false);
        second.adopt(first);
        first.close();
        assertFalse(second.status().get(0).contains("failed"), "the error stays with the old packs: " + second.status());
        fake.entered = new CountDownLatch(1);
        fake.gate = new CountDownLatch(1);
        try {
            assertSame(old, second.table(human(), false), "the first answer is the old table");
            assertTrue(fake.entered.await(30, TimeUnit.SECONDS), "the worker is checking the pack");
            assertSame(old, second.table(human(), false), "the old table stays while the new one is made");
        } finally {
            fake.gate.countDown();
            fake.gate = null;
        }
        Table rebuilt = await(second, t -> t != old);

        assertEquals(2, rebuilt.materials.size());
        assertEquals(1, count(infos, "Pack Human: 2 terrain materials"), infos.toString());
    }

    // The old packs are downloading a new release of the pack at the reload. The new packs show the table they took,
    // ready, not the old packs' "getting the pack".
    @Test
    void aPackBeingReadAtTheReloadShowsTheStatusOfItsReadyTable() throws Exception {
        download = true;
        Packs first = packs();
        Table old = await(first); // from the zip in the data folder
        awaitCheckEnded(first);
        byte[] served = Files.readAllBytes(zip);
        Files.delete(zip);
        CountDownLatch asked = new CountDownLatch(1), release = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/Human.zip", exchange -> {
            asked.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(200, served.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(served);
            }
        });
        server.start();
        try {
            fake.source = new PackSources.Source("http://127.0.0.1:" + server.getAddress().getPort() + "/Human.zip", "");
            clock.addAndGet(6_000);
            assertSame(old, first.table(human(), false), "this ask starts a check, which downloads the pack");
            assertTrue(asked.await(30, TimeUnit.SECONDS), "the download has started");
            assertTrue(first.status().get(0).startsWith("Human: reading... getting the pack"), first.status().toString());

            Packs second = packs();
            second.adopt(first);

            assertTrue(second.status().get(0).startsWith("Human: ready, 1 terrain materials"), second.status().toString());
        } finally {
            release.countDown();
            first.close();
            server.stop(0);
        }
    }

    // Nothing prewarmed the new packs (no loaded world has SlabSmooth on), so their first use checks the pack.
    @Test
    void anAdoptedPackIsCheckedAtItsFirstUse() throws IOException {
        Packs first = packs();
        Table old = await(first);
        awaitCheckEnded(first);

        Packs second = packs();
        second.adopt(first);
        first.close();
        addBricks();

        assertSame(old, second.table(human(), false), "the first answer is the old table");
        assertEquals(2, await(second, t -> t != old).materials.size(), "and its check found the change");
    }

    @Test
    void prewarmChecksEveryAdoptedPack() throws IOException {
        Packs first = packs();
        Table old = await(first);
        awaitCheckEnded(first);
        defaultPack = "Elven"; // not Human: only the adoption makes the prewarm check Human
        fake.known = List.of("Human", "Elven");
        infos.clear();

        Packs second = packs();
        second.adopt(first);
        first.close();
        addBricks();
        second.prewarm();

        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (count(infos, "Pack Human: 2 terrain materials") == 0 && System.nanoTime() < end) {
            sleep(10);
        }
        assertEquals(1, count(infos, "Pack Human: 2 terrain materials"), "rebuilt without anyone asking: " + infos);
        assertEquals(2, second.table(human(), false).materials.size());
        assertEquals(1, old.materials.size());
    }

    @Test
    void twoReloadsInARowKeepTheTable() {
        Packs first = packs();
        Table old = await(first);
        awaitCheckEnded(first);
        infos.clear();

        Packs second = packs();
        second.adopt(first);
        first.close();
        Packs third = packs();
        third.adopt(second); // before the second packs checked anything
        second.close();

        assertSame(old, third.table(human(), false));
        awaitCheckEnded(third);
        assertEquals(0, count(infos, "Pack Human:"), infos.toString());
        assertSame(old, third.table(human(), false));
    }

    @Test
    void theChoiceFollowsNamedRegionYourPackDefault() {
        Packs packs = packs();
        Player player = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Player.class},
                (proxy, method, args) -> method.getName().equals("hashCode") ? 1 : method.getName().equals("equals") ? proxy == args[0] : null);
        Location somewhere = new Location(null, 1, 2, 3);
        fake.region = "Elven";
        fake.current = "Dwarf";

        assertEquals(new Packs.Choice("Orc", "set"), packs.choose(player, somewhere, "Orc"));
        assertEquals(new Packs.Choice("Elven", "region"), packs.choose(player, somewhere, null));
        assertEquals("Elven", packs.regionPack(somewhere));
        fake.inBoxes = Set.of("Elven", "Orc");
        assertEquals(Set.of("Elven", "Orc"), packs.regionPacksIn(null, BlockVector3.at(0, 0, 0), BlockVector3.at(1, 1, 1)));
        int calls = fake.regionCalls.get();
        assertEquals(new Packs.Choice("Dwarf", "your pack"), packs.choose(player, null, null), "a null location looks up no region");
        assertEquals(calls, fake.regionCalls.get());
        fake.region = null;
        assertEquals(new Packs.Choice("Dwarf", "your pack"), packs.choose(player, somewhere, null));
        fake.current = null;
        assertEquals(new Packs.Choice("Human", "default"), packs.choose(player, somewhere, null));
        assertEquals(new Packs.Choice("Human", "default"), packs.choose(null, null, null));
        assertEquals("Human", packs.defaultPack());
    }

    @Test
    void anUnknownPackSaysSo() {
        Packs packs = packs();
        Packs.Choice choice = new Packs.Choice("Nobody", "set");
        assertThrows(Refusal.class, () -> packs.table(choice, false));
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        String message = "";
        while (!message.contains("can't be used") && System.nanoTime() < end) {
            sleep(10);
            try {
                packs.table(choice, false);
            } catch (Refusal e) {
                message = e.getMessage();
            }
        }
        assertTrue(message.contains("no such pack"), message);
    }
}
