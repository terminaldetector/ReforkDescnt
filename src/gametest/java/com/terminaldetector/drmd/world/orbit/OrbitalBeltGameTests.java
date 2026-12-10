package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.mechanism.BodyMountedWeapons;
import com.terminaldetector.drmd.world.contraption.mechanism.MountedWeaponEmitter;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

public final class OrbitalBeltGameTests implements FabricGameTest {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "orbital-belt")
    public void onlyTheIntactDockHasAWorkingPhysicalLaser(TestContext ctx) {
        var world = ctx.getWorld();
        var origin = Vec3d.ofCenter(ctx.getAbsolutePos(new BlockPos(4, 18, 4)));
        var layouts = new HashSet<Set<BlockPos>>();
        for (var sector : OrbitalBeltSector.values()) {
            var cells = sector.boardingModule();
            ctx.assertTrue(layouts.add(cells.stream().map(BlockBodyEntity.Cell::pos).collect(Collectors.toSet())),
                    "every boarding site has its own hull silhouette");
            for (var cell : cells) {
                double far = Vec3d.ofCenter(cell.pos()).length() + Math.sqrt(3) / 2;
                ctx.assertTrue(far + 1.5 < OrbitalBeltSector.ADMISSION_REACH, "admission includes the rotated hull and its motion halo");
            }
            var body = BlockBodyEntity.createLocal(world, cells, origin, Quat.IDENTITY, new Vec3d(0, 0, 1),
                    Vec3d.ZERO, sector.initial(world.getSeed()).id());
            try {
                var laser = new BlockPos(0, 1, 5);
                if (sector == OrbitalBeltSector.LASER_DOCK) {
                    ctx.assertTrue(body.getLocalBlock(new BlockPos(0, 1, 0)).isOf(ModWorldBlocks.SHIP_CONTROL_CORE), "real ship core");
                    ctx.assertTrue(body.cells().stream().filter(c -> c.state().isOf(ModWorldBlocks.SHIP_THRUSTER)).count() == 4, "four fitted pods");
                    ctx.assertTrue(BodyMountedWeapons.locallyControlled(body, laser), "the installed lever actuates this laser");
                    var shot = MountedWeaponEmitter.emit(body, body, laser);
                    ctx.assertTrue(shot != null && shot.getOwnerEntity() == body, "the intact boarding deck fires its actual mounted gun");
                    shot.discard();
                    ctx.assertTrue(body.setLocalBlock(laser.up(), Blocks.AIR.getDefaultState()), "crew can disconnect the switch");
                    ctx.assertTrue(body.setLocalBlock(laser, Blocks.AIR.getDefaultState()), "boarding crew can dismantle the gun");
                    ctx.assertTrue(MountedWeaponEmitter.emit(body, body, laser) == null, "removed laser stops firing");
                } else {
                    ctx.assertTrue(body.cells().stream().noneMatch(c -> c.state().isOf(ModWorldBlocks.SHIP_CONTROL_CORE)
                            || BodyMountedWeapons.isWeapon(c.state())), "derelicts have neither working core nor weapon");
                }
            } finally {
                body.discard();
            }
        }
        ctx.complete();
    }
}
