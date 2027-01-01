package com.nstut.endless.neoforge.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import java.util.Queue;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * At shutdown the time supplier never expires. A completed save future can immediately
 * queue itself again while generation still owns a reference to its chunk. Give the
 * server loop a chance to run generation completions between batches. Pending unloads
 * stay in the original queue and ChunkMap.hasWork keeps shutdown waiting for them.
 */
@Mixin(ChunkMap.class)
abstract class ShutdownUnloadsMixin {
    @Shadow @Final private ServerLevel level;

    @ModifyExpressionValue(method = "processUnloads", require = 1,
        at = @At(value = "INVOKE", target = "Ljava/util/Queue;size()I"))
    private int endless$batchSize(int size, @Share("remaining") LocalIntRef remaining) {
        remaining.set(level.getServer().isRunning() ? -1 : size);
        return size;
    }

    @WrapOperation(method = "processUnloads", require = 1,
        at = @At(value = "INVOKE", target = "Ljava/util/Queue;poll()Ljava/lang/Object;"))
    private Object endless$poll(Queue<?> queue, Operation<Object> original,
                                @Share("remaining") LocalIntRef remaining) {
        int n = remaining.get();
        if (n == 0) return null;
        if (n > 0) remaining.set(n - 1);
        return original.call(queue);
    }
}
