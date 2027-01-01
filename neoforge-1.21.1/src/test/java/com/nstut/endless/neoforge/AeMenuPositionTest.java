package com.nstut.endless.neoforge;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AeMenuPositionTest {
    @Test void preservesCoordinatesAndFollowingPartSide() {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (int y : new int[]{-8_000_000, -1_000_000, -2049, -2048, 576, 2047, 2048, 1_000_000, 7_999_999}) {
                var pos = new BlockPos(-123, y, 456);
                AeMenuPosition.write(buf, pos).writeByte(4);
                if (y >= -2048 && y < 2048) assertEquals(pos.asLong(), buf.getLong(buf.readerIndex()));
                assertEquals(pos, AeMenuPosition.read(buf));
                assertEquals(4, buf.readByte());
                assertFalse(buf.isReadable());
            }
        } finally {
            buf.release();
        }
    }
}
