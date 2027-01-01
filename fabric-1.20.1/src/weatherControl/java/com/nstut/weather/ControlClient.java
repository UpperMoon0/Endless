package com.nstut.weather;

import com.nstut.endless.testing.LiveWeatherClient;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

public final class ControlClient implements ClientModInitializer {
    private boolean joined;
    public void onInitializeClient() {
        if (FabricLoader.getInstance().isModLoaded("endless")) throw new IllegalStateException("Endless in control");
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!joined && mc.player != null && mc.level != null) {
                joined = true;
                System.out.println("ENDLESS_LIVE_JOIN_TEST_PASS weather control without Endless");
            }
            LiveWeatherClient.checkWeather(mc);
        });
    }
}
