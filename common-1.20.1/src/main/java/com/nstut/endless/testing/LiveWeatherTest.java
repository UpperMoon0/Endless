package com.nstut.endless.testing;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

/** Dedicated disposable flat world with a wet control before and after a Nether visit. */
public final class LiveWeatherTest {
    private static int ticks;
    private static final BlockPos CONTROL = new BlockPos(8, 96, 8);

    public static void tick(MinecraftServer server) {
        if (!Boolean.getBoolean("endless.test.weather") || server.getPlayerList().getPlayers().isEmpty()) return;
        var player = server.getPlayerList().getPlayers().get(0);
        var overworld = server.overworld();
        var nether = server.getLevel(Level.NETHER);
        String phase = System.getenv("ENDLESS_WEATHER_PHASE");
        if ("B".equals(phase)) {
            if (++ticks == 1) {
                if (player.level() != nether || player.blockPosition().getY() != 512)
                    throw new IllegalStateException("Did not log back into the Nether above the roof");
                overworld.setWeatherParameters(0, 6000, true, false);
            }
            if (ticks == 180) {
                if (nether.isRainingAt(player.blockPosition())) throw new IllegalStateException("Rain after relog");
                player.teleportTo(overworld, 8.5, 96, 8.5, 0, 0);
            }
            if (ticks == 240 && overworld.isRainingAt(CONTROL)) System.out.println("ENDLESS_WEATHER_SERVER_PASS");
            return;
        }
        switch (++ticks) {
            case 20 -> {
                // Vanilla rain audio samples surfaces within ten blocks of the camera.
                for (int x = -3; x <= 19; x++) for (int z = -3; z <= 19; z++)
                    overworld.setBlockAndUpdate(new BlockPos(x, 95, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(overworld, 8.5, 96, 8.5, 0, 0);
                overworld.setWeatherParameters(0, 6000, true, false);
            }
            case 180 -> {
                if (!overworld.isRainingAt(CONTROL)) throw new IllegalStateException("Missing rain control");
                player.teleportTo(nether, 8.5, 96, 8.5, 0, 0);
            }
            case 280, 380, 480 -> {
                if (player.level() != nether || nether.isRainingAt(player.blockPosition()))
                    throw new IllegalStateException("Bad Nether precipitation at " + player.blockPosition());
                if (ticks == 480 && "A".equals(phase)) {
                    server.saveEverything(true, true, true);
                    System.out.println("ENDLESS_WEATHER_LOGOUT_SERVER_PASS");
                } else if (ticks == 480) player.teleportTo(overworld, 8.5, 96, 8.5, 0, 0);
                else player.teleportTo(nether, 8.5, ticks == 280 ? 160 : 512, 8.5, 0, 0);
            }
            case 540 -> {
                if ("A".equals(phase)) return;
                if (player.level() != overworld || !overworld.isRainingAt(CONTROL))
                    throw new IllegalStateException("Overworld rain lost on return");
                System.out.println("ENDLESS_WEATHER_SERVER_PASS");
            }
        }
    }
}
