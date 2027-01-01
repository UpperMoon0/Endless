package com.nstut.endless.neoforge.mixin.compat;

import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "journeymap.client.model.chunk.ChunkMD", remap = false)
public interface JourneyChunkAccessor {
    @Invoker("getChunk") LevelChunk endless$chunk();
}
