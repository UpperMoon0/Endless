package com.nstut.endless.testing;

import appeng.blockentity.networking.CreativeEnergyCellBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

public final class AeGrid {
    private AeGrid() {}

    public static void tick(ServerLevel level, BlockPos pos, String phase, int age) {
        BlockPos bridge = pos.east();
        BlockPos drivePos = pos.east(2);
        if (age == 0 && phase.equals("A")) {
            level.setBlockAndUpdate(pos, AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
            level.setBlockAndUpdate(bridge, AEBlocks.ENERGY_ACCEPTOR.block().defaultBlockState());
            level.setBlockAndUpdate(drivePos, AEBlocks.DRIVE.block().defaultBlockState());
            var drive = (DriveBlockEntity) level.getBlockEntity(drivePos);
            drive.getInternalInventory().setItemDirect(0, AEItems.ITEM_CELL_1K.stack());
            drive.setChanged();
        }
        if (age != 40 && age != 80 && age != 120) return;
        var cell = (CreativeEnergyCellBlockEntity) level.getBlockEntity(pos);
        var drive = (DriveBlockEntity) level.getBlockEntity(drivePos);
        var source = cell.getMainNode().getNode();
        var sink = drive.getMainNode().getNode();
        boolean connected = age != 80;
        if (source == null || sink == null || (source.getGrid() == sink.getGrid()) != connected
                || drive.isPowered() != connected || !drive.getBlockPos().equals(drivePos))
            throw new IllegalStateException("AE2 grid state mismatch at " + drivePos + " age=" + age);
        var inv = drive.getInternalInventory();
        if (!ItemStack.matches(inv.getStackInSlot(0), AEItems.ITEM_CELL_1K.stack()))
            throw new IllegalStateException("AE2 cell changed at " + drivePos);
        for (int i = 1; i < inv.size(); i++) {
            if (!inv.getStackInSlot(i).isEmpty()) throw new IllegalStateException("Duplicated cell at " + drivePos);
        }
        if (age == 40) level.removeBlock(bridge, false);
        if (age == 80) level.setBlockAndUpdate(bridge, AEBlocks.ENERGY_ACCEPTOR.block().defaultBlockState());
        if (age == 120) System.out.println("ENDLESS_AE2_GRID_PASS phase=" + phase + " y=" + pos.getY());
    }
}
