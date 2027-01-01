package com.nstut.endless.neoforge.mixin.compat;

import com.nstut.endless.neoforge.AeMenuPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = {"appeng.menu.locator.PartLocator", "appeng.menu.locator.BlockEntityLocator"}, remap = false)
public abstract class Ae2MenuMixin {
    @Redirect(method = "writeToPacket", require = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/FriendlyByteBuf;writeBlockPos(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/network/FriendlyByteBuf;"))
    private FriendlyByteBuf endless$write(FriendlyByteBuf buf, BlockPos pos) {
        return AeMenuPosition.write(buf, pos);
    }

    @Redirect(method = "readFromPacket", require = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/FriendlyByteBuf;readBlockPos()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos endless$read(FriendlyByteBuf buf) {
        return AeMenuPosition.read(buf);
    }
}
