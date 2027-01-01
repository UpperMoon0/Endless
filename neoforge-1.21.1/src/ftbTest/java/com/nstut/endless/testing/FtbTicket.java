package com.nstut.endless.testing;

import dev.ftb.mods.ftbchunks.api.FTBChunksAPI;
import dev.ftb.mods.ftbchunks.api.Protection;
import dev.ftb.mods.ftblibrary.math.ChunkDimPos;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;

public final class FtbTicket {
    public static void check(ServerLevel level, BlockPos pos, String operation) {
        var manager = FTBChunksAPI.api().getManager();
        var player = level.players().getFirst();
        var source = player.createCommandSourceStack();
        var owner = manager.getOrCreateData(player);
        var chunk = new ChunkDimPos(level, pos);
        if (operation.equals("claim")) {
            owner.claim(source, chunk, false);
            owner.forceLoad(source, chunk, false);
        }
        var claimed = manager.getChunk(chunk);
        if (claimed == null || !claimed.isForceLoaded() || !claimed.getTeamData().isTeamMember(player.getUUID()))
            throw new IllegalStateException("Lost FTB claim/ticket at " + pos);
        if (operation.equals("release")) {
            owner.unForceLoad(source, chunk, false);
            owner.unclaim(source, chunk, false);
            if (manager.getChunk(chunk) != null) throw new IllegalStateException("FTB claim not removed");
        } else if (operation.equals("edit")) {
            if (manager.shouldPreventInteraction(player, InteractionHand.MAIN_HAND, pos, Protection.EDIT_BLOCK, null)
                || manager.shouldPreventInteraction(player, InteractionHand.MAIN_HAND, pos, Protection.INTERACT_BLOCK, null))
                throw new IllegalStateException("Claim owner denied access at " + pos);
        }
    }
}
