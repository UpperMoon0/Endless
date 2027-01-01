package com.nstut.endless.testing;

import dev.ftb.mods.ftbchunks.api.FTBChunksAPI;
import dev.ftb.mods.ftbchunks.api.Protection;
import dev.ftb.mods.ftblibrary.math.ChunkDimPos;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;

public final class FtbTicket {
    public static void check(ServerLevel level, BlockPos pos, String operation) {
        var manager = FTBChunksAPI.api().getManager();
        var player = level.getServer().getPlayerList().getPlayerByName("EndlessTicket");
        var source = player.createCommandSourceStack();
        var owner = manager.getOrCreateData(player);
        var chunk = new ChunkDimPos(level, pos);
        if (operation.equals("claim")) {
            owner.claim(source, chunk, false);
            owner.forceLoad(source, chunk, false);
        }
        var claimed = manager.getChunk(chunk);
        if (operation.equals("reacquire")) {
            if (claimed == null || claimed.isForceLoaded() || !claimed.getTeamData().isTeamMember(player.getUUID()))
                throw new IllegalStateException("Unloaded claim lost or still forced at " + pos);
            owner.forceLoad(source, chunk, false);
            claimed = manager.getChunk(chunk);
        }
        if (claimed == null || !claimed.isForceLoaded() || !claimed.getTeamData().isTeamMember(player.getUUID()))
            throw new IllegalStateException("Lost FTB claim/ticket at " + pos);
        if (operation.equals("pause")) {
            owner.unForceLoad(source, chunk, false);
        } else if (operation.equals("release")) {
            owner.unForceLoad(source, chunk, false);
            owner.unclaim(source, chunk, false);
            if (manager.getChunk(chunk) != null) throw new IllegalStateException("FTB claim not removed");
        } else if (operation.equals("edit")) {
            var guest = FakePlayerFactory.get(level, new GameProfile(
                UUID.fromString("dfef198b-e9bf-4614-9ef1-2b51734b77cb"), "TicketGuest"));
            if (claimed.getTeamData().isTeamMember(guest.getUUID())
                || !manager.shouldPreventInteraction(guest, InteractionHand.MAIN_HAND, pos, Protection.EDIT_BLOCK, null)
                || !manager.shouldPreventInteraction(guest, InteractionHand.MAIN_HAND, pos, Protection.INTERACT_BLOCK, null))
                throw new IllegalStateException("Outside automation could modify claim at " + pos);
            if (manager.shouldPreventInteraction(player, InteractionHand.MAIN_HAND, pos, Protection.EDIT_BLOCK, null)
                || manager.shouldPreventInteraction(player, InteractionHand.MAIN_HAND, pos, Protection.INTERACT_BLOCK, null))
                throw new IllegalStateException("Claim owner denied access at " + pos);
            var target = pos.south(2);
            if (!level.isEmptyBlock(target)) throw new IllegalStateException("Occupied fixture " + target);
            var previous = player.getMainHandItem();
            try {
                var stack = new ItemStack(Items.GLASS);
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                var hit = new BlockHitResult(Vec3.atCenterOf(target), Direction.UP, target, false);
                var placed = stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
                if (!placed.consumesAction() || !level.getBlockState(target).is(Blocks.GLASS))
                    throw new IllegalStateException("Owner placement failed at " + target);
                var visitor = level.getServer().getPlayerList().getPlayerByName("EndlessGuest");
                if ("B".equals(System.getenv("ENDLESS_TEST_COLD_RESTART_PHASE")) && visitor == null)
                    throw new IllegalStateException("Visitor left before claim check");
                if (visitor != null) {
                    if (claimed.getTeamData().isTeamMember(visitor.getUUID())
                            || !manager.shouldPreventInteraction(visitor, InteractionHand.MAIN_HAND, pos, Protection.EDIT_BLOCK, null)
                            || !manager.shouldPreventInteraction(visitor, InteractionHand.MAIN_HAND, pos, Protection.INTERACT_BLOCK, null)
                            || visitor.gameMode.destroyBlock(target) || !level.getBlockState(target).is(Blocks.GLASS))
                        throw new IllegalStateException("Visitor could modify claim at " + target);
                    System.out.println("ENDLESS_FTB_VISITOR_DENIED y=" + pos.getY() + " ownerBlockIntact=true");
                }
                if (!player.gameMode.destroyBlock(target) || !level.isEmptyBlock(target))
                    throw new IllegalStateException("Claimed placement/break failed at " + target);
            } finally {
                player.setItemInHand(InteractionHand.MAIN_HAND, previous);
            }
            System.out.println("ENDLESS_FTB_EDIT_PASS y=" + pos.getY() + " guestAutomationDenied=true");
        }
    }
}
