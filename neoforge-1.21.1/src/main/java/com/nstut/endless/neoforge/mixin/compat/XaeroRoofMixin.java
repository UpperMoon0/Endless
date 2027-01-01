package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.sugar.Local;
import com.nstut.endless.neoforge.XaeroCaves;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "xaero.map.misc.CaveStartCalculator", remap = false)
public abstract class XaeroRoofMixin {
    // Inject after permission, manual override and auto-mode checks.
    @Inject(method = "getCaving", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"), cancellable = true, require = 1)
    private void endless$roof(double x, double playerY, double z, Level world, CallbackInfoReturnable<Integer> result,
            @Local(index = 9) int mode) {
        int y = (int) playerY + 1;
        if (XaeroCaves.crossesCeiling(y)) {
            int roof = XaeroCaves.start(world, x, y, z, mode, false);
            if (roof != Integer.MAX_VALUE) result.setReturnValue(roof);
            return;
        }
        if (XaeroCaves.sparse(y)) result.setReturnValue(XaeroCaves.start(world, x, y, z, mode, false));
    }
}
