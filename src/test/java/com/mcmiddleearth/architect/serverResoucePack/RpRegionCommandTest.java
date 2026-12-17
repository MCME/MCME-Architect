package com.mcmiddleearth.architect.serverResoucePack;

import com.mcmiddleearth.architect.ArchitectPlugin;
import com.mcmiddleearth.architect.serverResoucePack.RegionEditConversation.RegionEditPrompt;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Polygonal2DRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.world.World;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.conversations.ConversationContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Who may list, make, edit and delete RP regions, and what Architect's log says of each change. The tests have no
// WorldEdit plugin, so /rp create stops at the WorldEdit step. One mock/load per class.
class RpRegionCommandTest {

    private static final String SWITCHER = "architect.resourcePackSwitcher";
    private static final String REGIONS = "architect.resourcePackRegions";
    private static final String DELETE = "architect.resourcePackRegions.delete";
    private static final String ADMIN = "architect.resourcePackAdmin";
    private static final String WORLD = "world";
    private static final String UNKNOWN_PACK = "Resource pack not found.";
    private static final String NO_PERMISSION = "you don't have permission";

    private static ServerMock server;
    private static ArchitectPlugin plugin;
    private static final List<String> tellraw = new ArrayList<>();

    private final List<String> log = new CopyOnWriteArrayList<>();
    private final Handler handler = new Handler() {
        @Override
        public void publish(LogRecord record) {
            log.add(record.getMessage());
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @BeforeAll
    static void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(ArchitectPlugin.class);
        server.getCommandMap().register("minecraft", new Command("tellraw") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                tellraw.add(String.join(" ", args));
                return true;
            }
        });
        server.addSimpleWorld(WORLD);
    }

    @AfterAll
    static void tearDown() {
        if (MockBukkit.isMocked()) {
            MockBukkit.unmock();
        }
    }

    @BeforeEach
    void listenToTheLog() {
        List.copyOf(RpManager.getRegions().keySet()).forEach(RpManager::removeRegion);
        plugin.getLogger().addHandler(handler);
    }

    @AfterEach
    void leaveTheLog() {
        plugin.getLogger().removeHandler(handler);
    }

    // ---- who may do what

    @Test
    void aRegionEditorListsMakesAndEditsRegions() {
        region("Edoras", cuboid());
        PlayerMock editor = player(REGIONS);

        assertTrue(answersTo(editor, "rp list").stream().anyMatch(line -> line.contains("Edoras")), "lists");
        assertTrue(answersTo(editor, "rp create Fresh").stream().anyMatch(line -> line.contains("needs WorldEdit")),
                "reaches the WorldEdit step of create");
        answersTo(editor, "rp edit Edoras");
        assertTrue(editor.isConversing(), "the region editor is open");
    }

    @Test
    void aRegionEditorCannotDeleteARegion() {
        region("Edoras", cuboid());
        PlayerMock editor = player(REGIONS);

        List<String> answers = answersTo(editor, "rp remove Edoras");

        assertTrue(answers.stream().anyMatch(line -> line.contains(NO_PERMISSION)), "told why, but got " + answers);
        assertNotNull(RpManager.getRegion("Edoras"), "the region stays");
        assertTrue(file("Edoras").exists(), "its file stays");
    }

    @ParameterizedTest
    @ValueSource(strings = {"server Human v1 26.2", "server remove Human 26.2", "calcsha Human", "release Human v1 Title",
            "dropdb", "dropdb confirm"})
    void aRegionEditorGetsNoneOfThePackCommands(String command) {
        for (String permission : List.of(REGIONS, DELETE)) {
            List<String> answers = answersTo(player(permission), "rp " + command);

            assertEquals(1, answers.size(), permission + ": " + answers);
            assertTrue(answers.get(0).contains(UNKNOWN_PACK), permission + ": " + answers);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {DELETE, ADMIN})
    void whoMayDeleteRegionsMayAlsoListAndEditThem(String permission) {
        region("Edoras", cuboid());
        PlayerMock staff = player(permission);

        assertTrue(answersTo(staff, "rp list").stream().anyMatch(line -> line.contains("Edoras")), "lists");
        answersTo(staff, "rp edit Edoras");
        assertTrue(staff.isConversing(), "the region editor is open");
        answersTo(player(permission), "rp remove Edoras");
        assertNull(RpManager.getRegion("Edoras"), "the region is gone");
        assertFalse(file("Edoras").exists(), "its file is gone");
    }

    @ParameterizedTest
    @ValueSource(strings = {"list", "create Fresh", "edit Edoras", "remove Edoras"})
    void aPlayerWhoOnlySwitchesPacksGetsNoRegionCommand(String command) {
        region("Edoras", cuboid());
        PlayerMock player = player(SWITCHER);

        List<String> answers = answersTo(player, "rp " + command);

        assertTrue(answers.stream().anyMatch(line -> line.contains(UNKNOWN_PACK)), "got " + answers);
        assertFalse(player.isConversing(), "no editor opens");
        assertNotNull(RpManager.getRegion("Edoras"), "the region stays");
    }

    // ---- the pages of /rp list

    @Test
    void theListHasMorePages() {
        for (int i = 0; i < 12; i++) {
            region("Zone" + (char) ('a' + i), cuboid());
        }
        region("Other", cuboid());
        PlayerMock editor = player(REGIONS);

        List<String> all = new ArrayList<>(regionsIn(answersTo(editor, "rp list")));
        assertEquals(10, all.size(), "the first page: " + all);
        all.addAll(regionsIn(answersTo(editor, "rp list 2")));
        assertEquals(13, all.stream().distinct().count(), "the second page has the other regions: " + all);

        List<String> zones = new ArrayList<>(regionsIn(answersTo(editor, "rp list Zone")));
        zones.addAll(regionsIn(answersTo(editor, "rp list Zone 2")));
        assertEquals(12, zones.stream().distinct().count(), "a filter keeps its pages: " + zones);
        assertTrue(zones.stream().allMatch(name -> name.startsWith("Zone")), "and filters them all: " + zones);
    }

    // PluginUtils sends the button as a chat component, and before 2.0.5 with tellraw.
    @ParameterizedTest
    @ValueSource(strings = {"rp list", "rp list Zone"})
    void theNextButtonAsksForTheNextPage(String command) {
        for (int i = 0; i < 12; i++) {
            region("Zone" + (char) ('a' + i), cuboid());
        }
        PlayerMock editor = player(REGIONS);
        while (editor.nextComponentMessage() != null) {
            // what came before this command
        }

        tellraw.clear();

        editor.performCommand(command);

        List<String> sent = new ArrayList<>(tellraw);
        for (Component message = editor.nextComponentMessage(); message != null; message = editor.nextComponentMessage()) {
            sent.add(GsonComponentSerializer.gson().serialize(message));
        }
        assertTrue(sent.stream().anyMatch(json -> json.contains("\"/" + command + " 2\"")), "sent " + sent);
    }

    // ---- no silent answers

    @Test
    void deletingARegionSaysSo() {
        region("Edoras", cuboid());

        assertEquals(1, matching(answersTo(player(DELETE), "rp remove Edoras"), "Removed RP region Edoras.").size());
    }

    // A folder of the file's name, with something in it, can't be deleted as a file.
    @Test
    void aRegionWhoseFileCannotBeDeletedIsNotCalledRemoved() throws Exception {
        region("Edoras", cuboid());
        File file = file("Edoras"), inside = new File(file, "inside");
        assertTrue(file.delete() && file.mkdir() && inside.createNewFile(), "the file can't be deleted");
        try {
            List<String> answers = answersTo(player(DELETE), "rp remove Edoras");

            assertEquals(List.of(), matching(answers, "Removed RP region"), "told it is removed");
            assertEquals(1, matching(answers, "file couldn't be deleted").size(), "told what went wrong, but got " + answers);
            assertTrue(log.stream().anyMatch(line -> line.contains("Edoras") && line.contains("couldn't be deleted")),
                    "the log says it too: " + log);
        } finally {
            assertTrue(inside.delete() && file.delete(), "cleaned up");
        }
    }

    @Test
    void anEmptyListSaysWhy() {
        PlayerMock editor = player(REGIONS);

        List<String> none = answersTo(editor, "rp list");
        region("Edoras", cuboid());
        List<String> noMatch = answersTo(editor, "rp list Moria");

        assertEquals(1, none.size(), "one line, but got " + none);
        assertTrue(none.get(0).contains("There are no RP regions on this server."), "got " + none);
        assertEquals(1, noMatch.size(), "one line, but got " + noMatch);
        assertTrue(noMatch.get(0).contains("No RP region has \"Moria\" in its name."), "got " + noMatch);
    }

    // Architect loads the regions 10 seconds after a start or a reload, and tries up to 10 times to find a region's world.
    @Test
    void whileTheRegionsLoadTheAnswersSayThat() throws Exception {
        File file = file("Edoras");
        Files.writeString(file.toPath(), "rpRegion:\n  name: Edoras\n  weight: 1\n  rp: Human\n  region:\n    world: nowhere\n"
                + "    type: CuboidRegion\n    minimumPoint: 0,1,2\n    maximumPoint: 5,6,7\n");
        PlayerMock staff = player(DELETE);
        try {
            RpManager.init();

            for (String command : List.of("rp list", "rp list Edoras", "rp edit Edoras", "rp remove Edoras")) {
                List<String> answers = answersTo(staff, command);
                assertEquals(1, answers.size(), command + " gives one line, but got " + answers);
                assertTrue(answers.get(0).contains("still being loaded"), command + ": " + answers);
            }
            region("Meduseld", cuboid());
            assertEquals(List.of("Meduseld"), regionsIn(answersTo(staff, "rp list")), "what is loaded is listed");
            RpManager.removeRegion("Meduseld");

            server.getScheduler().performTicks(200 + 10 * 20);

            assertEquals(1, matching(answersTo(staff, "rp list"), "There are no RP regions").size(), "after the last try");
            assertEquals(1, matching(answersTo(staff, "rp edit Edoras"), "No rp region with that name found").size());
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    // A file that can't be read never becomes a region. Neither does one without the section Architect writes.
    @Test
    void aDamagedRegionFileIsNamedInTheLogAndNotWaitedFor() throws Exception {
        File damaged = file("Edoras"), empty = file("Moria");
        Files.writeString(damaged.toPath(), "rpRegion:\n  name: Edoras\n");
        Files.writeString(empty.toPath(), "");
        try {
            RpManager.init();

            server.getScheduler().performTicks(200 + 10 * 20);

            assertEquals(1, matching(answersTo(player(REGIONS), "rp list"), "There are no RP regions").size(), "not loading");
            for (String name : List.of("Edoras.reg", "Moria.reg")) {
                assertEquals(1, log.stream().filter(line -> line.contains(name)).count(), name + ", named once in " + log);
            }
        } finally {
            Files.deleteIfExists(damaged.toPath());
            Files.deleteIfExists(empty.toPath());
        }
    }

    @Test
    void aClickOnARegionInTheListOpensItsEditor() {
        region("Edoras", cuboid());

        List<String> entries = matching(answersTo(player(REGIONS), "rp list"), "/rp edit Edoras");

        assertEquals(1, entries.size(), "the region's line");
        assertTrue(entries.get(0).contains("run_command") && !entries.get(0).contains("suggest_command"),
                "the click runs the command, but got " + entries);
    }

    // ---- the log

    @Test
    void anEditIsLoggedWithTheOldAndTheNewValue() {
        RpRegion region = region("Edoras", cuboid());
        PlayerMock editor = player(REGIONS);

        edit(editor, region, "weight 3");
        edit(editor, region, "weight 5");
        edit(editor, region, "rp Human");
        edit(editor, region, "name Meduseld");

        String who = editor.getName() + " changed RP region ";
        assertEquals(List.of(
                who + "Edoras: weight 0 -> 3",
                who + "Edoras: weight 3 -> 5",
                who + "Edoras: rp none -> Human",
                who + "Edoras: name Edoras -> Meduseld"), regionLog());
    }

    @Test
    void aBorderEditIsLoggedWithTheWholeOldBorder() {
        RpRegion region = region("Edoras", polygon());
        PlayerMock editor = player(REGIONS);

        edit(editor, region, "setminy -20");
        edit(editor, region, "setpoint 1 15 5");
        edit(editor, region, "addpoint 1 7 -3");
        edit(editor, region, "removepoint 0");

        String who = editor.getName() + " changed RP region Edoras: ";
        assertEquals(List.of(
                who + "minY 0 -> -20",
                who + "points 0,0 10,0 10,10 -> 0,0 15,5 10,10",
                who + "points 0,0 15,5 10,10 -> 0,0 7,-3 15,5 10,10",
                who + "points 0,0 7,-3 15,5 10,10 -> 7,-3 15,5 10,10"), regionLog());
    }

    @Test
    void whatChangesNothingIsNotLogged() {
        RpRegion region = region("Edoras", polygon());
        PlayerMock editor = player(REGIONS);

        for (String input : List.of("info", "weight", "weight x", "rp nosuchpack", "name a/b", "setpoint 9 1 1", "nonsense",
                "quit")) {
            edit(editor, region, input);
        }

        assertEquals(List.of(), regionLog());
    }

    @Test
    void aDeletedRegionIsLoggedWholly() {
        RpRegion region = region("Edoras", polygon());
        region.setWeight(4);
        region.setRp("Human");
        PlayerMock staff = player(DELETE);

        answersTo(staff, "rp remove Edoras");

        assertEquals(List.of(staff.getName() + " removed RP region Edoras: rp Human; weight 4; maxY 100; minY 0; "
                + "points 0,0 10,0 10,10; type Polygonal2DRegion; world " + WORLD), regionLog());
    }

    @Test
    void aNewRegionIsLoggedWholly() {
        PlayerMock editor = player(REGIONS);

        RpRegionLog.created(editor, new RpRegion("Edoras", cuboid()));

        assertEquals(List.of(editor.getName() + " created RP region Edoras: rp none; weight 0; maximumPoint 5,6,7; "
                + "minimumPoint 0,1,2; type CuboidRegion; world " + WORLD), regionLog());
    }

    // WorldEdit has no name for a world that was unloaded. Such a region can still be looked at and deleted.
    @Test
    void aRegionInAnUnloadedWorldCanStillBeDeleted() {
        RpRegion region = new RpRegion("Gone", new Polygonal2DRegion(world(null), points(), 0, 100));
        RpManager.addRegion(region);
        PlayerMock staff = player(DELETE);

        assertNotNull(edit(staff, region, "info"), "the editor still answers");
        answersTo(staff, "rp remove Gone");

        assertNull(RpManager.getRegion("Gone"), "the region is gone");
        assertEquals(List.of(staff.getName() + " removed RP region Gone: rp none; weight 0"), regionLog());
    }

    // ---- helpers

    private List<String> regionLog() {
        return log.stream().filter(line -> line.contains("RP region")).toList();
    }

    // Saves and adds a region, as /rp create does.
    private static RpRegion region(String name, Region border) {
        RpRegion region = new RpRegion(name, border);
        RpManager.saveRpRegion(region);
        RpManager.addRegion(region);
        return region;
    }

    // WorldEdit's world of this name; or, without a name, one that was unloaded, which throws as WorldEdit's does.
    private static World world(String name) {
        return (World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[] {World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> {
                        if (name == null) {
                            throw new NullPointerException("The world was unloaded and the reference is unavailable");
                        }
                        yield name;
                    }
                    case "getMinY" -> -64;
                    case "getMaxY" -> 319;
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "world " + name;
                    default -> throw new UnsupportedOperationException(method.toString());
                });
    }

    private static Region cuboid() {
        return new CuboidRegion(world(WORLD), BlockVector3.at(0, 1, 2), BlockVector3.at(5, 6, 7));
    }

    private static Region polygon() {
        return new Polygonal2DRegion(world(WORLD), points(), 0, 100);
    }

    private static List<BlockVector2> points() {
        return List.of(BlockVector2.at(0, 0), BlockVector2.at(10, 0), BlockVector2.at(10, 10));
    }

    private static File file(String region) {
        return new File(plugin.getDataFolder(), "regions/" + region + ".reg");
    }

    // Types input in the region editor; returns the editor's answer, or null where the editor closes.
    private static String edit(PlayerMock editor, RpRegion region, String input) {
        ConversationContext context = new ConversationContext(plugin, editor,
                new HashMap<>(Map.of("region", region, "player", editor)));
        var next = new RegionEditPrompt().acceptInput(context, input);
        return next == null ? null : next.getPromptText(context);
    }

    // A player who is not op, with this permission and what plugin.yml includes in it.
    private static PlayerMock player(String permission) {
        PlayerMock player = server.addPlayer();
        player.setOp(false);
        player.addAttachment(plugin, permission, true);
        return player;
    }

    private static List<String> answersTo(PlayerMock player, String command) {
        while (player.nextMessage() != null) {
            // what came before this command
        }
        tellraw.clear();
        player.performCommand(command);
        List<String> answers = new ArrayList<>();
        for (String message = player.nextMessage(); message != null; message = player.nextMessage()) {
            answers.add(message);
        }
        answers.addAll(tellraw);
        return answers;
    }

    private static List<String> matching(List<String> answers, String part) {
        return answers.stream().filter(line -> line.contains(part)).toList();
    }

    // The regions named in a list, by the command a click on them runs.
    private static List<String> regionsIn(List<String> answers) {
        List<String> names = new ArrayList<>();
        for (String answer : answers) {
            var matcher = java.util.regex.Pattern.compile("/rp edit (\\w+)").matcher(answer);
            while (matcher.find()) {
                names.add(matcher.group(1));
            }
        }
        return names.stream().distinct().toList();
    }
}
