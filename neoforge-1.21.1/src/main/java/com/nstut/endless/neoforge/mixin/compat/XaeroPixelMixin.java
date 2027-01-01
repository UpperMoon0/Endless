package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.nstut.endless.neoforge.XaeroPixelHeight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep the omitted high words of both signed pixel heights while the tile is resident.
 * Xaero's existing packed disk format remains readable by unmodified clients.
 */
@Pseudo
@Mixin(targets = "xaero.map.region.MapBlock", remap = false)
public abstract class XaeroPixelMixin implements XaeroPixelHeight {
    @Unique private int endless$upper;

    @Override public int endless$upperWords() { return endless$upper; }

    @Inject(method = "setHeight(I)V", at = @At("RETURN"), require = 1)
    private void endless$setGround(int y, CallbackInfo ci) {
        endless$upper = (endless$upper & 0xffff) | (y & 0xffff0000);
    }

    @Inject(method = "setTopHeight(I)V", at = @At("RETURN"), require = 1)
    private void endless$setTop(int y, CallbackInfo ci) {
        endless$upper = (endless$upper & 0xffff0000) | (y >>> 16);
    }

    @Inject(method = "prepareForWriting(I)V", at = @At("RETURN"), require = 1)
    private void endless$reset(int y, CallbackInfo ci) {
        endless$upper = (y & 0xffff0000) | (y >>> 16);
    }

    @ModifyReturnValue(method = "getHeight()I", at = @At("RETURN"), require = 1)
    private int endless$ground(int low) {
        return (endless$upper & 0xffff0000) | (low & 0xffff);
    }

    @ModifyReturnValue(method = "getTopHeight()I", at = @At("RETURN"), require = 1)
    private int endless$top(int low) {
        return (endless$upper << 16) | (low & 0xffff);
    }

    @ModifyReturnValue(method = "equalsSlopesExcluded", at = @At("RETURN"), require = 1)
    private boolean endless$equal(boolean equal, @Coerce Object other) {
        return equal && endless$upper == ((XaeroPixelHeight) other).endless$upperWords();
    }
}
