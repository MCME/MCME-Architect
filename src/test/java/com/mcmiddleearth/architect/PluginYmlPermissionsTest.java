package com.mcmiddleearth.architect;

import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

// Bukkit grants a child permission by name whether or not it is declared, so a misspelt child
// (archtiect.resourcePackAdmin) loads without a warning and grants a node nothing checks. Requiring
// every child to be declared catches that. Bukkit matches permission names case-insensitively, and
// so does this test.
//
// plugin.yml is read from the classpath because only the Maven-filtered copy has a valid name, and
// is parsed by Bukkit's own PluginDescriptionFile, as the server does. Its Permission objects need a
// server, hence MockBukkit.mock() without loading the plugin.
class PluginYmlPermissionsTest {
    @BeforeAll static void setUp() { MockBukkit.mock(); }
    @AfterAll  static void tearDown() { if (MockBukkit.isMocked()) MockBukkit.unmock(); }

    private static PluginDescriptionFile description() throws Exception {
        PluginDescriptionFile description;
        try (InputStream in = ArchitectPlugin.class.getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(in, "plugin.yml is not on the classpath");
            description = new PluginDescriptionFile(in);
        }
        assertEquals(ArchitectPlugin.class.getName(), description.getMain(), "read another plugin's plugin.yml");
        return description;
    }

    @Test void everyChildPermissionIsDeclared() throws Exception {
        PluginDescriptionFile description = description();

        Set<String> declared = description.getPermissions().stream()
                .map(permission -> permission.getName().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        List<String> undeclared = new ArrayList<>();
        for (Permission parent : description.getPermissions()) {
            for (String child : parent.getChildren().keySet()) {
                if (!declared.contains(child.toLowerCase(Locale.ROOT))) {
                    undeclared.add(parent.getName() + " -> " + child);
                }
            }
        }
        assertEquals(List.of(), undeclared, "children of these permissions are not declared under permissions:");
    }

    // The game mode switcher is given by hand: not even ops get its permissions by default, and the parent gives all
    // four modes.
    @Test void theGamemodeSwitcherPermissionsAreOffByDefault() throws Exception {
        Map<String, Permission> declared = description().getPermissions().stream()
                .collect(Collectors.toMap(permission -> permission.getName().toLowerCase(Locale.ROOT),
                        permission -> permission));
        Map<String, Boolean> modes = new HashMap<>();
        for (String mode : List.of("creative", "survival", "adventure", "spectator")) {
            String name = "architect.gamemodeSwitcher." + mode;
            Permission permission = declared.get(name.toLowerCase(Locale.ROOT));
            assertNotNull(permission, name + " is not declared");
            assertEquals(PermissionDefault.FALSE, permission.getDefault(), name);
            modes.put(name.toLowerCase(Locale.ROOT), true);
        }

        Permission parent = declared.get("architect.gamemodeswitcher");
        assertNotNull(parent, "architect.gamemodeSwitcher is not declared");
        assertEquals(PermissionDefault.FALSE, parent.getDefault());
        Map<String, Boolean> children = new HashMap<>();
        parent.getChildren().forEach((child, value) -> children.put(child.toLowerCase(Locale.ROOT), value));
        assertEquals(modes, children);
    }

    // Declared, so that a permission plugin lists it; an undeclared node would fall back to ops alone as well.
    @Test void theInvisibleBlocksPermissionIsForOpsByDefault() throws Exception {
        Permission permission = description().getPermissions().stream()
                .filter(declared -> declared.getName().equalsIgnoreCase("architect.invisibleBlocks"))
                .findFirst().orElse(null);

        assertNotNull(permission, "architect.invisibleBlocks is not declared");
        assertEquals(PermissionDefault.OP, permission.getDefault());
    }

    // Editing RP regions is given by hand: the admin permission includes it, and the Designer bundle doesn't.
    @Test void theRegionPermissionsComeWithTheAdminPermissionOnly() throws Exception {
        Map<String, Permission> declared = description().getPermissions().stream()
                .collect(Collectors.toMap(permission -> permission.getName().toLowerCase(Locale.ROOT),
                        permission -> permission));
        Set<String> regions = Set.of("architect.resourcepackregions", "architect.resourcepackregions.delete");

        assertTrue(granted(declared, "architect.resourcePackAdmin").containsAll(regions));
        assertTrue(granted(declared, "architect.ranks.headDesigner").containsAll(regions));
        assertTrue(granted(declared, "architect.ranks.designer").stream().noneMatch(regions::contains));
        assertFalse(granted(declared, "architect.resourcePackRegions").contains("architect.resourcepackregions.delete"));
        assertFalse(granted(declared, "architect.resourcePackRegions.delete").contains("architect.resourcepackadmin"));
        for (String region : regions) {
            assertEquals(PermissionDefault.OP, declared.get(region).getDefault(), region);
        }
    }

    // A permission and everything it includes, in lower case.
    private static Set<String> granted(Map<String, Permission> declared, String name) {
        Set<String> granted = new HashSet<>();
        Deque<String> open = new ArrayDeque<>(List.of(name.toLowerCase(Locale.ROOT)));
        while (!open.isEmpty()) {
            String next = open.pop();
            if (granted.add(next) && declared.containsKey(next)) {
                declared.get(next).getChildren().keySet().forEach(child -> open.add(child.toLowerCase(Locale.ROOT)));
            }
        }
        return granted;
    }

    // Bukkit reads a permission's text only from description:. A misspelt key such as descriptions: is ignored
    // without a warning, and the permission shows no description at all.
    @Test void everyPermissionHasADescription() throws Exception {
        List<String> missing = description().getPermissions().stream()
                .filter(permission -> permission.getDescription() == null || permission.getDescription().isBlank())
                .map(Permission::getName)
                .sorted()
                .toList();
        assertEquals(List.of(), missing, "these permissions have no description:");
    }

    // An undeclared node still works, for ops only, but a permission plugin does not list it, so nobody finds it.
    @Test void everyNodeTheCodeChecksIsDeclared() throws Exception {
        Set<String> declared = description().getPermissions().stream()
                .map(permission -> permission.getName().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        List<String> undeclared = Arrays.stream(com.mcmiddleearth.architect.Permission.values())
                .map(com.mcmiddleearth.architect.Permission::getPermissionNode)
                .filter(node -> !declared.contains(node.toLowerCase(Locale.ROOT)))
                .sorted()
                .toList();
        assertEquals(List.of(), undeclared, "the code checks these nodes, but plugin.yml does not declare them:");
    }
}
