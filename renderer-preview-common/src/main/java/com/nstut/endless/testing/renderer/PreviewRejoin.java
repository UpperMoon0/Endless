package com.nstut.endless.testing.renderer;

import com.nstut.endless.testing.LiveSameJvmRejoinTest;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;

/** Save and reopen the fixture without re-running world setup. Called from client
 * ticks and render callbacks, including callbacks nested inside level transitions. */
public final class PreviewRejoin {
    private enum Phase { INITIAL, STOP, CLEAR, JOIN, RESUMED }
    private Phase phase = Phase.INITIAL;
    private MinecraftServer previous;
    private String world;

    public boolean start(Minecraft mc, String name) {
        if (phase != Phase.INITIAL) return false;
        previous = mc.getSingleplayerServer();
        world = name;
        phase = Phase.STOP;
        previous.halt(false);
        return true;
    }

    public boolean waiting(Minecraft mc) {
        switch (phase) {
            case INITIAL, RESUMED -> { return false; }
            case STOP -> {
                if (previous.isShutdown()) {
                    phase = Phase.CLEAR;
                    LiveSameJvmRejoinTest.clearPreview(mc);
                }
            }
            case CLEAR -> {
                if (mc.level == null && !mc.hasSingleplayerServer() && mc.getOverlay() == null) {
                    phase = Phase.JOIN;
                    LiveSameJvmRejoinTest.reopenPreview(mc, world);
                }
            }
            case JOIN -> {
                if (mc.level != null && mc.player != null && mc.getSingleplayerServer() != null
                        && mc.getSingleplayerServer() != previous && mc.getOverlay() == null) {
                    previous = null;
                    phase = Phase.RESUMED;
                }
            }
        }
        return true;
    }

    public boolean resumed() { return phase == Phase.RESUMED; }
}
