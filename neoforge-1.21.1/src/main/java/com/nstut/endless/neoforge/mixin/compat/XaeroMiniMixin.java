package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.nstut.endless.heights.EndlessHeights;
import com.nstut.endless.heights.EndlessLogicalHeights;
import com.nstut.endless.neoforge.XaeroCaves;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "xaero.common.minimap.write.MinimapWriter", remap = false)
public abstract class XaeroMiniMixin {
    // Inject after permission, manual override and auto-mode checks.
    @Inject(method = "getCaving", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"), cancellable = true, require = 1)
    private void endless$roof(double x, double playerY, double z, Level world, CallbackInfoReturnable<Integer> result,
            @Local(index = 9) boolean manual, @Local(index = 11) int mode) {
        int y = (int) playerY + 1;
        if (XaeroCaves.crossesCeiling(y)) {
            int roof = XaeroCaves.start(world, x, y, z, mode, false);
            if (roof != Integer.MAX_VALUE) result.setReturnValue(roof);
            return;
        }
        if (XaeroCaves.sparse(y)) result.setReturnValue(XaeroCaves.start(world, x, y, z, mode, manual));
    }

    @ModifyExpressionValue(method = "loadBlockColor", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"), require = 1)
    private int endless$min(int dense, @Local(argsOnly = true, ordinal = 11) int start) {
        return XaeroCaves.scanBottom(dense, start);
    }

    @ModifyExpressionValue(method = "loadBlockColor", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getMaxBuildHeight()I"), require = 1)
    private int endless$max(int dense, @Local(argsOnly = true, ordinal = 11) int start) {
        if (start == Integer.MAX_VALUE && EndlessLogicalHeights.isActive())
            return EndlessHeights.getMaxBuildHeight();
        return XaeroCaves.sparse(start) ? start + 1 : dense;
    }

    // Surface heightmaps can point at isolated transparent blocks millions of
    // blocks above terrain. Bound the per-pixel descent even if the block vanished.
    @ModifyVariable(method = "findBlock", at = @At("HEAD"), argsOnly = true, ordinal = 3, require = 1)
    private int endless$scanFloor(int low, @Local(argsOnly = true, ordinal = 2) int high) {
        return XaeroCaves.sparse(high) ? Math.max(low, high - 255) : low;
    }
}
