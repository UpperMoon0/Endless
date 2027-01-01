package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.nstut.endless.heights.EndlessHeights;
import com.nstut.endless.heights.EndlessLogicalHeights;
import com.nstut.endless.neoforge.XaeroCaves;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "xaero.map.MapWriter", remap = false)
public abstract class XaeroWriterMixin {

    @ModifyExpressionValue(method = "writeChunk", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"), require = 1)
    private int endless$min(int dense, @Local(argsOnly = true, ordinal = 2) int start) {
        return XaeroCaves.sparse(start) ? start - 255 : dense;
    }

    @ModifyExpressionValue(method = "writeChunk", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getMaxBuildHeight()I"), require = 1)
    private int endless$max(int dense, @Local(argsOnly = true, ordinal = 2) int start) {
        if (start == Integer.MAX_VALUE && EndlessLogicalHeights.isActive())
            return EndlessHeights.getMaxBuildHeight();
        return XaeroCaves.sparse(start) ? start + 1 : dense;
    }

    // Surface heightmaps can point at isolated transparent blocks millions of
    // blocks above terrain. Bound the per-pixel descent even if the block vanished.
    @ModifyVariable(method = "loadPixel", at = @At("HEAD"), argsOnly = true, ordinal = 3, require = 1)
    private int endless$scanFloor(int low, @Local(argsOnly = true, ordinal = 2) int high) {
        return XaeroCaves.sparse(high) ? Math.max(low, high - 255) : low;
    }
}
