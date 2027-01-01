package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nstut.endless.neoforge.XaeroCaves;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "xaero.map.MapProcessor", remap = false)
public abstract class XaeroLayerMixin {
    @WrapOperation(method = "updateCaveStart", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/util/Mth;clamp(III)I"), require = 1)
    private int endless$layer(int start, int min, int max, Operation<Integer> original) {
        return XaeroCaves.sparse(start) ? start : original.call(start, min, max);
    }
}
