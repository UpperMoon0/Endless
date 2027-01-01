package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.sugar.Local;
import com.nstut.endless.heights.EndlessHeights;
import com.nstut.endless.heights.EndlessLogicalHeights;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Unique;

/** Restrict sparse cave searches to the selected 16-block slice. Changing
 * ChunkMD.getMinY globally would turn surface scans into million-block walks. */
@Pseudo
@Mixin(targets = "journeymap.client.cartography.render.CaveRenderer", remap = false)
public abstract class JourneyCaveMixin {
    @Unique private static final String MIN = "Ljourneymap/client/model/chunk/ChunkMD;getMinY()Ljava/lang/Integer;";

    @Unique private static Integer endless$floor(Integer original, int y) {
        if (!EndlessLogicalHeights.isActive() || !EndlessLogicalHeights.contains(y)
                || (y >= EndlessHeights.getDenseMinBuildHeight() && y < EndlessHeights.getDenseMaxBuildHeight()))
            return original;
        return Math.max(y & ~15, EndlessHeights.getMinBuildHeight());
    }

    @ModifyExpressionValue(method = "getBlockHeight(Ljourneymap/client/model/chunk/ChunkMD;ILjava/lang/Integer;ILjava/lang/Integer;Ljava/lang/Integer;)Ljava/lang/Integer;",
        at = @At(value = "INVOKE", target = MIN), require = 1)
    private Integer endless$height(Integer min, @Local(argsOnly = true, ordinal = 0) Integer slice) {
        return slice == null ? min : endless$floor(min, slice << 4);
    }

    @ModifyExpressionValue(method = "buildStrata", at = @At(value = "INVOKE", target = MIN), require = 1)
    private Integer endless$strata(Integer min, @Local(argsOnly = true, ordinal = 1) int slice) {
        return endless$floor(min, slice << 4);
    }

    @ModifyExpressionValue(method = "renderUnderground", at = @At(value = "INVOKE", target = MIN), require = 1)
    private Integer endless$render(Integer min, @Local(argsOnly = true, ordinal = 0) int slice) {
        return endless$floor(min, slice << 4);
    }

    @ModifyExpressionValue(method = "mask", at = @At(value = "INVOKE", target = MIN), require = 1)
    private Integer endless$mask(Integer min, @Local(argsOnly = true, ordinal = 1) int y) {
        return endless$floor(min, y);
    }
}
