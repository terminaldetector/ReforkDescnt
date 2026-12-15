package com.terminaldetector.drmd.gate.mixin;

import com.terminaldetector.drmd.gate.NativeViewmodelCheck;
import com.terminaldetector.drmd.gate.NativeWeaponPresentationCheck;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

import java.util.ArrayList;
import java.util.List;

/** Test profile only. Read the actual submitted quad before the pilot lens is restored. */
@Mixin(targets = "com.terminaldetector.drmd.client.render.SolSideMounts")
public class SolFairingProbe {
    @Unique private final List<Vector3f> drmd$quad = new ArrayList<>(4);

    @ModifyArgs(method = "v", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/BufferBuilder;vertex(FFF)Lnet/minecraft/client/render/VertexConsumer;"))
    private void drmd$observe(Args args, float x, float y, float z, int rgb) {
        if (!NativeViewmodelCheck.ENABLED && !NativeWeaponPresentationCheck.ENABLED) return;
        drmd$quad.add(new Vector3f((float)args.get(0), (float)args.get(1), (float)args.get(2)));
        if (drmd$quad.size() == 4) {
            if (NativeViewmodelCheck.ENABLED) NativeViewmodelCheck.fairing(drmd$quad, rgb);
            if (NativeWeaponPresentationCheck.ENABLED) NativeWeaponPresentationCheck.fairing(drmd$quad);
            drmd$quad.clear();
        }
    }
}
