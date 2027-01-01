package com.nstut.endless.neoforge;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

public final class AeMenuPosition {
    // Outside Minecraft's horizontal world border. Keep vanilla positions byte-identical.
    private static final BlockPos ESCAPE = new BlockPos(33_554_431, 0, 33_554_431);

    private AeMenuPosition() {}

    public static FriendlyByteBuf write(FriendlyByteBuf buf, BlockPos pos) {
        if (pos.getY() >= -2048 && pos.getY() < 2048 && !ESCAPE.equals(pos)) return buf.writeBlockPos(pos);
        buf.writeBlockPos(ESCAPE);
        buf.writeInt(pos.getX());
        buf.writeInt(pos.getY());
        buf.writeInt(pos.getZ());
        return buf;
    }

    public static BlockPos read(FriendlyByteBuf buf) {
        var pos = buf.readBlockPos();
        return ESCAPE.equals(pos) ? new BlockPos(buf.readInt(), buf.readInt(), buf.readInt()) : pos;
    }
}
