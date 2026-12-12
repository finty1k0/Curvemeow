package io.fin1k0.curvemeow.mixin;

import io.fin1k0.curvemeow.client.EditorInput;

import net.minecraft.client.KeyboardHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class KeyboardMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void curvemeow$key(
            long window, int key, int scan, int action, int mods, CallbackInfo ci) {
        if (EditorInput.intercept(key, scan, action, mods)) ci.cancel();
    }
}
