package com.nstut.endless.neoforge.mixin.compat;

import com.nstut.endless.neoforge.EndlessNeoForgeClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.render.vanilla.VanillaChunkedSubLevelRenderData", remap = false)
public abstract class SableDrawProbeMixin {
    @Inject(method = "renderChunkedSubLevel", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;draw()V", shift = At.Shift.AFTER), require = 1)
    private void endless$afterCraftDraw(CallbackInfo ci) {
        EndlessNeoForgeClient.recordCraftDraw(this);
    }
}
