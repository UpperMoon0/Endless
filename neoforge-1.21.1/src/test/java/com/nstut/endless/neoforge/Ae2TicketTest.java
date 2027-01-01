package com.nstut.endless.neoforge;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;

@EnabledIfSystemProperty(named = "endless.test.ae2", matches = "true")
class Ae2TicketTest {
    @Test
    @SuppressWarnings("unchecked")
    void distinctOwnersSurviveNativeSaveAndLoad() throws Exception {
        Class<?> type = Class.forName("appeng.server.services.ChunkLoadState");
        var ctor = type.getDeclaredConstructor(ServerLevel.class, CompoundTag.class);
        ctor.setAccessible(true);
        var field = type.getDeclaredField("forceLoadedChunks");
        field.setAccessible(true);
        var state = (SavedData) ctor.newInstance(null, new CompoundTag());
        long chunk = ChunkPos.asLong(2, -2);
        Set<BlockPos> owners = Set.of(new BlockPos(32, 64, -32), new BlockPos(32, 4160, -32),
            new BlockPos(32, -4032, -32), new BlockPos(32, -1_000_000, -32));
        ((Long2ObjectMap<Set<BlockPos>>) field.get(state)).put(chunk, new HashSet<>(owners));
        var tag = state.save(new CompoundTag(), null);
        var row = tag.getList("forcedChunks", 10).getCompound(0);
        org.junit.jupiter.api.Assertions.assertArrayEquals(new long[] {new BlockPos(32, 64, -32).asLong()},
            row.getLongArray("blocks"));
        var legacy = tag.copy();
        legacy.getList("forcedChunks", 10).getCompound(0).remove("endless:ticket_owners_xyz");
        assertEquals(Set.of(new BlockPos(32, 64, -32)),
            ((Long2ObjectMap<?>) field.get(ctor.newInstance(null, legacy))).get(chunk));
        var loaded = ctor.newInstance(null, tag);
        assertEquals(owners, ((Long2ObjectMap<?>) field.get(loaded)).get(chunk));
    }
}
