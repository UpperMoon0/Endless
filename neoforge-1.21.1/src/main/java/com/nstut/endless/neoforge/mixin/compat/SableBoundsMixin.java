package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nstut.endless.heights.EndlessHeights;
import com.nstut.endless.heights.EndlessLogicalHeights;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Sable 2.0.7 deletes a sub-level when its world bounds exceed these defaults.
 * Only widen the stock pair's individual values. Never rewrite the server config.
 */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.ServerSubLevel", remap = false)
public abstract class SableBoundsMixin {
    @ModifyExpressionValue(method = "tick()V", require = 1, at = @At(value = "INVOKE", ordinal = 0,
        target = "Lnet/neoforged/neoforge/common/ModConfigSpec$DoubleValue;getAsDouble()D"))
    private double endless$minimum(double value) {
        return value == -10_000 && EndlessLogicalHeights.isActive()
            ? Math.min(value, EndlessHeights.getMinBuildHeight()) : value;
    }

    @ModifyExpressionValue(method = "tick()V", require = 1, at = @At(value = "INVOKE", ordinal = 1,
        target = "Lnet/neoforged/neoforge/common/ModConfigSpec$DoubleValue;getAsDouble()D"))
    private double endless$maximum(double value) {
        return value == 100_000 && EndlessLogicalHeights.isActive()
            ? Math.max(value, EndlessHeights.getMaxBuildHeight()) : value;
    }
}
