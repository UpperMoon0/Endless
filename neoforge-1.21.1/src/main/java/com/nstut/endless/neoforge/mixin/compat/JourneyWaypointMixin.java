package com.nstut.endless.neoforge.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nstut.endless.heights.EndlessHeights;
import com.nstut.endless.heights.EndlessLogicalHeights;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Use the negotiated range only for readiness. Keep JourneyMap's dimension
 * check and leave the teleport command and server permissions untouched.
 */
@Pseudo
@Mixin(targets = "journeymap.client.waypoint.ClientWaypointImpl", remap = false)
public abstract class JourneyWaypointMixin {
    @ModifyExpressionValue(method = "isTeleportReady()Z", require = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;getMinBuildHeight()I"))
    private int endless$floor(int floor) {
        return EndlessLogicalHeights.isActive() ? EndlessHeights.getMinBuildHeight() : floor;
    }

    @ModifyExpressionValue(method = "isTeleportReady()Z", require = 1, at = @At(value = "INVOKE",
        target = "Ljourneymap/client/waypoint/ClientWaypointImpl;getY()I"))
    private int endless$checkCeiling(int y) {
        return EndlessLogicalHeights.isActive() && y >= EndlessHeights.getMaxBuildHeight()
            ? Integer.MIN_VALUE : y;
    }
}
