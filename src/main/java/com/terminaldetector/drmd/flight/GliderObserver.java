package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import net.minecraft.item.ItemStack;

/** A render view only. No cargo, item components or player input are exposed to observers. */
public interface GliderObserver {
    void drmd$publishGlider(DescentPlayerData pilot);
    boolean drmd$showsGlider();
    Quat drmd$gliderFrame(float tickDelta);
    ItemStack drmd$module(int index);
}
