package com.nstut.endless.neoforge;

import com.nstut.endless.heights.EndlessLogicalHeights;
import com.nstut.endless.testing.LiveJoinTest;
import com.nstut.endless.testing.LiveSameJvmRejoinTest;
import com.nstut.endless.vertical.EndlessVerticalEngine;
import com.nstut.endless.vertical.VerticalPageSnapshot;
import com.nstut.endless.vertical.VerticalClientUpdates;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import com.nstut.endless.neoforge.compat.EmbeddiumFrameClock;

@EventBusSubscriber(modid = com.nstut.endless.Endless.MOD_ID, value = Dist.CLIENT)
public final class EndlessNeoForgeClient {
    private EndlessNeoForgeClient() {}

    // Loader frame events also work when a renderer bootstrap loads Minecraft
    // before an optional Minecraft mixin can be applied.
    @SubscribeEvent
    public static void beginRenderFrame(RenderFrameEvent.Pre event) { EmbeddiumFrameClock.beginFrame(); }
    @SubscribeEvent
    public static void endRenderFrame(RenderFrameEvent.Post event) {
        EmbeddiumFrameClock.endFrame();
        com.nstut.endless.testing.LiveCreateTrainClientTest.endFrame();
    }

    private static Object drawnCraft;

    public static void recordCraftDraw(Object renderData) {
        drawnCraft = renderData;
    }

    private static boolean observedAirborne;
    private static boolean observedNegative;

    @SubscribeEvent
    public static void checkAirborne(RenderFrameEvent.Post event) throws ReflectiveOperationException {
        Object drawn = drawnCraft;
        drawnCraft = null;
        if (drawn == null) return;
        String phase = System.getProperty("endless.test.airborne");
        if (phase == null || (observedAirborne && (observedNegative || phase.equals("A")))) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        var container = Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer")
            .getMethod("getContainer", net.minecraft.client.multiplayer.ClientLevel.class).invoke(null, mc.level);
        if (container == null) return;
        for (Object craft : (java.util.List<?>) container.getClass().getMethod("getAllSubLevels").invoke(container)) {
            Object pose = craft.getClass().getMethod("renderPose").invoke(craft);
            var pos = (org.joml.Vector3dc) pose.getClass().getMethod("position").invoke(pose);
            if (!observedNegative && Math.abs(pos.y() + 1_000_000) < 128
                    && craft.getClass().getMethod("getRenderData").invoke(craft) == drawn) {
                observedNegative = true;
                System.out.println("ENDLESS_AERO_CLIENT_NEGATIVE drawn=true y=" + pos.y());
            }
            if (!observedAirborne && Math.abs(pos.y() - 1_000_000) < 128 && craft.getClass().getMethod("getRenderData").invoke(craft) == drawn) {
                observedAirborne = true;
                System.out.println("ENDLESS_AERO_CLIENT_POSE drawn=true y=" + pos.y());
            }
        }
    }

    static void applyVerticalPage(VerticalPageSnapshot snapshot) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || !EndlessLogicalHeights.isActive()) return;
        com.nstut.endless.vertical.VerticalClientUpdates.apply(client, snapshot);
    }

    @SubscribeEvent
    public static void clientTick(ClientTickEvent.Post event) {
        VerticalClientUpdates.tick(Minecraft.getInstance());
        if (LiveJoinTest.isArmed()) LiveJoinTest.tick();
        if (LiveSameJvmRejoinTest.isArmed()) LiveSameJvmRejoinTest.tick();
    }

    @SubscribeEvent
    public static void loggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        var level = Minecraft.getInstance().level;
        if (level != null) EndlessVerticalEngine.close(level);
        VerticalClientUpdates.reset();
    }
}
