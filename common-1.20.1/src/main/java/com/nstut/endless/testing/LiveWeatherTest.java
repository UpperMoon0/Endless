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
        switch (++ticks) {
            case 20 -> {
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
                if (ticks == 480) player.teleportTo(overworld, 8.5, 96, 8.5, 0, 0);
                else player.teleportTo(nether, 8.5, ticks == 280 ? 160 : 512, 8.5, 0, 0);
            }
            case 540 -> {
                if (player.level() != overworld || !overworld.isRainingAt(CONTROL))
                    throw new IllegalStateException("Overworld rain lost on return");
                System.out.println("ENDLESS_WEATHER_SERVER_PASS");
            }
        }
    }
}
