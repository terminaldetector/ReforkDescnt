package com.terminaldetector.drmd;
import com.terminaldetector.drmd.world.level.WorldLevels;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import com.terminaldetector.drmd.world.geometry.*;
import com.terminaldetector.drmd.world.micro.*;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.*;
import net.minecraft.fluid.*;
import net.minecraft.state.property.Properties;
import net.minecraft.test.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import java.util.List;
@GameTestPrefix("drmd.hybridwatergametests")
public class HybridWaterGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="hybrid-shoreline")
    public void fillingAndDrainingTheBankUpdatesBothShapeAndSurface(TestContext ctx) {
        var world=ctx.getWorld();
        var at=ctx.getAbsolutePos(new BlockPos(3,4,3));
        for (var p:BlockPos.iterate(at.add(-1,-1,-1),at.add(1,1,1)))
            world.setBlockState(p,Blocks.AIR.getDefaultState(),2);
        var rock=Blocks.STONE.getDefaultState();
        world.setBlockState(at,rock,2);
        var data=new HybridTerrain.Data(rock,MicroGrid.FULL,true);
        var dry=NaturalGeometry.shape(rock,world,at).getBoundingBox();
        ctx.assertTrue(dry.maxX<1,"dry rock has a curved edge");
        world.setBlockState(at.east(),Blocks.WATER.getDefaultState(),2);
        var wet=NaturalGeometry.shape(rock,world,at).getBoundingBox();
        var mesh=new HybridMesh(HybridTerrain.snapshot(world,at,data));
        ctx.assertTrue(wet.maxX==1 && mesh.vertex(4,2,2).x()==1 && wet.minX==dry.minX,
                "only the wet side reaches the liquid plane");
        world.setBlockState(at.east(),Blocks.AIR.getDefaultState(),2);
        var drained=NaturalGeometry.shape(rock,world,at).getBoundingBox();
        ctx.assertTrue(drained.equals(dry) && new HybridMesh(HybridTerrain.snapshot(world,at,data))
                .vertex(4,2,2).x()<1,"draining restores the original bank");
        ctx.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="lava-heat-contact")
    public void lavaQuenchesNormallyAndOnlyVaporizesItsContactStreamInUngravity(TestContext ctx) {
        var world = ctx.getWorld();
        var hot = ctx.getAbsolutePos(new BlockPos(2,4,2));
        var stream = hot.east();
        var farStream = stream.east();
        var sourceContact = ctx.getAbsolutePos(new BlockPos(2,4,5));
        var slabContact = ctx.getAbsolutePos(new BlockPos(5,4,5));
        var flowingWater = Blocks.WATER.getDefaultState().with(FluidBlock.LEVEL, 3);
        var wetSlab = Blocks.STONE_SLAB.getDefaultState().with(Properties.WATERLOGGED, true);
        world.setBlockState(stream, flowingWater);
        world.setBlockState(farStream, flowingWater);
        world.setBlockState(sourceContact.east(), Blocks.WATER.getDefaultState());
        world.setBlockState(slabContact.east(), wetSlab);

        // Real FluidBlock.onBlockAdded callbacks own these three reactions.
        world.setBlockState(hot, Blocks.LAVA.getDefaultState());
        world.setBlockState(sourceContact, Blocks.LAVA.getDefaultState());
        world.setBlockState(slabContact, Blocks.LAVA.getDefaultState().with(FluidBlock.LEVEL, 3));

        ctx.assertTrue(world.getBlockState(hot).isOf(Blocks.OBSIDIAN)
                && world.getBlockState(sourceContact).isOf(Blocks.OBSIDIAN)
                && world.getBlockState(slabContact).isOf(Blocks.COBBLESTONE), "actual vanilla cooling products are retained");
        ctx.assertTrue(world.getBlockState(sourceContact.east()).isOf(Blocks.WATER)
                && world.getFluidState(sourceContact.east()).isStill(), "still source water is retained");
        ctx.assertTrue(world.getBlockState(slabContact.east()).equals(wetSlab), "waterlogged carrier is untouched");
        ctx.assertTrue(world.getBlockState(farStream).equals(flowingWater), "only the contacting fluid cell can evaporate");

        boolean advanced = WorldLevels.isAdvancedColumn(world);
        var contact = Vec3d.ofCenter(stream);
        boolean steam = SmokeSystem.visible(world, contact).stream().anyMatch(cloud -> cloud.position().equals(contact));
        ctx.assertTrue(advanced ? world.getBlockState(stream).isAir() && steam
                : world.getBlockState(stream).equals(flowingWater) && !steam,
                "Ungravity evaporates the contact stream and ordinary worlds keep vanilla flow");
        System.out.println("LAVA_HEAT_CONTACT advanced="+advanced+" steam="+steam);
        ctx.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,tickLimit=300)
    public void normalWaterFlowsThroughTheCutAndDecaysWithoutDestroyingItsRetainedSolid(TestContext ctx){
        var w=ctx.getWorld();var p=ctx.getAbsolutePos(new BlockPos(3,4,2));
        for(int z=-2;z<=4;z++)for(int x=-1;x<=1;x++){
            w.setBlockState(p.add(x,-1,z),Blocks.IRON_BLOCK.getDefaultState());
            w.setBlockState(p.add(x,0,z),x==0?Blocks.AIR.getDefaultState():Blocks.GLASS.getDefaultState());
            w.setBlockState(p.add(x,1,z),Blocks.AIR.getDefaultState());
        }
        w.setBlockState(p.north(2),Blocks.GLASS.getDefaultState());w.setBlockState(p.south(4),Blocks.GLASS.getDefaultState());
        long mask=MicroGrid.build((x,y,z)->y==0);
        for(var at:List.of(p,p.south())){w.setBlockState(at,Blocks.IRON_BLOCK.getDefaultState());ctx.assertTrue(CarvedBlock.replace(w,at,Blocks.IRON_BLOCK.getDefaultState(),mask)!=null,"real retained floor carve");}
        w.setBlockState(p.north(),Blocks.WATER.getDefaultState());
        ctx.runAtTick(100,()->{
            for(var at:List.of(p,p.south())){
                ctx.assertTrue(w.getBlockEntity(at)instanceof CarvedBlockEntity c&&c.mask()==mask&&c.source().isOf(Blocks.IRON_BLOCK),"normal flow preserves material/BE/mask");
                ctx.assertTrue(w.getBlockState(at).get(Properties.WATERLOGGED)&&!w.getFluidState(at).isStill(),"incoming stream retains actual flowing level, not an invented source");
            }
            ctx.assertTrue(w.getFluidState(p.south(2)).isIn(net.minecraft.registry.tag.FluidTags.WATER),"real vanilla flow exits the shaped passage");
            w.setBlockState(p.north(),Blocks.AIR.getDefaultState());
        });
        ctx.runAtTick(250,()->{
            for(var at:List.of(p,p.south()))ctx.assertTrue(w.getBlockEntity(at)instanceof CarvedBlockEntity c&&c.mask()==mask&&w.getFluidState(at).isEmpty(),"normal native fluid decay clears water and retains carved solid");
            ctx.complete();
        });
    }
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void RealWaterNeverPinsAnAnalyticBoreIntoANewFlatWall(TestContext ctx){
        var w=ctx.getWorld();var p=ctx.getAbsolutePos(new BlockPos(3,4,3));
        for(var q:BlockPos.iterate(p.add(-1,-1,-1),p.add(1,1,1)))w.setBlockState(q,Blocks.AIR.getDefaultState());
        w.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState());var bore=new ThermalBore(.5,-1,.5,.5,2,.5,.5);
        var be=CarvedBlock.replace(w,p,Blocks.IRON_BLOCK.getDefaultState(),bore.mask());ctx.assertTrue(be!=null,"nonempty actual cut");be.setThermal(new ThermalDrillCell(0,0,0,0,List.of(bore)));
        var a=HybridTerrain.snapshot(w,p,be.getRenderData());var meshA=new HybridMesh(a);var collision=w.getBlockState(p).getCollisionShape(w,p);
        w.setBlockState(p.east(),Blocks.WATER.getDefaultState());var b=HybridTerrain.snapshot(w,p,be.getRenderData());var meshB=new HybridMesh(b);
        ctx.assertTrue(a.at(1,0,0).equals(HybridMesh.Block.AIR) && b.at(1,0,0).equals(HybridMesh.Block.FLUID),
                "fluid is distinct from air but has neither solid volume nor a smoothing anchor");
        for(int y=0;y<=4;y++)for(int z=0;z<=4;z++)for(int x=0;x<=4;x++)ctx.assertTrue(meshA.vertex(x,y,z).equals(meshB.vertex(x,y,z)),"water preserves exact rendered bore at every shared vertex");
        ctx.assertTrue(collision.getBoundingBoxes().equals(w.getBlockState(p).getCollisionShape(w,p).getBoundingBoxes()),"normal collision and visible bore stay coherent");
        ctx.complete();
    }
}
