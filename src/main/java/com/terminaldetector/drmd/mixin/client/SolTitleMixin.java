package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.screen.SolUpdateScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Make language and update controls accessible before opening a world. */
@Mixin(TitleScreen.class)
public abstract class SolTitleMixin extends Screen {
    protected SolTitleMixin(Text title) { super(title); }

    @Inject(method = "init", at = @At("RETURN"))
    private void drmd$updates(CallbackInfo ci) {
        addDrawableChild(ButtonWidget.builder(Text.translatable("menu.drmd.settings"),
                b -> client.setScreen(new SolUpdateScreen(this))).dimensions(width - 121, 6, 115, 20).build());
    }
}
