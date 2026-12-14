package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.WorldAccess;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class FlyingTripodGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="tripod-flight",tickLimit=220)
    public void actualHoverAndIndependentSideFailuresSurviveSave(TestContext c) {
        var world=c.getWorld();
        var at=c.getAbsolutePos(new BlockPos(608000,128,65000));
        var chunks=new AiFixtureChunks(world,at,2);
        c.runAtEveryTick(new Runnable() {
            TripodEntity single,dual;
            int hoverTicks,controlledTicks;
            long started,failed;

            // The pad centres need not share a column with either diagonal corner.
            // Admit the full flight corridor, including the collision halo, before spawning.
            private boolean ready() {
                var access=WorldAccess.of(world);
                for (int x=(at.getX()-21)>>4;x<=(at.getX()+21)>>4;x++)
                    for (int z=(at.getZ()-9)>>4;z<=(at.getZ()+9)>>4;z++) {
                        if (!chunks.entityTicking(new BlockPos(x<<4,at.getY(),z<<4))) return false;
                        for (int y=(at.getY()-2)>>4;y<=(at.getY()+16)>>4;y++)
                            if (!access.isVolumeAvailable(new D6ChunkPos(x,y,z))) return false;
                    }
                return true;
            }

            private TripodEntity spawn(int x,float yaw) {
                var pad=at.add(x,-1,0);
                for(var p:BlockPos.iterate(pad.add(-8,0,-8),pad.add(8,0,8)))
                    world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState(),2);
                var mob=ModEntities.TRIPOD.create(world);
                mob.setTripodClass(TripodClass.FLYING);
                mob.setPersistent();
                mob.setPosition(Vec3d.ofBottomCenter(pad.up()));
                mob.setYaw(yaw);mob.setHeadYaw(yaw);mob.setBodyYaw(yaw);
                mob.setOnGround(true);
                c.assertTrue(world.spawnEntity(mob),"flying tripod spawned on the physical deck");
                return mob;
            }

            private void hit(TripodEntity mob,int side) {
                // Trace from outside the actor into a rotated side pod. A hit on the
                // centre volume must not count as a hit on either engine.
                double angle=Math.toRadians(mob.bodyYaw);
                var outward=new Vec3d(Math.cos(angle)*side,0,Math.sin(angle)*side);
                var mid=mob.getPos().add(0,mob.getHeight()*.7,0);
                var contact=mob.physicsRaycast(mid.add(outward.multiply(mob.getHeight())),mid);
                c.assertTrue(contact.isPresent()&&contact.orElseThrow().distanceTo(mid)>mob.getHeight()*.35,
                    "external side volume precedes core "+side);
                mob.weaponHit(contact.orElseThrow(),outward.negate(),90);
                c.assertTrue(mob.engineWear(side)==1&&mob.legDamage(0)==0&&mob.legDamage(1)==0&&mob.legDamage(2)==0,
                    "engine contact must be isolated from leg wear "+side);
            }

            private void roundTrip(TripodEntity mob) {
                var before=mob.writeNbt(new NbtCompound());
                var restored=ModEntities.TRIPOD.create(world);
                restored.readNbt(before);
                var after=restored.writeNbt(new NbtCompound());
                c.assertTrue(restored.tripodClass()==TripodClass.FLYING&&restored.underThrust()==mob.underThrust()
                    &&restored.hasNoGravity()==mob.hasNoGravity()&&restored.engineWear(-1)==mob.engineWear(-1)
                    &&restored.engineWear(1)==mob.engineWear(1)&&restored.getVelocity().distanceTo(mob.getVelocity())<1e-6,
                    "saved flight state, velocity and both side pods");
                c.assertTrue(before.contains("TripodHoverY")==mob.underThrust()
                    &&before.contains("TripodHoverY")==after.contains("TripodHoverY")
                    &&before.getDouble("TripodHoverY")==after.getDouble("TripodHoverY"),"hover setpoint round trip");
                restored.discard();
            }

            @Override public void run() {
                world.resetIdleTimeout();
                if(single==null){
                    if(!ready())return;
                    single=spawn(-12,33);dual=spawn(12,-52);started=world.getTime();
                    return;
                }
                long age=world.getTime()-started;
                c.assertTrue(age<130&&single.isAlive()&&dual.isAlive(),"flight and touchdown "+age+" single="
                    +single.getPos()+" dual="+dual.getPos()+" controlled="+controlledTicks+" hover="+hoverTicks
                    +" ages="+single.age+"/"+dual.age+" thrust="+single.underThrust()+"/"+dual.underThrust()
                    +" columns="+chunks.readiness(single.getBlockPos(),dual.getBlockPos()));
                if(failed==0){
                    if(single.underThrust()&&dual.underThrust()&&single.hasNoGravity()&&dual.hasNoGravity()
                        &&Math.abs(single.getY()-at.getY()-4)<.2&&Math.abs(dual.getY()-at.getY()-4)<.2
                        &&Math.abs(single.getVelocity().y)<.04&&Math.abs(dual.getVelocity().y)<.04)hoverTicks++;
                    else hoverTicks=0;
                    if(hoverTicks<6)return;
                    c.assertTrue(single.supportMask()==0&&single.footOffset(0)>1&&!single.isOnGround(),
                        "free hover retracts legs without fictitious floor contacts");
                    roundTrip(single);
                    hit(single,-1);hit(dual,1);
                    c.assertTrue(single.engineWear(1)==0&&dual.engineWear(-1)==0,"independent port and starboard");
                    c.assertTrue(single.tiltZ()<-.1 && dual.tiltZ()>.1,
                        "opposite failures bank the physical chassis towards opposite pods");
                    hit(dual,-1);failed=world.getTime();
                    return;
                }
                long elapsed=world.getTime()-failed;
                if(elapsed<3)return;
                c.assertTrue(!dual.underThrust()&&!dual.hasNoGravity(),"total failure restores world gravity");
                if(single.underThrust()&&single.hasNoGravity()&&single.getVelocity().y<-.08
                    &&single.getVelocity().y>-.32&&single.getY()>at.getY()+.25)controlledTicks++;
                if(elapsed==8){
                    c.assertTrue(single.getY()>dual.getY()+.1,"partial lift retards the fall");
                    c.assertTrue(single.underThrust() && single.supportMask()==0
                        && single.footOffset(0)<.1 && single.footOffset(1)<.1 && single.footOffset(2)<.1,
                        "the remaining engine lowers all intact legs before contact without planting in the air");
                    roundTrip(single);roundTrip(dual);
                }
                if(elapsed<25||!single.isOnGround()||!dual.isOnGround()||single.underThrust())return;
                c.assertTrue(controlledTicks>=7&&!single.hasNoGravity()&&single.supportMask()==7&&dual.supportMask()==7
                    &&Math.abs(single.getY()-at.getY())<.01&&Math.abs(dual.getY()-at.getY())<.01,
                    "both return to real three-foot contact after flight "+controlledTicks);
                roundTrip(single);
                System.out.println("TRIPOD_FLIGHT_PASS stable="+hoverTicks+" controlled="+controlledTicks+" landed="+elapsed);
                single.discard();dual.discard();chunks.close();c.complete();
            }
        });
    }
}
