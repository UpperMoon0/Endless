package com.nstut.endless.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.nstut.endless.heights.EndlessLogicalHeights;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Create 6 counts belt length without the pulley's starting offset within its section. */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.elevator.ElevatorPulleyVisual", remap = false)
public abstract class CreateElevatorLightMixin {
    @Unique private int endless$pulleyY;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void endless$rememberHeight(@Coerce Object context, @Coerce Object pulley, float partialTick, CallbackInfo ci) {
        endless$pulleyY = ((BlockEntity) pulley).getBlockPos().getY();
    }

    // The early-out and the submitted light set must use the same bottom section.
    @ModifyExpressionValue(method = {"getLightSections", "maybeUpdateSections"}, require = 2,
        at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/contraptions/elevator/ElevatorPulleyVisual;offset2SectionCount(F)I"))
    private int endless$coveredSections(int count, @Local(argsOnly = true) float offset) {
        if (!EndlessLogicalHeights.isActive() || !Float.isFinite(offset) || offset < 0) return count;
        int bottom = endless$pulleyY - (int) Math.ceil(offset);
        if (!EndlessLogicalHeights.isSparseBuildHeight(endless$pulleyY)
                && !EndlessLogicalHeights.isSparseBuildHeight(bottom)) return count;
        return Math.max(count, (endless$pulleyY >> 4) - (bottom >> 4) + 1);
    }
}
