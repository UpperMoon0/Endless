package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.nstut.endless.heights.EndlessHeights;
import com.nstut.endless.heights.EndlessLogicalHeights;
import com.nstut.endless.vertical.EndlessVerticalEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "journeymap.client.model.chunk.ChunkMD", remap = false)
public abstract class JourneyCeilingMixin {
    @Inject(method = "ceiling", at = @At(value = "INVOKE",
        target = "Ljourneymap/client/model/chunk/ChunkMD;getBlockMD(Lnet/minecraft/core/BlockPos;)Ljourneymap/client/model/block/BlockMD;"), require = 1)
    private void endless$ceiling(int x, int z, CallbackInfoReturnable<Integer> ci, @Local(index = 3) LocalIntRef y) {
        int upper = y.get();
        int denseTop = EndlessHeights.getDenseMaxBuildHeight();
        if ((upper & 15) != 15 || upper < denseTop || !EndlessLogicalHeights.isActive()) return;
        var chunk = ((JourneyChunkAccessor) this).endless$chunk();
        var column = chunk.getPos();
        int top = EndlessVerticalEngine.world(chunk.getLevel()).surfaceAtOrBelow(column.x, column.z, x, z, upper);
        // JourneyMap already has the air position on the stack and decrements after sampling it.
        if (top < upper) y.set(Math.max(denseTop, top + 1));
    }
}
