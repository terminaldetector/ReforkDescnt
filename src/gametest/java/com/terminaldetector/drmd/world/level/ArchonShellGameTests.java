package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.physics.PhysicsProfile;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.event.WorldEventState;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Optional;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;

@GameTestPrefix("drmd.archonshellgametests")
public final class ArchonShellGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "archon-shell-spall")
    public void currentLunarStoneBecomesOneEditableBodyWithARealImpact(TestContext c) {
        var world = c.getWorld();
        var profile = PhysicsProfileState.get(world);
        var before = profile.profile();
        var face = c.getAbsolutePos(new BlockPos(4, 32, 4));
        var site = new ArchonShellFragments.Site(Direction.DOWN, face, 3);
        c.assertTrue(world.isAir(site.at(-3, 0, 0)), "escape face must be above the vanilla GameTest barrier roof");
        var source = new ArrayList<BlockPos>();
        var formation = new ArrayList<BlockPos>();
        for (int d = 0; d <= 3; d++) for (int u = -3; u <= 3; u++) for (int v = -3; v <= 3; v++) {
            var at = site.at(d, u, v);
            world.setBlockState(at, (d == 2 ? Blocks.BASALT : Blocks.TUFF).getDefaultState());
            formation.add(at);
            if (Math.abs(u) + Math.abs(v) <= (d < 2 ? 3 : 2)) source.add(at);
        }
        BlockBodyEntity body = null;
        var plate = face.down(2);
        var identity = ArchonShellFragments.identity(world.getSeed(), "shell/0");
        var moon = ArchonShellFragments.identity(world.getSeed(), "source");
        try {
            profile.set(PhysicsProfile.EXPANDED);
            c.assertTrue(ArchonShellFragments.detach(world, site, 0), "resident physical shell is consumed");
            c.assertTrue(world.getEntity(identity) instanceof BlockBodyEntity, "stable lunar body spawned");
            body = (BlockBodyEntity)world.getEntity(identity);
            c.assertTrue(body.cells().size() == source.size() && source.stream().allMatch(world::isAir),
                    "all and only the authored stone moved out of the donor world");
            c.assertTrue(body.orbitalConstructionId().equals(moon) && body.physicsVelocity().y < -15
                    && body.physicsAngularVelocity().length() > .01, "lunar provenance, velocity and spin on first tick");
            var sample = body.cells().stream().filter(cell -> cell.state().isOf(Blocks.BASALT)).findFirst().orElseThrow();
            c.assertTrue(body.setLocalBlock(sample.pos(), Blocks.STONE.getDefaultState()), "fracture remains editable");
            var saved = body.writeNbt(new NbtCompound());
            var reloaded = new BlockBodyEntity(ModEntities.BLOCK_BODY, world);
            reloaded.readNbt(saved);
            c.assertTrue(reloaded.getUuid().equals(identity) && reloaded.orbitalConstructionId().equals(moon)
                    && reloaded.getLocalBlock(sample.pos()).isOf(Blocks.STONE) && saved.getBoolean("naturalOrbitalDebris"),
                    "restored identity, edited rock and autonomous provenance");
            double originalY = body.getY();
            body.tick();
            c.assertTrue(body.getY() < originalY - .3 && !world.isAir(site.at(0, 3, 3)),
                    "the slab slides out of the solid donor rock under its own momentum");
            world.setBlockState(plate, Blocks.STONE.getDefaultState());
            body.tick();
            c.assertTrue(world.getBlockEntity(plate) instanceof CarvedBlockEntity
                    && WorldEventState.get(world).recentImpacts().stream().anyMatch(hit -> hit.body().equals(identity)
                            && hit.construction().equals(moon) && hit.changed().contains(plate)),
                    "natural incoming rock leaves an attributed material edit without a player pilot");
            body.discard();
            c.assertTrue(ArchonShellFragments.detach(world, site, 0) && world.getEntity(identity) == null,
                    "an absent old body cannot start a second extraction from its empty source");
        } finally {
            if (body != null) body.discard();
            profile.set(before);
            for (var pos : formation) world.setBlockState(pos, Blocks.AIR.getDefaultState());
            world.setBlockState(plate, Blocks.AIR.getDefaultState());
        }
        c.complete();
    }
    private static double density(ContinuumTerrain terrain,int x,int y,int z) {
        return terrain.sample(new DensityFunction.UnblendedNoisePos(x,y,z));
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void nativeRouterBoundsBothVolumesAndKeepsLegacyGeneratorSeparate(TestContext c) {
        var flat=DensityFunctionTypes.constant(.5);
        var legacy=new ContinuumTerrain(flat,flat,flat,flat,Optional.of(flat),true);
        for(var scale:PlanetScale.values()) {
            var terrain=new ContinuumTerrain(flat,flat,flat,flat,Optional.of(flat),true,Optional.of(scale));
            int r=scale.earthRadius(), cy=scale.earthCenterY();
            c.assertTrue(density(terrain,8,64,8)>0,scale.id()+" density(terrain,8,64,8)>0");
            c.assertTrue(density(terrain,r-100,cy,0)>0,scale.id()+" density(terrain,r-100,cy,0)>0");
            c.assertTrue(density(terrain,r+100,cy,0)<0,scale.id()+" density(terrain,r+100,cy,0)<0");
            c.assertTrue(density(terrain,0,cy-r-56,0)<0,scale.id()+" density(terrain,0,cy-r-56,0)<0");
            c.assertTrue(density(terrain,256,PlanetGeology.hubY(scale,5),0)<0,scale.id()+" density(terrain,256,PlanetGeology.hubY(scale,5),0)<0");
            int corner=scale.moonEdge()/2-100;
            c.assertTrue(density(terrain,ArchonMoon.CENTER_X+corner,scale.moonCenterY()+corner,corner)>0,scale.id()+" density(terrain,ArchonMoon.CENTER_X+corner,scale.moonCenterY()+corner,corner)>0");
            c.assertTrue(density(terrain,ArchonMoon.CENTER_X,scale.moonTopY(),0)<0,scale.id()+" density(terrain,ArchonMoon.CENTER_X,scale.moonTopY(),0)<0");
            var transfer=LunarTransferRoute.of(scale);
            for(int i=0;i<LunarTransferRoute.STATIONS;i++) {
                var bench=transfer.repairDeck(i).north(4);
                int bx=bench.getX(),by=bench.getY(),bz=bench.getZ();
                c.assertTrue(density(terrain,bx,by,bz)>0 && (i==3 || density(legacy,bx,by,bz)<0),
                        scale.id()+" only scaled profiles reserve orbital workstations");
                c.assertTrue(PlanetMaterial.babelBlock(transfer.cell(bx,by,bz)).isOf(Blocks.CRAFTING_TABLE),
                        scale.id()+" functional workbench");
                c.assertTrue(density(terrain,ArchonMoon.CENTER_X,by,0)<0,
                        scale.id()+" corridor clear at "+by);
            }
            for(int h=10064;h<scale.moonTopY();h+=8)
                c.assertTrue(density(terrain,ArchonMoon.CENTER_X,h,0)<0,scale.id()+" density(terrain,ArchonMoon.CENTER_X,h,0)<0");
            c.assertTrue(density(legacy,r+100,cy,0)>0,scale.id()+" density(legacy,r+100,cy,0)>0");
        }
        c.complete();
    }
}
