package com.nstut.weather;

import com.nstut.endless.testing.LiveWeatherTest;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;

public final class ControlServer implements DedicatedServerModInitializer {
    public void onInitializeServer() {
        if (FabricLoader.getInstance().isModLoaded("endless")) throw new IllegalStateException("Endless in control");
        ServerTickEvents.END_SERVER_TICK.register(LiveWeatherTest::tick);
        System.out.println("ENDLESS_WEATHER_CONTROL_SERVER");
    }
}
