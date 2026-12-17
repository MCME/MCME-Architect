package com.mcmiddleearth.architect.slabSmooth;

import com.fastasyncworldedit.core.internal.exception.FaweException;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.command.tool.BrushTool;
import com.sk89q.worldedit.command.tool.DistanceWand;
import com.sk89q.worldedit.command.tool.NavigationWand;
import com.sk89q.worldedit.command.tool.SelectionWand;
import com.sk89q.worldedit.command.tool.Tool;
import com.sk89q.worldedit.command.tool.brush.Brush;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.world.World;
import com.sk89q.worldedit.world.item.ItemType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Opening an edit, on a LocalSession whose createEditSession throws, with the test's stand-in for FAWE's exception;
 * binding the brush, and asking a session which wand it has on an item, on sessions the test makes. The rest of
 * WorldEditSmoothing needs a real WorldEdit, and is checked on a real server.
 */
class WorldEditSmoothingTest {

    private static final ItemType FEATHER = new ItemType("minecraft:feather");

    /** A WorldEdit world that is only a name. */
    private static World world(String name) {
        return (World) Proxy.newProxyInstance(WorldEditSmoothingTest.class.getClassLoader(), new Class<?>[] {World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isValid" -> true;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> name;
                    default -> throw new AssertionError("unexpected call: " + method.getName());
                });
    }

    /** A session whose createEditSession throws failure, after noting the world it was asked to edit. */
    private static LocalSession refusing(RuntimeException failure, List<World> asked) {
        return new LocalSession() {
            @Override
            public EditSession createEditSession(Actor actor) {
                asked.add(getWorldOverride());
                throw failure;
            }
        };
    }

    @Test
    void aRefusalWhileOpeningIsARefusalAndTheOverrideIsPutBack() {
        World before = world("the player's own override"), target = world("the job's world");
        List<World> asked = new ArrayList<>();
        FaweException noRegion = new FaweException("No allowed region");
        LocalSession session = refusing(noRegion, asked);
        session.setWorldOverride(before);

        BlockTarget.Refused refused = assertThrows(BlockTarget.Refused.class, () -> WorldEditSmoothing.open(session, null, target));

        assertEquals("No allowed region", refused.getMessage());
        assertSame(noRegion, refused.getCause(), "FAWE's own exception stays the cause");
        assertEquals(List.of(target), asked, "the edit was asked for in the job's world");
        assertSame(before, session.getWorldOverride(), "the player's own override is back");
    }

    @Test
    void anythingElseWhileOpeningStaysAsItIs() {
        IllegalStateException bug = new IllegalStateException("not a refusal");
        LocalSession session = refusing(bug, new ArrayList<>());

        assertSame(bug, assertThrows(IllegalStateException.class, () -> WorldEditSmoothing.open(session, null, world("the job's world"))));
        assertNull(session.getWorldOverride(), "no override was set before, and none is left");
    }

    /** The permission nodes a tool asks an actor about when asked whether the actor can use it. */
    private static List<String> permissionsAskedBy(BrushTool tool) {
        List<String> asked = new ArrayList<>();
        Actor actor = (Actor) Proxy.newProxyInstance(WorldEditSmoothingTest.class.getClassLoader(), new Class<?>[] {Actor.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("hasPermission")) {
                        asked.add((String) args[0]);
                        return true;
                    }
                    throw new AssertionError("unexpected call: " + method.getName());
                });
        tool.canUse(actor);
        return asked;
    }

    /** A session that keeps tools in a map, and whose getBrushTool fails as FAWE 2.16.1's does: binding must not ask it. */
    private static LocalSession withoutBrushTool() {
        return new LocalSession() {
            private final Map<ItemType, Tool> tools = new HashMap<>();

            @Override
            public Tool getTool(ItemType item) {
                return tools.get(item);
            }

            @Override
            public void setTool(ItemType item, Tool tool) {
                tools.put(item, tool);
            }

            @Override
            public BrushTool getBrushTool(ItemType item) {
                throw new NullPointerException("Cannot invoke \"Actor.hasPermission(String)\" because \"actor\" is null");
            }
        };
    }

    // FAWE 2.16.1's getBrushTool(ItemType) asks about a player it doesn't pass on: in a session whose wands it hasn't
    // set up yet, NavigationWand.canUse(null) throws. getTool and setTool never reach that.
    @Test
    void bindingNeverAsksTheSessionForABrushTool() throws Exception {
        LocalSession session = withoutBrushTool();

        WorldEditSmoothing.bind(session, FEATHER, 5, null, "architect.slabSmooth.brush");

        assertTrue(session.getTool(FEATHER) instanceof BrushTool);
    }

    @Test
    void anItemWithoutABrushGetsANewBrushTool() throws Exception {
        LocalSession session = withoutBrushTool();
        Brush brush = (edit, position, pattern, size) -> { };

        WorldEditSmoothing.bind(session, FEATHER, 4, brush, "architect.slabSmooth.brush");

        BrushTool tool = assertInstanceOf(BrushTool.class, session.getTool(FEATHER));
        assertSame(brush, tool.getBrush());
        assertEquals(List.of("architect.slabSmooth.brush"), permissionsAskedBy(tool));
        assertEquals(4.0, tool.getSize());
    }

    @Test
    void anItemThatHasABrushToolKeepsIt() throws Exception {
        LocalSession session = withoutBrushTool();
        BrushTool tool = new BrushTool("worldedit.brush.sphere");
        session.setTool(FEATHER, tool);
        Brush brush = (edit, position, pattern, size) -> { };

        WorldEditSmoothing.bind(session, FEATHER, 4, brush, "architect.slabSmooth.brush");

        assertSame(tool, session.getTool(FEATHER));
        assertSame(brush, tool.getBrush());
        assertEquals(List.of("architect.slabSmooth.brush"), permissionsAskedBy(tool));
        assertEquals(4.0, tool.getSize());
    }

    @Test
    void theFarWandIsNotTakenForTheBrush() throws Exception {
        LocalSession session = withoutBrushTool();
        DistanceWand far = new DistanceWand();
        session.setTool(FEATHER, far);

        WorldEditSmoothing.bind(session, FEATHER, 4, null, "architect.slabSmooth.brush");

        BrushTool tool = assertInstanceOf(BrushTool.class, session.getTool(FEATHER));
        assertNotSame(far, tool);
    }

    @Test
    void aFailureWhileBindingStaysAsItIs() throws Exception {
        NullPointerException bug = new NullPointerException("test: not the session's");
        LocalSession session = withoutBrushTool();
        BrushTool tool = new BrushTool("worldedit.brush.sphere") {
            @Override
            public void setBrush(Brush brush, String permission) {
                throw bug;
            }
        };
        session.setTool(FEATHER, tool);

        assertSame(bug, assertThrows(NullPointerException.class,
                () -> WorldEditSmoothing.bind(session, FEATHER, 5, null, "architect.slabSmooth.brush")));
    }

    @Test
    void theWandsAreNamedAsTheRefusalNamesThem() {
        assertEquals("WorldEdit wand", WorldEditSmoothing.wandOf(new SelectionWand()));
        assertEquals("WorldEdit navigation wand", WorldEditSmoothing.wandOf(new NavigationWand()));
        assertEquals("WorldEdit far wand", WorldEditSmoothing.wandOf(new DistanceWand()));
        assertNull(WorldEditSmoothing.wandOf(new BrushTool("worldedit.brush.sphere")));
        assertNull(WorldEditSmoothing.wandOf(null));
    }

    // getTool(ItemType) is, on FAWE too, a plain look in the session's tools, with no player, so it can't fail where
    // getBrushTool does
    @Test
    void theSessionIsAskedWhatIsOnTheItemAndNothingIsBound() {
        List<ItemType> asked = new ArrayList<>();
        LocalSession session = new LocalSession() {
            @Override
            public Tool getTool(ItemType item) {
                asked.add(item);
                return new NavigationWand();
            }

            @Override
            public BrushTool getBrushTool(ItemType item) {
                throw new AssertionError("nothing is bound");
            }
        };

        assertEquals("WorldEdit navigation wand", WorldEditSmoothing.boundWand(session, FEATHER));
        assertEquals(List.of(FEATHER), asked);
    }

    @Test
    void aConfiguredItemIdIsReadInFull() {
        assertEquals("minecraft:wooden_axe", WorldEditSmoothing.itemId("minecraft:wooden_axe"));
        assertEquals("minecraft:wooden_axe", WorldEditSmoothing.itemId(" Wooden_Axe "));
        assertEquals("other:wand", WorldEditSmoothing.itemId("other:wand"));
        assertNull(WorldEditSmoothing.itemId(null));
        assertNull(WorldEditSmoothing.itemId("  "));
    }
}
