package com.nstut.endless.testing;

import appeng.blockentity.networking.CreativeEnergyCellBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import net.minecraft.world.item.Items;

public final class AeGrid {
    private AeGrid() {}

    public static void tick(ServerLevel level, BlockPos pos, String phase, int age) {
        boolean revisit = phase.equals("revisit");
        if (!revisit && pos.getY() == 160) terminal(level, phase, age);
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
        if (!inv.getStackInSlot(0).is(AEItems.ITEM_CELL_1K.stack().getItem()) || inv.getStackInSlot(0).getCount() != 1)
            throw new IllegalStateException("AE2 cell changed at " + drivePos);
        for (int i = 1; i < inv.size(); i++) {
            if (!inv.getStackInSlot(i).isEmpty()) throw new IllegalStateException("Duplicated cell at " + drivePos);
        }
        var storage = source.getGrid().getStorageService().getInventory();
        var key = AEItemKey.of(Items.DIAMOND);
        var actor = IActionSource.empty();
        // Different amounts distinguish cross-page aliases from an intact grid.
        long count = pos.getY() < 0 ? 11 : pos.getY() > 320 ? 13 : 7;
        boolean seed = age == 40 && phase.equals("A");
        long expected = connected && !seed ? count : 0;
        if (storage.extract(key, 64, Actionable.SIMULATE, actor) != expected)
            throw new IllegalStateException("Incorrect grid contents at " + drivePos + " age=" + age);
        if (seed && storage.insert(key, count, Actionable.MODULATE, actor) != count)
            throw new IllegalStateException("Grid rejected items at " + drivePos);
        if (revisit && age == 40
                && (storage.extract(key, 64, Actionable.MODULATE, actor) != count
                    || storage.extract(key, 64, Actionable.SIMULATE, actor) != 0))
            throw new IllegalStateException("Incorrect extraction after restart at " + drivePos);
        if (revisit) return;
        if (age == 40) level.removeBlock(bridge, false);
        if (age == 80) level.setBlockAndUpdate(bridge, AEBlocks.ENERGY_ACCEPTOR.block().defaultBlockState());
        if (age == 120) System.out.println("ENDLESS_AE2_GRID_PASS phase=" + phase + " y=" + pos.getY());
    }

    // Exercise both native AE2 records after the shared FriendlyByteBuf mixin has loaded.
    private static void checkMenuPositions() {
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            for (String name : new String[]{"BlockEntityLocator", "PartLocator"}) {
                var type = Class.forName("appeng.menu.locator." + name);
                var ctor = type.getDeclaredConstructors()[0];
                var read = type.getDeclaredMethod("readFromPacket", net.minecraft.network.FriendlyByteBuf.class);
                var write = type.getDeclaredMethod("writeToPacket", net.minecraft.network.FriendlyByteBuf.class);
                ctor.setAccessible(true);
                read.setAccessible(true);
                write.setAccessible(true);
                for (int y : new int[]{-8_000_000, -1_000_000, -2049, -2048, 576, 2047, 2048, 1_000_000, 7_999_999}) {
                    var pos = new BlockPos(-17, y, 42);
                    var locator = name.equals("PartLocator")
                        ? ctor.newInstance(pos, net.minecraft.core.Direction.WEST) : ctor.newInstance(pos);
                    write.invoke(locator, buf);
                    if (y >= -2048 && y < 2048 && buf.getLong(buf.readerIndex()) != pos.asLong())
                        throw new IllegalStateException("Altered vanilla menu position " + locator);
                    buf.writeByte(4);
                    if (!locator.equals(read.invoke(null, buf)) || buf.readByte() != 4 || buf.isReadable())
                        throw new IllegalStateException("AE2 locator mismatch " + locator);
                }
            }
            System.out.println("ENDLESS_AE2_LOCATORS_PASS cases=18");
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot verify AE2 menu positions", ex);
        } finally {
            buf.release();
        }
    }

    private static void terminal(ServerLevel level, String phase, int age) {
        var player = level.players().getFirst();
        var pos = new BlockPos(10, 1_000_000, 10);
        var side = net.minecraft.core.Direction.WEST;
        if (age == 0) {
            level.setBlockAndUpdate(pos.west(2).below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            checkMenuPositions();
            player.teleportTo(8.5, pos.getY(), 10.5);
        }
        if (age == 25) {
            if (!level.getChunkSource().isPositionTicking(net.minecraft.world.level.ChunkPos.asLong(pos)))
                throw new IllegalStateException("Terminal chunk not ticking at " + player.position());
            if (phase.equals("A")) {
                level.setBlockAndUpdate(pos.east(2), AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
                level.setBlockAndUpdate(pos.east(), AEBlocks.DRIVE.block().defaultBlockState());
                var drive = (DriveBlockEntity) level.getBlockEntity(pos.east());
                drive.getInternalInventory().setItemDirect(0, AEItems.ITEM_CELL_1K.stack());
                drive.setChanged();
                appeng.api.parts.PartHelper.setPart(level, pos, null, player,
                    appeng.core.definitions.AEParts.GLASS_CABLE.item(appeng.api.util.AEColor.TRANSPARENT));
                appeng.api.parts.PartHelper.setPart(level, pos, side, player, appeng.core.definitions.AEParts.TERMINAL.get());
            }
        }
        if (age == 65) {
            var drive = (DriveBlockEntity) level.getBlockEntity(pos.east());
            var storage = drive.getMainNode().getNode().getGrid().getStorageService().getInventory();
            var key = AEItemKey.of(Items.EMERALD);
            var actor = IActionSource.empty();
            if (phase.equals("A") && storage.insert(key, 17, Actionable.MODULATE, actor) != 17)
                throw new IllegalStateException("Could not seed terminal");
            if (storage.extract(key, 64, Actionable.SIMULATE, actor) != 17)
                throw new IllegalStateException("Terminal storage mismatch");
            var part = (appeng.parts.reporting.ItemTerminalPart) appeng.api.parts.PartHelper.getPart(level, pos, side);
            if (!appeng.menu.MenuOpener.open(part.getMenuType(player), player,
                    appeng.menu.locator.MenuLocators.forPart(part)))
                throw new IllegalStateException("Terminal refused to open");
        }
        if (age == 110) {
            if (!(player.containerMenu instanceof appeng.menu.me.common.MEStorageMenu))
                throw new IllegalStateException("Terminal closed unexpectedly");
            player.closeContainer();
        }
    }
}
