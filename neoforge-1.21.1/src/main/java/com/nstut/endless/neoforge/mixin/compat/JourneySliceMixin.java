package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.sugar.Local;
import com.nstut.endless.heights.EndlessHeights;
import com.nstut.endless.heights.EndlessLogicalHeights;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;

@Pseudo
@Mixin(targets = "journeymap.client.cartography.render.BaseRenderer", remap = false)
public abstract class JourneySliceMixin {
    @ModifyReturnValue(method = "getVSliceBounds", require = 1, at = @At("RETURN"))
    private int[] endless$slice(int[] bounds) {
        // JourneyMap caps sections above logicalHeight at sliceMin + 2.
        if (bounds != null && EndlessLogicalHeights.isActive()
                && bounds[0] >= EndlessHeights.getDenseMaxBuildHeight()
                && EndlessLogicalHeights.contains(bounds[0])) {
            bounds[1] = Math.min(bounds[0] + 15, EndlessHeights.getMaxBuildHeight() - 1);
        }
        return bounds;
    }
}
