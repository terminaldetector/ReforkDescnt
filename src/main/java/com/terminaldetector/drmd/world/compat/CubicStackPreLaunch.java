package com.terminaldetector.drmd.world.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** The Cubic package must select the fork before BCC's DH mixins load. */
public final class CubicStackPreLaunch implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        var loader = FabricLoader.getInstance();
        var bundle = loader.getModContainer("drmd").orElseThrow().getMetadata();
        String required = bundle.getCustomValue("drmd:cubic_dh").getAsString();
        String selected = loader.getModContainer("distanthorizons")
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("missing");
        // Fabric's version predicate permits an upstream build with the same numeric version.
        if (!required.equals(selected)) {
            throw new IllegalStateException("Ungravity Cubic Stack requires its bundled Distant Horizons "
                    + required + " (selected " + selected + "). Remove the separate Distant Horizons JAR from mods.");
        }
    }
}
