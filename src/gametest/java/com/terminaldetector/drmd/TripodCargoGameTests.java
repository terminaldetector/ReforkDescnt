package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.world.mega.SkyUfoEntity;
import com.terminaldetector.drmd.world.mega.TripodCargo;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class TripodCargoGameTests {
    // GameTestServer advances ticks faster than world generation on a cold fixture.
    // Charge asynchronous chunk admission separately; the original cargo deadline is unchanged.
    private static final int LOAD_TICKS = 1200, CARGO_TICKS = 220;
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="tripod-cargo",tickLimit=LOAD_TICKS+CARGO_TICKS)
    public void externalClampDefersBlockedExitAndDropsOneLivingMachine(TestContext c) {
        checkRelease(c, c.getAbsolutePos(new BlockPos(605000,148,65000)), false);
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="tripod-cargo-far",tickLimit=LOAD_TICKS+CARGO_TICKS)
    public void farClampCrossesSectionDuringRelease(TestContext c) {
        checkRelease(c, new BlockPos(4939215,88,13507835), true);
    }

    private static void checkRelease(TestContext c, BlockPos at, boolean requireCrossing) {
        var world=c.getWorld();
        var runway = new net.minecraft.util.math.Box(at).expand(5, 24, 5);
        if (requireCrossing)
            c.assertTrue(!TripodCargo.releaseVolumeReady(world,runway), "unloaded release footprint accepted");
        // Generate the isolated regression pad only in the test harness. The carrier never requests terrain.
        var chunks=requireCrossing ? new AiFixtureChunks(world,at,1) : AiFixtureChunks.request(world,at,1);
        c.runAtEveryTick(new Runnable() {
            SkyUfoEntity ship;
            TripodEntity mob;
            BlockPos gate;
            Vec3d start;
            long mounted, admitted;
            double dry;
            boolean opened,dropped;
            @Override public void run(){
                world.resetIdleTimeout();
                if(ship==null) {
                    if(!chunks.entityTicking(at) || !TripodCargo.releaseVolumeReady(world,runway)){
                        if(c.getTick() >= LOAD_TICKS) {
                            var status=chunks.readiness(at,at.east(),at.east().south(5));
                            chunks.close();
                            c.assertTrue(false, "cargo fixture admission timeout " + status);
                        }
                        return;
                    }
                    admitted=c.getTick();
                    System.out.println("TRIPOD_CARGO_READY fixtureTicks="+admitted);
                    ship=ModEntities.SKY_UFO.create(world);ship.setAutopilot(false);
                    ship.setPosition(Vec3d.of(at));
                    c.assertTrue(world.spawnEntity(ship),"spawn real carrier");return;
                }
                c.assertTrue(c.getTick()-admitted < CARGO_TICKS, "cargo scenario exceeded 220 ticks after admission");
                if(!ship.isMaterialized())return;
                if(mob==null) {
                    dry=ship.physicsMass();
                    c.assertTrue(TripodCargo.equip(ship,TripodClass.LIGHT),"physical clamp accepts folded tripod");
                    mob=(TripodEntity)ship.getFirstPassenger();mounted=world.getTime();start=mob.getPos();
                    c.assertTrue(mob.isStowed()&&!TripodCargo.equip(ship,TripodClass.HEAVY),"one real passenger");
                    c.assertTrue(Math.abs(ship.physicsMass()-dry-TripodClass.LIGHT.mass())<1e-6,"suspended cargo mass");
                    var saved=ship.writeNbt(new NbtCompound()).getList("Passengers",NbtElement.COMPOUND_TYPE);
                    c.assertTrue(saved.size()==1&&saved.getCompound(0).getUuid("UUID").equals(mob.getUuid()),"saved exactly once");
                    gate=mob.getBlockPos().down(2);
                    world.setBlockState(gate,Blocks.BEDROCK.getDefaultState(),2);
                    for(int x=-5;x<=5;x++)for(int z=-5;z<=5;z++)
                        world.setBlockState(gate.add(x,-9,z),Blocks.BEDROCK.getDefaultState(),2);
                    c.assertTrue(TripodCargo.requestRelease(ship),"open clamp sequence");return;
                }
                long elapsed=world.getTime()-mounted;
                if(world.getEntity(mob.getUuid())!=mob || !mob.isAlive()) {
                    var status=chunks.readiness(at,mob.getBlockPos());
                    chunks.close();
                    c.assertTrue(false,"identity across drop "+elapsed+" pos="+mob.getPos()+" health="+mob.getHealth()
                            +" reason="+mob.getRemovalReason()+" linked="+(world.getEntity(mob.getUuid())==mob)+" "+status);
                    return;
                }
                if(elapsed<16)return;
                if(!opened) {
                    c.assertTrue(mob.getVehicle()==ship&&mob.isStowed(),"obstructed release waits");
                    world.setBlockState(gate,Blocks.AIR.getDefaultState(),2);
                    ship.physics().withLinearVelocity(new Vec3(1,0,0)).withAngularVelocity(new Vec3(0,0,.015));
                    opened=true;return;
                }
                if(mob.hasVehicle()) {c.assertTrue(elapsed<38,"free corridor releases");return;}
                if(!dropped){
                    c.assertTrue(!ship.hasPassengers()&&Math.abs(ship.physicsMass()-dry)<1e-6,"carrier loses cargo exactly once");
                    c.assertTrue(mob.getY()>start.y-1&&mob.getVelocity().x>.035,"actual release position and forward motion");
                    dropped=true;
                }
                c.assertTrue(elapsed<90,"fall, deploy and land "+mob.getPos()+" "+mob.isStowed());
                if(!mob.isOnGround()||mob.isStowed()||TripodCargo.deploying(mob))return;
                c.assertTrue(mob.getY()<start.y-6&&mob.getHeight()>=9.99,"expanded after physical fall");
                boolean crossed=(net.minecraft.util.math.MathHelper.floor(start.x)>>4)!=(mob.getBlockX()>>4);
                if(requireCrossing)c.assertTrue(crossed,"far release must cross a column boundary");
                System.out.println("TRIPOD_CARGO_PASS ticks="+elapsed+" drop="+(start.y-mob.getY())+" crossed="+crossed);
                mob.discard();ship.discard();chunks.close();c.complete();
            }
        });
    }
}
