package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.nstut.endless.heights.EndlessHeights;
import com.nstut.endless.heights.EndlessLogicalHeights;
import com.nstut.endless.vertical.EndlessVerticalEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "journeymap.client.cartography.render.SurfaceRenderer", remap = false)
public abstract class JourneySurfaceMixin {
    private static final String SAMPLE = "Ljourneymap/client/model/block/BlockMD;getBlockMDFromChunkLocal(Ljourneymap/client/model/chunk/ChunkMD;III)Ljourneymap/client/model/block/BlockMD;";

    @Unique private static int endless$skipAir(Object data, int x, int y, int z) {
        int denseTop = EndlessHeights.getDenseMaxBuildHeight();
        if ((y & 15) != 15 || y < denseTop || !EndlessLogicalHeights.isActive()) return y;
        var chunk = ((JourneyChunkAccessor) data).endless$chunk();
        var column = chunk.getPos();
        int top = EndlessVerticalEngine.world(chunk.getLevel()).surfaceAtOrBelow(column.x, column.z, x, z, y);
        // The current lookup already has its arguments. If it samples air the native
        // loop decrements once, then resumes at the next block or dense ceiling.
        return top >= y ? y : Math.max(denseTop, top + 1);
    }

    @Inject(method = "getBlockHeight(Ljourneymap/client/model/chunk/ChunkMD;ILjava/lang/Integer;ILjava/lang/Integer;Ljava/lang/Integer;)Ljava/lang/Integer;",
        at = @At(value = "INVOKE", target = SAMPLE), require = 1)
    private void endless$height(@Coerce Object data, int x, Integer slice, int z, Integer min, Integer max,
                                CallbackInfoReturnable<Integer> ci, @Local(index = 8) LocalRef<Integer> y) {
        y.set(endless$skipAir(data, x, y.get(), z));
    }

    @Inject(method = "buildStrata", at = @At(value = "INVOKE", target = SAMPLE, ordinal = 0), require = 1)
    private void endless$strata(@Coerce Object strata, int upper, @Coerce Object data, int x, int lower, int z,
                                CallbackInfo ci, @Local(index = 2) LocalIntRef y) {
        y.set(Math.max(lower + 1, endless$skipAir(data, x, upper, z)));
    }
}
