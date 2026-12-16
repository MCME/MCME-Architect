package com.mcmiddleearth.architect.serverResoucePack;

import com.mcmiddleearth.architect.ArchitectPlugin;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.world.World;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterAll;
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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Who may list, make, edit and delete RP regions. The tests have no WorldEdit plugin, so /rp create stops at the
// WorldEdit step. One mock/load per class.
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
    void startWithoutRegions() {
        List.copyOf(RpManager.getRegions().keySet()).forEach(RpManager::removeRegion);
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

    // ---- helpers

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

    private static File file(String region) {
        return new File(plugin.getDataFolder(), "regions/" + region + ".reg");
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
