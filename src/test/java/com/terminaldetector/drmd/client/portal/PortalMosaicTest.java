package com.terminaldetector.drmd.client.portal;

import net.minecraft.util.math.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PortalMosaicTest {
    private static MirrorScanner.PortalFace tile(int x,int y,int destinationOffset) {
        var source=new BlockPos(x,y,2);
        return new MirrorScanner.PortalFace(source,Direction.NORTH,new Vec3d(x+.5,y+.5,2),
            new Vec3d(0,0,-1),1,new Vec3d(x+.5+destinationOffset,y+.5,5001),new Vec3d(0,0,1),true);
    }

    @Test void distantTilesSharingATransformDoNotFillHolesOrConsumeMultiplePasses() {
        var a=tile(16,0,30);var b=tile(17,0,30);var c=tile(16,1,30);
        var views=PortalMosaic.collect(List.of(a,b,c,tile(17,1,3000)));
        assertEquals(2,views.size());
        assertEquals(3,views.getFirst().masks().size());
        assertEquals(c,views.getFirst().nearest(new Vec3d(16.5,1.4,0)));
        for(var corners:views.getFirst().masks()) {
            assertEquals(4,corners.length);
            assertEquals(1,corners[0].minus(corners[1]).lengthSquared(),1e-9);
            assertEquals(1,corners[1].minus(corners[2]).lengthSquared(),1e-9);
        }
    }
}
