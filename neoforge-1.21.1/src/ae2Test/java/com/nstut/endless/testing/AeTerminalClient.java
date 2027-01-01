package com.nstut.endless.testing;

import appeng.api.stacks.AEItemKey;
import appeng.client.gui.me.common.Repo;
import appeng.menu.me.common.MEStorageMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = com.nstut.endless.Endless.MOD_ID, value = Dist.CLIENT)
public final class AeTerminalClient {
    private static boolean verified;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (verified || mc.player == null || mc.screen == null
                || !(mc.player.containerMenu instanceof MEStorageMenu menu)
                || !(menu.getClientRepo() instanceof Repo repo)) return;
        if (Math.abs(mc.player.getY() - 1_000_000) < 2 && repo.getAllEntries().stream()
                .anyMatch(entry -> AEItemKey.of(Items.EMERALD).equals(entry.getWhat()) && entry.getStoredAmount() == 17)) {
            verified = true;
            System.out.println("ENDLESS_AE2_TERMINAL_PASS y=1000000 emeralds=17");
        }
    }
}
