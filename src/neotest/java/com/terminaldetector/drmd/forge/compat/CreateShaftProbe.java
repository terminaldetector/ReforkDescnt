package com.terminaldetector.drmd.forge.compat;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingSystem;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;

/** Disposable NeoForge 21.1.219 server with Create 6.0.10, empty superflat world.
 * Compile via neoforge.compile_mod(work, shaft_probe=True). Place the Mojmap
 * classes and Neo resources directly in testmods/org/test/drmd/1/drmd-1.jar/
 * and pass --fml.mavenRoots testmods --fml.mods org.test:drmd:1. The standard
 * mods folder ignores unpacked class directories.
 *
 * Start with -Ddrmd.testCreateShaft=true. After CREATE_SHAFT_PASS save and stop.
 * Restart the same world with -Ddrmd.testCreateShaft=reload and require
 * CREATE_SHAFT_RELOAD_PASS. The fixture occupies column 0,0 and leaves the
 * mechanism there for inspection. A missing marker is a failed test. */
@EventBusSubscriber(modid=DescentMod.MOD_ID)
public final class CreateShaftProbe {
    private static final BlockPos SHIFT = new BlockPos(5,172,4);
    private static final BlockPos CLUTCH = SHIFT.south(4);
    private static final BlockPos BOX = SHIFT.south(8);
    private static final BlockPos CELL = BlockPos.ORIGIN.east();
    private static final CellSnapshot CUT = new CellSnapshot(
            MicroGrid.build((x,y,z) -> x==0 || x==3 || y==0 || y==3),18,45);
    private static final String MODE = System.getProperty("drmd.testCreateShaft","");
    private static int age;
    private static double initial;
    private static boolean done;
    private static BlockBodyEntity base, rotor;

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (done || !(MODE.equals("true") || MODE.equals("reload"))) return;
        var world = event.getServer().getOverworld();
        try {
            if (++age == 1) world.setChunkForced(0,0,true);
            if (age == 40) {
                check(world.shouldTickEntity(SHIFT),"test column not ticking");
                if (MODE.equals("reload")) {
                    var links = BodyJointRegistry.get(world).links();
                    check(links.size()==1,"expected exactly one saved joint");
                    base = BodySpatialIndex.find(world,links.getFirst().a().body()).orElseThrow();
                    rotor = BodySpatialIndex.find(world,links.getFirst().b().body()).orElseThrow();
                    check(BodySpatialIndex.loaded(world).size()==2,"duplicate or missing bodies");
                    double input = read(world,SHIFT.west());
                    check(input!=0 && read(world,SHIFT)==-input && read(world,CLUTCH)==0,"reload face state");
                    joint(-input);
                    world.setBlockState(SHIFT.west(),Blocks.AIR.getDefaultState());
                    return;
                }
                for (var p : BlockPos.iterate(SHIFT.west(),BOX.east(4).up()))
                    check(world.getBlockState(p).isAir(),"requires an empty test area");
                for (var p : List.of(SHIFT,CLUTCH,BOX))
                    world.setBlockState(p.west(),block("creative_motor").with(Properties.FACING,Direction.EAST));
                world.setBlockState(SHIFT,block("gearshift").with(Properties.AXIS,Direction.Axis.X));
                world.setBlockState(CLUTCH,block("clutch").with(Properties.AXIS,Direction.Axis.X));
                world.setBlockState(BOX,block("gearbox").with(Properties.AXIS,Direction.Axis.Y));
            }
            if (MODE.equals("reload")) {
                if (age == 65) {
                    joint(0);
                    done = true;
                    DescentMod.LOGGER.info("CREATE_SHAFT_RELOAD_PASS singleJoint=true stoppedAfterLoss=true");
                }
                return;
            }
            if (age == 65) {
                initial=read(world,SHIFT.west());
                check(Double.isFinite(initial) && initial!=0 && read(world,SHIFT)==initial && read(world,CLUTCH)==initial,
                        "initial drive "+initial+" shift="+read(world,SHIFT)+" clutch="+read(world,CLUTCH));
                check(read(world,BOX)==-initial && CreateIntegration.shaftRpm(world,BOX,Direction.NORTH)==initial
                        && Double.isNaN(CreateIntegration.shaftRpm(world,BOX,Direction.UP)),"gearbox port directions");
                var drive = ModWorldBlocks.ROTARY_DRIVE;
                var socket = (BooleanProperty)drive.getStateManager().getProperty("shaft_input");
                var bearing = ModWorldBlocks.MECHANICAL_BEARING.getDefaultState();
                base = body(world,SHIFT.east(),drive.getDefaultState().with(socket,true)
                        .with(Properties.FACING,Direction.EAST),bearing.with(Properties.FACING,Direction.EAST),null);
                rotor = body(world,SHIFT.east(3),bearing.with(Properties.FACING,Direction.WEST),
                        Blocks.BRICKS.getDefaultState(),CUT);
                check(MechanicalBearingSystem.connect(world,base,CELL,rotor,BlockPos.ORIGIN),"assembly");
                joint(initial);
            }
            if (age == 95) {
                joint(initial);
                check(Math.abs(rotor.rotation().x())>1e-5,"rotor did not turn");
                world.setBlockState(SHIFT.up(),Blocks.REDSTONE_BLOCK.getDefaultState());
                world.setBlockState(CLUTCH.up(),Blocks.REDSTONE_BLOCK.getDefaultState());
            }
            if (age == 125) {
                check(read(world,CLUTCH)==0 && read(world,SHIFT)==-initial,"redstone cut and reversal");
                joint(-initial);
                world.setBlockState(SHIFT.west(),Blocks.AIR.getDefaultState());
            }
            if (age == 150) {
                joint(0);
                world.setBlockState(SHIFT.west(),block("creative_motor").with(Properties.FACING,Direction.EAST));
            }
            if (age == 180) {
                joint(-initial);
                done = true;
                DescentMod.LOGGER.info("CREATE_SHAFT_PASS rpm={} reverse=true clutch=true gearbox=true reconnected=true",initial);
            }
        } catch (RuntimeException | AssertionError failure) {
            done = true;
            DescentMod.LOGGER.error("CREATE_SHAFT_FAIL tick="+age,failure);
        }
    }

    private static BlockBodyEntity body(ServerWorld world,BlockPos p,BlockState first,BlockState last,CellSnapshot cut) {
        var body = BlockBodyEntity.createLocal(world,List.of(new BlockBodyEntity.Cell(BlockPos.ORIGIN,first),
                new BlockBodyEntity.Cell(CELL,last,cut)),Vec3d.of(p),Quat.IDENTITY,Vec3d.ZERO,Vec3d.ZERO);
        body.setPhysicsGravity(false);
        return body;
    }

    private static void joint(double rpm) {
        var links = BodyJointRegistry.get((ServerWorld)base.getWorld()).forBody(base.getUuid());
        check(links.size()==1 && links.getFirst().b().body().equals(rotor.getUuid()),"lost joint");
        var link = links.getFirst();
        double target = Math.clamp(rpm*Math.PI/720,-.6,.6);
        check(Math.abs(link.speed()-target)<1e-6 && link.motorForce()==40,
                "unexpected joint speed "+link.speed()+" expected "+target);
        check(CUT.equals(rotor.localCut(CELL)),"cut changed");
    }

    private static BlockState block(String id) {
        return Registries.BLOCK.get(Identifier.of("create",id)).getDefaultState();
    }

    private static double read(ServerWorld world,BlockPos p) {
        return CreateIntegration.shaftRpm(world,p,Direction.EAST);
    }

    private static void check(boolean pass,String message) {
        if (!pass) throw new AssertionError(message);
    }
}
