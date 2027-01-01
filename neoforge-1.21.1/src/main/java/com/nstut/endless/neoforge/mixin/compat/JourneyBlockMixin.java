package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.sugar.Local;
import com.nstut.endless.heights.EndlessLogicalHeights;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;

/** BlockMD rejects every coordinate below the terrain floor before consulting the chunk. */
@Pseudo
@Mixin(targets = "journeymap.client.model.block.BlockMD", remap = false)
public abstract class JourneyBlockMixin {
    @ModifyExpressionValue(method = "getBlockMD(Ljourneymap/client/model/chunk/ChunkMD;Lnet/minecraft/core/BlockPos;)Ljourneymap/client/model/block/BlockMD;",
        at = @At(value = "INVOKE", target = "Ljourneymap/client/model/chunk/ChunkMD;getMinY()Ljava/lang/Integer;"), require = 1)
    private static Integer endless$blockFloor(Integer min, @Local(argsOnly = true) BlockPos pos) {
        return pos.getY() < min && EndlessLogicalHeights.isActive() && EndlessLogicalHeights.contains(pos.getY())
            ? pos.getY() : min;
    }
}
