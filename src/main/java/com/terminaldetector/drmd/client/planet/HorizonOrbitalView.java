package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.WorldAccess;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.BlockPos;
import java.util.HashMap;

/** Render-thread checks for completed sections. No tickets, loads or block scans. */
public final class HorizonOrbitalView {
    private HorizonOrbitalView() {}
    public static float[] sample(MinecraftClient client,PlanetSurfaceMesh mesh,Vec3d eye) {
        if(client.world==null)return new float[HorizonOrbitalHandoff.MAX_MASKS];
        if (mesh.orbitalKeys.isEmpty()) return new float[HorizonOrbitalHandoff.MAX_MASKS];
        int radius = Math.max(1, client.options.getClampedViewDistance());
        int x = (int)Math.floor(eye.x / 16), y = (int)Math.floor(eye.y / 16), z = (int)Math.floor(eye.z / 16);
        var probe = new BlockPos.Mutable();
        var access=WorldAccess.of(client.world);
        var loaded=new HashMap<HorizonOrbitalHandoff.Cube,Boolean>();
        return HorizonOrbitalHandoff.mask(mesh.orbitalKeys,PlanetClientState.INSTANCE.landmarksSnapshot(),
            eye.x,eye.y,eye.z,radius,
            cube -> loaded.computeIfAbsent(cube, c -> {
                // BuiltChunkStorage wraps X/Z onto a finite grid. Outside the
                // current grid a ready slot can belong to an entirely different column.
                if (Math.abs(c.x()-x)>radius || Math.abs(c.z()-z)>radius || Math.abs(c.y()-y)>radius)
                    return false;
                probe.set(c.x()*16+8, c.y()*16+8, c.z()*16+8);
                return access.isVolumeAvailable(new D6ChunkPos(c.x(), c.y(), c.z()))
                        && client.worldRenderer.isRenderingReady(probe);
            }));
    }
}
