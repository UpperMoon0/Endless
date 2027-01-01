package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.sugar.Local;
import com.nstut.endless.neoforge.XaeroArchive;
import com.nstut.endless.neoforge.XaeroPixelHeight;
import java.io.File;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "xaero.map.file.MapSaveLoad", remap = false)
public abstract class XaeroArchiveMixin {
    @Unique private final ThreadLocal<XaeroArchive> endless$writer = new ThreadLocal<>();
    @Unique private final ThreadLocal<XaeroArchive> endless$reader = new ThreadLocal<>();

    @Inject(method = "saveRegion", require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/zip/ZipOutputStream;putNextEntry(Ljava/util/zip/ZipEntry;)V"))
    private void endless$start(CallbackInfoReturnable<Boolean> ci, @Local ZipEntry entry) {
        endless$writer.set(new XaeroArchive(entry));
    }

    @Inject(method = "savePixel", require = 1, at = @At("HEAD"))
    private void endless$record(@Coerce Object pixel, java.io.DataOutputStream out,
                                net.minecraft.core.Registry<?> registry, CallbackInfo ci) {
        var data = endless$writer.get();
        if (data != null) data.save((XaeroPixelHeight) pixel);
    }

    @Inject(method = "saveRegion", require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/zip/ZipOutputStream;closeEntry()V", shift = At.Shift.AFTER))
    private void endless$finish(CallbackInfoReturnable<Boolean> ci, @Local ZipOutputStream zip) throws IOException {
        var data = endless$writer.get();
        endless$writer.remove();
        if (data != null) data.finish(zip);
    }

    @Inject(method = "loadRegion", require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/zip/ZipInputStream;getNextEntry()Ljava/util/zip/ZipEntry;"))
    private void endless$open(CallbackInfoReturnable<Boolean> ci, @Local File file) {
        endless$reader.set(XaeroArchive.read(file));
    }

    @Inject(method = "loadPixel", require = 1, at = @At("RETURN"))
    private void endless$restore(Integer next, @Coerce Object pixel, java.io.DataInputStream in,
                                 int minor, int major, boolean modern, net.minecraft.core.HolderLookup<?> blocks,
                                 @Coerce Object biomes, net.minecraft.core.Registry<?> registry, CallbackInfo ci) {
        var data = endless$reader.get();
        if (data != null) data.restore((XaeroPixelHeight) pixel);
    }

    @Inject(method = "loadRegion", require = 1, at = @At("RETURN"))
    private void endless$release(CallbackInfoReturnable<Boolean> ci) {
        endless$reader.remove();
    }
}
