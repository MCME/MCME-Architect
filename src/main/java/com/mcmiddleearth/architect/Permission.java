/*
 * Copyright (C) 2016 MCME
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.mcmiddleearth.architect;

/**
 *
 * @author Eriol_Eandur
 */
public enum Permission {
    
    ARCHITECT_INFO        ("architect.info"),
    ARCHITECT_RELOAD      ("architect.reload"),
    ARCHITECT_WEATHER      ("architect.weather"),
    FULL_BRIGHTNESS       ("architect.fullBrightness"),
    RESOURCE_PACK_SWITCH  ("architect.resourcePackSwitcher"),
    RESOURCE_PACK_ADMIN   ("architect.resourcePackAdmin"),
    RESOURCE_PACK_REGIONS ("architect.resourcePackRegions"),
    RESOURCE_PACK_REGIONS_DELETE ("architect.resourcePackRegions.delete"),
    PLACE_HALF_DOOR       ("architect.place.halfDoor"),
    PLACE_HALF_BED        ("architect.place.halfBed"),
    PLACE_TORCH           ("architect.place.torch"),
    PLACE_DOUBLE_SLAB     ("architect.place.doubleSlab"),
    PLACE_PLANT           ("architect.place.plant"),
    PLACE_PISTON_EXTENSION("architect.place.pistonExtension"),
    PLACE_SIX_SIDED_LOG   ("architect.place.sixSidedLog"),
    BURNING_FURNACE       ("architect.place.burningFurnace"),
    INTERACT_EGG          ("architect.interactDragonEgg"),

//DELETE in final version
    GET_FOOD              ("architect.get.food"),
    GET_LOGS              ("architect.get.logs"),
    GET_DOORS             ("architect.get.doors"),
    GET_SLABS             ("architect.get.slabs"),
    GET_PLANTS            ("architect.get.plants"),
    GET_MISC              ("architect.get.misc"),
//END DELETE
    
    GET_ARMOR             ("architect.get.armor"),
    GET_HEAD              ("architect.get.head"),
    GET_CREATE_PUBLIC     ("architect.get.public"),
    GET_CREATE_PRIVATE    ("architect.get.private"),
    GET_OTHER             ("architect.get.other"),
    GET_COMMAND           ("architect.getCommand"),
    ITEM_TEX_COMMAND      ("architect.itemTexture"),
    ITEM_BLOCK_COMMAND    ("architect.itemBlock"),
    ITEM_BLOCK_COMMAND_REMOVE  ("architect.itemBlock.remove"),
    ITEM_BLOCK_REGION_CREATE   ("architect.itemBlock.region.create"),
    ITEM_BLOCK_REGION_LIMIT    ("architect.itemBlock.region.limit"),
    ITEM_BLOCK_REGION_IGNORE   ("architect.itemBlock.region.ignore"),
    ITEM_TEX_MANAGER      ("architect.itemTexture.manager"),
    INV_COMMAND           ("architect.inventory"),
    INV_OTHER             ("architect.inventory.other"),
    INV_SAVE              ("architect.inventory.save"),
    INV_EDIT              ("architect.inventory.edit"),
    INV_RELOAD_COMMAND    ("architect.inventory.reload"),
    INV_UPLOAD_COMMAND    ("architect.inventory.upload"),
    INV_DOWNLOAD_COMMAND    ("architect.inventory.download"),
    INVENTORY_OPEN        ("architect.inventory.open"),
    NO_PHYSICS_LIST       ("architect.noPhysicsList.view"),
    NO_PHYSICS_LIST_EDIT  ("architect.noPhysicsList.edit"),
    NO_PHYSICS_LIST_EXCEPT("architect.noPhysicsList.exception"),
    WE_SCHEMATICS_VIEWER  ("architect.weSchemViewer"),
    VOXEL_VIEWER          ("architect.voxel.viewer"),
    VOXEL_VIEWER_DELETE   ("architect.voxel.delete"),
    STENCIL_LIST_EDITOR   ("architect.voxel.stencilListEditor"),
    BANNER_EDITOR         ("architect.bannerEditor"),
    BANNER_EDITOR_SAVE    ("architect.bannerEditor.save"),
    BANNER_EDITOR_DELETE  ("architect.bannerEditor.delete"),
    PAINTING_EDITOR       ("architect.paintingEditor"),
    CYCLE_BLOCKS          ("architect.cycleBlocks"),
    SIGN_EDITOR           ("architect.signEditor"),
    LECTERN_EDITOR        ("architect.lecternEditor"),
    ARMOR_STAND_EDITOR    ("architect.armorStandEditor"),
    ARMOR_STAND_EDITOR_TRUSTED ("architect.armorStandEditor.trusted"),
    ARMOR_STAND_EDITOR_DELETE  ("architect.armorStandEditor.delete"),
    ARMOR_STAND_ROLLBACK  ("architect.armorStandRollback"),
    HANGING_ENTITY_EDITOR ("architect.hangingEntityEditor"),
    RANDOMISER_MATERIALS  ("architect.randomiser.allowMaterials"),
    RANDOMISER_USER       ("architect.randomiser.user"),
    CUSTOM_HEAD_USER      ("architect.customHeadManager.user"),
    CUSTOM_HEAD_MANAGER   ("architect.customHeadManager.manager"),
    CUNK_UPDATE           ("architect.chunkupdate"),
    CUNK_UPDATE_AUTO      ("architect.chunkupdate.auto"),
    ARCHITECT_HELP        ("architect.help"),
    IGNORE_INVENTORY_PROTECTION ("architect.inventory.ignoreProtection"),
    COPY_PASTE            ("architect.copypaste"),
    COPY_PASTE_UNLIMITED  ("architect.copypaste.unlimited"),
    WE_SELECT             ("architect.weselect"),
    SWITCH_STICK          ("architect.switchstick"),
    GAMEMODE_SWITCHER_CREATIVE  ("architect.gamemodeSwitcher.creative"),
    GAMEMODE_SWITCHER_SURVIVAL  ("architect.gamemodeSwitcher.survival"),
    GAMEMODE_SWITCHER_ADVENTURE ("architect.gamemodeSwitcher.adventure"),
    GAMEMODE_SWITCHER_SPECTATOR ("architect.gamemodeSwitcher.spectator"),
    INVISIBLE_BLOCKS      ("architect.invisibleBlocks"),

    VIEW_DISTANCE         ("architect.viewdistance"),
    
    CHECK_NBT  ("architect.checknbt"),
    BIOME_TUNE            ("architect.biomeTune"),
    BIOME_TUNE_ADMIN      ("architect.biomeTune.admin"),
    BIOME_TUNE_SAVE       ("architect.biomeTune.save"),
    BIOME_TUNE_PUBLISH    ("architect.biomeTune.publish"),

    MAP_LAYERS            ("architect.maplayers"),

    SLAB_SMOOTH           ("architect.slabSmooth"),
    SLAB_SMOOTH_SELECTION ("architect.slabSmooth.selection"),
    SLAB_SMOOTH_BRUSH     ("architect.slabSmooth.brush"),
    SLAB_SMOOTH_AREA      ("architect.slabSmooth.area"),
    SLAB_SMOOTH_ALL_BLOCKS("architect.slabSmooth.allBlocks"),
    SLAB_SMOOTH_ADMIN     ("architect.slabSmooth.admin");

    private final String permissionNode;

    Permission(String permissionNode) {
        this.permissionNode = permissionNode;
    }

    public String getPermissionNode() {
        return permissionNode;
    }
}
