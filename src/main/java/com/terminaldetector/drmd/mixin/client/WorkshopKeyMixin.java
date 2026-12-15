package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.input.WorkshopPress;
import net.minecraft.client.option.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe the mapped key binding, including releases between game ticks. Never consume vanilla clicks. */
@Mixin(KeyBinding.class)
public abstract class WorkshopKeyMixin implements WorkshopPress.Binding {
    @Unique private final WorkshopPress drmd$workshop = new WorkshopPress();

    @Inject(method="onKeyPressed",at=@At("HEAD"))
    private static void drmd$rememberMapChord(net.minecraft.client.util.InputUtil.Key key, CallbackInfo ci) {
        com.terminaldetector.drmd.client.input.DescentKeybinds.rememberMapChord(key);
    }

    @Inject(method="setPressed", at=@At("HEAD"))
    private void drmd$trackPress(boolean pressed, CallbackInfo ci) {
        drmd$workshop.setPressed(pressed);
    }

    @Override public boolean drmd$takeWorkshopPress() {
        return drmd$workshop.take();
    }
}
