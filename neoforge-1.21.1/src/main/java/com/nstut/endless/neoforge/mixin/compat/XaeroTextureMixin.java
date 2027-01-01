package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The map cursor reads RegionTexture directly, bypassing the full-height MapBlock. */
@Pseudo
@Mixin(targets = "xaero.map.region.texture.RegionTexture", remap = false)
public abstract class XaeroTextureMixin {
    // Allocate rows only for pixels outside signed 12-bit range. Zero means no correction.
    @Unique private int[][] endless$rows;

    @Unique private void endless$store(int index, int y) {
        boolean extended = y < -2048 || y > 2047;
        if (endless$rows == null) {
            if (!extended) return;
            endless$rows = new int[128][];
        }
        int row = index >> 6;
        if (endless$rows[row] == null) {
            if (!extended) return;
            endless$rows[row] = new int[64];
        }
        endless$rows[row][index & 63] = extended ? y : 0;
    }

    @Unique private int endless$decode(int vanilla, int x, int row) {
        // Native removal and reset clear the presence bit. Every subsequent put
        // replaces the correction, including dense overwrites.
        int[][] rows = endless$rows;
        if (vanilla == 32767 || vanilla == Integer.MIN_VALUE || rows == null || rows[row] == null) return vanilla;
        int y = rows[row][x];
        return y == 0 ? vanilla : y;
    }

    @Inject(method = "readCacheData", at = @At("HEAD"), require = 1)
    private void endless$replaceCache(CallbackInfo ci) {
        endless$rows = null;
    }

    @Inject(method = "putHeight(II)V", at = @At("HEAD"), require = 1)
    private void endless$put(int index, int y, CallbackInfo ci) {
        endless$store(index, y);
    }

    @Inject(method = "putTopHeight(II)V", at = @At("HEAD"), require = 1)
    private void endless$putTop(int index, int y, CallbackInfo ci) {
        endless$store(index + 4096, y);
    }

    @ModifyReturnValue(method = "getHeight", at = @At("RETURN"), require = 1)
    private int endless$height(int vanilla, int x, int z) {
        return endless$decode(vanilla, x, z);
    }

    @ModifyReturnValue(method = "getTopHeight", at = @At("RETURN"), require = 1)
    private int endless$top(int vanilla, int x, int z) {
        return endless$decode(vanilla, x, z + 64);
    }
}
