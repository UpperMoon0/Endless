package com.nstut.endless.neoforge;

import com.nstut.endless.heights.EndlessLogicalHeights;
import com.nstut.endless.heights.EndlessHeights;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.PushReaction;

public final class XaeroCaves {
    private XaeroCaves() {}

    public static boolean sparse(int y) {
        return EndlessLogicalHeights.isActive() && EndlessLogicalHeights.isSparseBuildHeight(y);
    }

    // A player below the dense floor can have a cave start just inside it.
    // Keep both native sentinel modes and never scan outside logical bounds.
    public static int scanBottom(int dense, int start) {
        if (!EndlessLogicalHeights.isActive() || !EndlessLogicalHeights.contains(start)) return dense;
        int limit = Math.max(EndlessHeights.getMinBuildHeight(), start - 255);
        return sparse(start) ? limit : Math.min(dense, limit);
    }

    // Only extend native dense cave detection when its search would cross
    // the ceiling. Leave native heightmap and manual behavior intact on a miss.
    public static boolean crossesCeiling(int y) {
        int top = EndlessHeights.getDenseMaxBuildHeight();
        return EndlessLogicalHeights.isActive() && y < top && y >= top - 63
            && EndlessLogicalHeights.contains(top);
    }

    public static int start(Level level, double x, int y, double z, int mode, boolean manual) {
        int radius = mode < 0 ? 1 : Math.max(0, mode - 1);
        int start = y + 3;
        while (start > y && !EndlessLogicalHeights.contains(start)) start--;
        int fallback = manual ? start : Integer.MAX_VALUE;
        var pos = new BlockPos.MutableBlockPos();
        // Never walk up to the logical sky or generate missing chunks for the map.
        for (int dx = -radius; dx <= radius; dx++) {
            column: for (int dz = -radius; dz <= radius; dz++) {
                pos.set(Mth.floor(x) + dx, y, Mth.floor(z) + dz);
                if (!level.hasChunkAt(pos)) return fallback;
                for (int h = y; h < y + 64 && EndlessLogicalHeights.contains(h); h++) {
                    pos.setY(h);
                    var state = level.getBlockState(pos);
                    if (state.isAir() || state.is(BlockTags.LEAVES) || state.is(Blocks.BARRIER)
                            || state.getPistonPushReaction() == PushReaction.DESTROY
                            || !state.isSolidRender(level, pos)) continue;
                    if (dx == 0 && dz == 0) start = Math.min(start, h);
                    continue column;
                }
                return fallback;
            }
        }
        return start;
    }
}
