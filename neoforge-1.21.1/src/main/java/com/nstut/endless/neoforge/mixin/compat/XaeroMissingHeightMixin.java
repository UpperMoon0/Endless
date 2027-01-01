package com.nstut.endless.neoforge.mixin.compat;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * World Map 1.47.0 inlines Short.MAX_VALUE for undiscovered terrain, including
 * the right-click handlers sending floor + 1 to Minimap 26.6.0. All uses in
 * these pinned classes are height-presence checks or initializers.
 */
@Pseudo
@Mixin(targets = {
    "xaero.map.region.texture.RegionTexture",
    "xaero.map.region.texture.LeafRegionTexture",
    "xaero.map.region.texture.BranchRegionTexture",
    "xaero.map.region.MapBlock",
    "xaero.map.region.MapPixel",
    "xaero.map.file.worldsave.WorldDataReader",
    "xaero.map.gui.GuiMap",
    "xaero.map.gui.GuiMap$4",
    "xaero.map.gui.GuiMap$5",
    "xaero.map.gui.GuiMap$6",
    "xaero.map.gui.GuiMap$10",
    "xaero.map.teleport.MapTeleporter",
    "xaero.map.mods.SupportXaeroMinimap",
    "xaero.common.gui.GuiAddWaypoint"
}, remap = false)
public abstract class XaeroMissingHeightMixin {
    @ModifyConstant(method = "*", constant = @Constant(intValue = 32767), require = 1)
    private int endless$unknown(int old) {
        return Integer.MIN_VALUE;
    }
}
