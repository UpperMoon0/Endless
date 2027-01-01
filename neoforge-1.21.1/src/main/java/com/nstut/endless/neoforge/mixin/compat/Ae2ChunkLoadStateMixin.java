package com.nstut.endless.neoforge.mixin.compat;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.ArrayList;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** AE2 19.2.20 packs ticket owners, even though releaseAll compares full positions. */
@Pseudo
@Mixin(targets = "appeng.server.services.ChunkLoadState", remap = false)
public abstract class Ae2ChunkLoadStateMixin {
    @Unique private static final String endless$owners = "endless:ticket_owners_xyz";
    @Shadow @Final private Long2ObjectMap<Set<BlockPos>> forceLoadedChunks;

    @Inject(method = "save(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;",
        at = @At("RETURN"))
    private void endless$save(CompoundTag tag, HolderLookup.Provider provider, CallbackInfoReturnable<CompoundTag> cir) {
        for (Tag entry : cir.getReturnValue().getList("forcedChunks", Tag.TAG_COMPOUND)) {
            CompoundTag chunk = (CompoundTag) entry;
            var owners = forceLoadedChunks.get(ChunkPos.asLong(chunk.getInt("cx"), chunk.getInt("cz")));
            var exact = new ArrayList<Integer>();
            var packed = new ArrayList<Long>();
            for (BlockPos pos : owners) {
                if (pos.equals(BlockPos.of(pos.asLong()))) {
                    packed.add(pos.asLong());
                } else {
                    exact.add(pos.getX());
                    exact.add(pos.getY());
                    exact.add(pos.getZ());
                }
            }
            if (!exact.isEmpty()) {
                // Never expose an aliased owner in AE2's legacy array.
                chunk.putLongArray("blocks", packed);
                chunk.putIntArray(endless$owners, exact);
            }
        }
    }

    @Inject(method = "<init>(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/nbt/CompoundTag;)V",
        at = @At("RETURN"))
    private void endless$load(ServerLevel level, CompoundTag tag, CallbackInfo ci) {
        for (Tag entry : tag.getList("forcedChunks", Tag.TAG_COMPOUND)) {
            CompoundTag chunk = (CompoundTag) entry;
            if (!chunk.contains(endless$owners)) continue;
            int[] xyz = chunk.getIntArray(endless$owners);
            if (xyz.length == 0 || xyz.length % 3 != 0) {
                throw new IllegalArgumentException("Invalid AE2 ticket owner coordinates");
            }
            var owners = forceLoadedChunks.get(ChunkPos.asLong(chunk.getInt("cx"), chunk.getInt("cz")));
            for (int i = 0; i < xyz.length; i += 3) {
                owners.add(new BlockPos(xyz[i], xyz[i + 1], xyz[i + 2]));
            }
        }
    }
}
