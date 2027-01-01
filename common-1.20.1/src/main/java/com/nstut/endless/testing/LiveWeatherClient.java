package com.nstut.endless.testing;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

public final class LiveWeatherClient {
    private static final String PHASE = System.getenv("ENDLESS_WEATHER_PHASE");
    private static int weatherStage = "B".equals(PHASE) ? 3 : 0;
    private static int draws, sounds, netherDraws, netherSounds, samples;

    public static void observe(boolean sound) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        if (level.dimension() == Level.NETHER) {
            if (sound) netherSounds++; else netherDraws++;
        } else if (level.dimension() == Level.OVERWORLD) {
            if (sound) sounds++; else draws++;
        }
    }

    public static void checkWeather(Minecraft mc) {
        if (mc.level == null || mc.player == null || weatherStage > 4) return;
        var pos = mc.player.blockPosition();
        // ClientLevel.hasChunk is unconditional. Wait for the actual biome
        // packet instead of checking the placeholder plains biome during travel.
        if (mc.level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return;
        if (weatherStage == 0 || weatherStage == 4) {
            if (mc.level.dimension() == Level.OVERWORLD && mc.level.isRainingAt(pos)) {
                if (PHASE != null && (draws == 0 || sounds == 0)) return;
                if (netherDraws != 0 || netherSounds != 0) {
                    System.out.println("ENDLESS_LIVE_JOIN_TEST_FAIL rain in Nether draws=" + netherDraws + " sounds=" + netherSounds);
                    weatherStage = 6;
                    return;
                }
                if (++weatherStage == 5) System.out.println("ENDLESS_WEATHER_CLIENT_PASS draws=" + draws + " sounds=" + sounds);
            }
            return;
        }
        int expectedY = weatherStage == 1 ? 96 : weatherStage == 2 ? 160 : 512;
        if (mc.level.dimension() != Level.NETHER || pos.getY() != expectedY) return;
        var biome = mc.level.getBiome(pos).value();
        if (biome.hasPrecipitation() || mc.level.isRainingAt(pos)) {
            System.out.println("ENDLESS_LIVE_JOIN_TEST_FAIL unexpected precipitation at " + pos
                + " biome=" + mc.level.getBiome(pos) + " rainLevel=" + mc.level.getRainLevel(1));
            weatherStage = 6;
            return;
        }
        if (++samples < 20) return;
        samples = 0;
        if (netherDraws != 0 || netherSounds != 0) {
            System.out.println("ENDLESS_LIVE_JOIN_TEST_FAIL rain in Nether draws=" + netherDraws + " sounds=" + netherSounds);
            weatherStage = 6;
            return;
        }
        System.out.println("ENDLESS_DRY_NETHER y=" + expectedY + " rainLevel=" + mc.level.getRainLevel(1));
        weatherStage++;
        if (weatherStage == 4 && "A".equals(PHASE)) {
            System.out.println("ENDLESS_WEATHER_LOGOUT_CLIENT_PASS draws=" + draws + " sounds=" + sounds);
            weatherStage = 6;
        }
    }
}
