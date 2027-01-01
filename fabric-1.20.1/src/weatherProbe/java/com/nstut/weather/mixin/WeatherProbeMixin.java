package com.nstut.weather.mixin;

import com.nstut.endless.testing.LiveWeatherClient;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class WeatherProbeMixin {
    @Inject(method = "renderSnowAndRain", require = 1, at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/vertex/Tesselator;end()V"))
    private void weatherProbe$draw(CallbackInfo ci) {
        LiveWeatherClient.observe(false);
    }

    @Inject(method = "tickRain", require = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;playLocalSound(Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V"))
    private void weatherProbe$sound(CallbackInfo ci) {
        LiveWeatherClient.observe(true);
    }
}
