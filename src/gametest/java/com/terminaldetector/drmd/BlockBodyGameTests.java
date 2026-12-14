package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestPrefix("drmd.blockbodygametests")
public class BlockBodyGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void movementStopsAtSolidTerrain(TestContext ctx) {
        var world=ctx.getWorld();BlockPos p=ctx.getAbsolutePos(new BlockPos(2,3,2));
        world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState());
        world.setBlockState(p.east(2),Blocks.OBSIDIAN.getDefaultState());
        var body=BlockBodyEntity.assemble(world,p,p);
        body.physics().applyImpulse(new Vec3(20,0,0),new Vec3(0,0,0));
        body.tick(); body.tick();
        ctx.assertTrue(body.getX()>p.getX()+.6,"body advanced under impulse");
        ctx.assertTrue(body.getX()<=p.getX()+1.500001,"body did not tunnel through wall");
        ctx.assertTrue(body.physics().linearVelocity().lengthSquared()<1e-9,"inelastic contact stopped motion");
        ctx.assertTrue(world.getBlockState(p.east(2)).isOf(Blocks.OBSIDIAN),"collision preserved terrain");
        body.discard();ctx.complete();
    }
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void cubicPalettePreservesStatesBeyondVanillaHeight(TestContext ctx) {
        var volume=new com.terminaldetector.drmd.d6.D6Volume<net.minecraft.block.BlockState>(Blocks.AIR.getDefaultState());
        volume.set(-17,100000,-1,Blocks.IRON_BLOCK.getDefaultState());
        volume.set(16,-50000,15,Blocks.GLASS.getDefaultState());
        var decoded=com.terminaldetector.drmd.world.cubic.CubicBlockCodec.readVolume(
            com.terminaldetector.drmd.world.cubic.CubicBlockCodec.writeVolume(volume),2);
        ctx.assertTrue(decoded.get(-17,100000,-1).isOf(Blocks.IRON_BLOCK),"positive Y cube survived NBT");
        ctx.assertTrue(decoded.get(16,-50000,15).isOf(Blocks.GLASS),"negative Y cube survived NBT");
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void assembleSaveReloadDisassemble(TestContext ctx) {
        var world=ctx.getWorld();
        BlockPos p=ctx.getAbsolutePos(new BlockPos(2,3,2));
        world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState());
        world.setBlockState(p.east(),Blocks.GLASS.getDefaultState());
        var body=BlockBodyEntity.assemble(world,p,p.east());
        ctx.assertTrue(world.getBlockState(p).isAir() && world.getBlockState(p.east()).isAir(),"source blocks removed");
        ctx.assertTrue(Math.abs(body.physics().mass()-1.5)<1e-9,"iron and glass contribute 1 and 0.5 mass units");
        body.physics().applyImpulse(new Vec3(2,0,0),new Vec3(0,1,0));
        var tag=new NbtCompound();body.writeNbt(tag);body.discard();
        var restored=new BlockBodyEntity(ModEntities.BLOCK_BODY,world);restored.readNbt(tag);
        ctx.assertTrue(restored.cells().size()==2,"shape survived NBT");
        ctx.assertTrue(Math.abs(restored.physics().mass()-1.5)<1e-9,"material mass survived NBT");
        ctx.assertTrue(Math.abs(restored.physics().linearVelocity().x()-2.0/1.5)<1e-9,"velocity survived NBT");
        ctx.assertTrue(Math.abs(restored.physics().angularMomentum().z()+2)<1e-9,"spin survived NBT");
        restored.disassemble();
        ctx.assertTrue(world.getBlockState(p).isOf(Blocks.IRON_BLOCK),"iron restored at original position");
        ctx.assertTrue(world.getBlockState(p.east()).isOf(Blocks.GLASS),"glass restored at original position");
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void orbitalConstructionKeepsItsMarkerAndMotionAfterSaveAndLoad(TestContext ctx) {
        var world = ctx.getWorld();
        var gridOrigin = Vec3d.of(ctx.getAbsolutePos(new BlockPos(2, 3, 2)));
        var cells = List.of(new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.IRON_BLOCK.getDefaultState()),
                new BlockBodyEntity.Cell(BlockPos.ORIGIN.up(), Blocks.IRON_BLOCK.getDefaultState()));
        var velocity = new Vec3d(2, -1, 0);
        var spin = new Vec3d(0, .35, 0);
        var original = BlockBodyEntity.createOrbitalConstruction(world, cells, gridOrigin, velocity, spin);
        var restored = new BlockBodyEntity(ModEntities.BLOCK_BODY, world);
        try {
            ctx.assertTrue(original.isOrbitalConstruction() && !original.physicsGravity(),
                    "the authored body spawns marked and inertial");
            ctx.assertTrue(original.surfaceVelocityAt(gridOrigin).squaredDistanceTo(velocity) < 1e-12,
                    "the factory preserves the source frame's velocity at the grid origin");
            double previousX = original.getX();
            original.tick();
            ctx.assertTrue(original.getX() > previousX && original.physicsVelocity().x > 0,
                    "the normal entity tick advances the marked body");
            var saved = original.writeNbt(new NbtCompound());
            var thermal = new NbtCompound();
            thermal.putDouble("heat", .72);
            thermal.putDouble("wear", .43);
            saved.put("orbitalThermal", thermal);
            restored.readNbt(saved);
            ctx.assertTrue(restored.isOrbitalConstruction() && restored.getUuid().equals(original.getUuid())
                            && restored.getLocalBlock(BlockPos.ORIGIN.up()).isOf(Blocks.IRON_BLOCK),
                    "registration, identity and shape survive the normal entity codec");
            ctx.assertTrue(restored.physicsVelocity().squaredDistanceTo(original.physicsVelocity()) < 1e-12
                            && restored.physicsAngularVelocity().squaredDistanceTo(original.physicsAngularVelocity()) < 1e-12,
                    "loading preserves the linear and angular state");
            ctx.assertTrue(Math.abs(restored.reentryHeat() - .72) < 1e-6
                            && thermal.equals(restored.writeNbt(new NbtCompound()).getCompound("orbitalThermal")),
                    "the full thermal state persists separately from the quantized display value");
            saved.getCompound("body").remove("orbitalConstruction");
            restored.readNbt(saved);
            ctx.assertTrue(!restored.isOrbitalConstruction() && restored.reentryHeat() == 0,
                    "older bodies remain outside the orbital simulation");
        } finally {
            restored.discard();
            original.discard();
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void detachOrganicGeometryBesidePartialAndRigidBlocks(TestContext ctx) {
        var world = ctx.getWorld();
        var origin = ctx.getAbsolutePos(new BlockPos(2, 3, 2));
        var stone = Blocks.STONE.getDefaultState();
        var organic = OrganicMaterials.intact(stone);
        var rigid = OrganicMaterials.rigid(Blocks.GRANITE.getDefaultState());
        var slab = Blocks.OAK_SLAB.getDefaultState();
        var selection = Map.of(origin, organic, origin.east(), slab, origin.south(), rigid);
        selection.forEach(world::setBlockState);

        var original = new HybridMesh(HybridTerrain.snapshot(world, origin,
            new HybridTerrain.Data(stone, MicroGrid.FULL, true)));
        ctx.assertTrue(original.faces().stream().anyMatch(face -> face.direction() == Direction.EAST.getId()),
            "partial slab must leave the neighbouring organic face visible");

        var body = BlockBodyEntity.assembleSelection(world, selection);
        var organicCell = new BlockBodyEntity.Cell(BlockPos.ORIGIN, organic);
        var rigidCell = new BlockBodyEntity.Cell(BlockPos.ORIGIN.south(), rigid);
        try {
            ctx.assertTrue(body.surface(organicCell).faces().equals(original.faces()),
                "the detached mesh must match the terrain mesh for an unchanged neighbour layout");
            ctx.assertTrue(body.surface(rigidCell) == null, "engineered material retains full cube geometry");
            ctx.assertTrue(Math.abs(body.physics().mass() - 3) < 1e-9, "shape adaptation retains body mass");

            var restored = new BlockBodyEntity(ModEntities.BLOCK_BODY, world);
            try {
                restored.readNbt(body.writeNbt(new NbtCompound()));
                ctx.assertTrue(restored.getLocalBlock(organicCell.pos()).equals(organic)
                        && restored.getLocalBlock(rigidCell.pos()).equals(rigid),
                    "both explicit material palettes survive NBT");
                ctx.assertTrue(restored.surface(organicCell).faces().equals(original.faces()),
                    "load rebuilds the same faces");
            } finally {
                restored.discard();
            }
        } finally {
            body.discard();
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void rejectInventoryBeforeRemovingAnyBlocks(TestContext ctx) {
        var world=ctx.getWorld();BlockPos p=ctx.getAbsolutePos(new BlockPos(2,3,2));
        world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState());world.setBlockState(p.east(),Blocks.CHEST.getDefaultState());
        boolean rejected=false;
        try { BlockBodyEntity.assemble(world,p,p.east()); } catch(IllegalArgumentException expected) { rejected=true; }
        ctx.assertTrue(rejected,"container rejected");
        ctx.assertTrue(world.getBlockState(p).isOf(Blocks.IRON_BLOCK),"earlier cells preserved");
        ctx.assertTrue(world.getBlockEntity(p.east())!=null,"inventory block entity preserved");ctx.complete();
    }
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void obstructedLandingKeepsBodyIntact(TestContext ctx) {
        var world=ctx.getWorld();BlockPos p=ctx.getAbsolutePos(new BlockPos(2,3,2));
        world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState());
        var body=BlockBodyEntity.assemble(world,p,p);
        world.setBlockState(p,Blocks.OBSIDIAN.getDefaultState());
        boolean rejected=false;
        try {body.disassemble();}catch(IllegalArgumentException expected){rejected=true;}
        ctx.assertTrue(rejected && !body.isRemoved(),"body retained after obstructed landing");
        ctx.assertTrue(world.getBlockState(p).isOf(Blocks.OBSIDIAN),"terrain preserved");
        body.discard();ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 200)
    public void localGravityPullsBodyOntoWall(TestContext ctx) {
        var world=ctx.getWorld();BlockPos p=ctx.getAbsolutePos(new BlockPos(7,4,7));
        BlockPos wall=p.west(3);world.setBlockState(wall,Blocks.OBSIDIAN.getDefaultState());
        world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState());
        var body=BlockBodyEntity.assemble(world,p,p);body.setPhysicsGravity(true);
        UUID fieldId=new UUID(0x626f6479L,wall.asLong());
        com.terminaldetector.drmd.world.gravity.GravityFields.put(
            new com.terminaldetector.drmd.world.gravity.GravityFields.Field(fieldId,world.getRegistryKey(),wall,
                new Vec3d(-1,0,0),8,1f,com.terminaldetector.drmd.world.gravity.FieldShape.SPHERE,"wall test",true));
        double oldX=body.getX();
        try {
            for(int i=0;i<100;i++)body.tick();
            ctx.assertTrue(body.getX()<oldX-1,"local gravity moved body sideways");
            ctx.assertTrue(body.getX()>=wall.getX()+1.49,"body settled on wall face without tunnelling");
            ctx.assertTrue(Math.abs(body.physics().linearVelocity().x())<.05,"wall contact cancelled inward velocity");
        } finally {
            com.terminaldetector.drmd.world.gravity.GravityFields.remove(fieldId);body.discard();
        }
        ctx.complete();
    }
}
