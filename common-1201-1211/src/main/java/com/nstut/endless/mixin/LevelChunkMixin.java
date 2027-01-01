package com.nstut.endless.mixin;

import com.nstut.endless.vertical.EndlessVerticalEngine;
import com.nstut.endless.vertical.MinecraftVerticalWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Routes coordinates outside the dense v0.4 core to sparse vertical pages. */
@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {

    // ThreadedLevelLightEngine queues checkBlock; invalidate immediately after a dense write.
    @Inject(method="setBlockState",at=@At("RETURN"))
    private void endless$invalidateDenseLight(BlockPos pos,BlockState state,boolean moved,CallbackInfoReturnable<BlockState> cir) {
        Level level=((LevelChunk)(Object)this).getLevel();
        if(com.nstut.endless.heights.EndlessLogicalHeights.isActive()
            && !EndlessVerticalEngine.isExtendedY(level,pos.getY()) && cir.getReturnValue()!=null)
            EndlessVerticalEngine.world(level).invalidateLighting(pos);
    }

    @Invoker("updateBlockEntityTicker")
    protected abstract void endless$updateBlockEntityTicker(BlockEntity blockEntity);

    // LevelChunk indexes X/Z within itself. Map writers pass local coordinates,
    // while normal world lookups pass absolute positions. Keep the common path allocation-free.
    @org.spongepowered.asm.mixin.Unique
    private static BlockPos endless$inChunk(LevelChunk chunk, BlockPos pos) {
        int x = chunk.getPos().getMinBlockX() + (pos.getX() & 15);
        int z = chunk.getPos().getMinBlockZ() + (pos.getZ() & 15);
        return x == pos.getX() && z == pos.getZ() ? pos : new BlockPos(x, pos.getY(), z);
    }

    @Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
    private void endless$getBlockState(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        LevelChunk self = (LevelChunk) (Object) this;
        if (EndlessVerticalEngine.isExtendedY(self.getLevel(), pos.getY())) {
            cir.setReturnValue(EndlessVerticalEngine.world(self.getLevel()).getBlockState(endless$inChunk(self, pos)));
        }
    }

    @Inject(method = "getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;",
        at = @At("HEAD"), cancellable = true)
    private void endless$getFluidState(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        LevelChunk self = (LevelChunk) (Object) this;
        if (EndlessVerticalEngine.isExtendedY(self.getLevel(), pos.getY())) {
            cir.setReturnValue(EndlessVerticalEngine.world(self.getLevel()).getFluidState(endless$inChunk(self, pos)));
        }
    }

    @Inject(method = "getFluidState(III)Lnet/minecraft/world/level/material/FluidState;",
        at = @At("HEAD"), cancellable = true)
    private void endless$getFluidState(int x, int y, int z, CallbackInfoReturnable<FluidState> cir) {
        LevelChunk self = (LevelChunk) (Object) this;
        if (EndlessVerticalEngine.isExtendedY(self.getLevel(), y)) {
            cir.setReturnValue(EndlessVerticalEngine.world(self.getLevel()).getFluidState(new BlockPos(
                self.getPos().getMinBlockX() + (x & 15), y, self.getPos().getMinBlockZ() + (z & 15))));
        }
    }

    @Inject(method = "setBlockState", at = @At("HEAD"), cancellable = true)
    private void endless$setBlockState(
        BlockPos pos,
        BlockState state,
        boolean moved,
        CallbackInfoReturnable<BlockState> cir
    ) {
        LevelChunk self = (LevelChunk) (Object) this;
        Level level = self.getLevel();
        if (!EndlessVerticalEngine.isExtendedY(level, pos.getY())) {
            return;
        }

        MinecraftVerticalWorld vertical = EndlessVerticalEngine.world(level);
        BlockState oldState = vertical.setBlockState(pos, state);
        if (oldState == state) {
            cir.setReturnValue(null);
            return;
        }

        if (!level.isClientSide) {
            oldState.onRemove(level, pos, state, moved);
        }

        if (oldState.getBlock() instanceof EntityBlock
            && oldState.getBlock() != state.getBlock()) {
            self.removeBlockEntity(pos);
        }

        if (!level.isClientSide) {
            state.onPlace(level, pos, oldState, moved);
        }

        if (state.getBlock() instanceof EntityBlock entityBlock) {
            BlockEntity blockEntity = self.getBlockEntity(pos);
            if (blockEntity == null) {
                blockEntity = entityBlock.newBlockEntity(pos, state);
                if (blockEntity != null) {
                    // Match vanilla LevelChunk#setBlockState: this installs the
                    // map entry, ticker, and server game-event listener.
                    self.addAndRegisterBlockEntity(blockEntity);
                }
            } else {
                blockEntity.setBlockState(state);
                // Match vanilla's existing-BE branch without re-registering a
                // duplicate game-event listener.
                endless$updateBlockEntityTicker(blockEntity);
            }
        }

        self.setUnsaved(true);
        cir.setReturnValue(oldState);
    }
}
