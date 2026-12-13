package com.terminaldetector.drmd;

import com.terminaldetector.drmd.ai.*;
import com.terminaldetector.drmd.entity.ModEntities;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.test.*;
import net.minecraft.util.math.*;
import java.util.*;

/** Actual support goal and vanilla movement, isolated from weapon destruction by using a non-firing role. */
@GameTestPrefix("drmd.droneroutegametests")
public final class DroneRouteGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="drone-route-side",tickLimit=420)
    public void supportClimbsToAnOpeningInAVerticalWall(TestContext c){route(c,false);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="drone-route-up",tickLimit=420)
    public void supportMovesSidewaysToAnOpeningAboveIt(TestContext c){route(c,true);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="scanner-flight-aperture",tickLimit=440)
    public void scannerRecoversSightAndFiresThroughAnElevatedOpening(TestContext c){
        var world=c.getWorld();
        var base=c.getAbsolutePos(new BlockPos(3200,96,1200));
        var lease=new AiFixtureChunks(world,base,2);
        var wall=new LinkedHashMap<BlockPos,net.minecraft.block.BlockState>();
        for(int y=-9;y<=9;y++)for(int z=-9;z<=9;z++){
            if(y>=2&&y<=4&&Math.abs(z)<=1)continue;
            var at=base.add(4,y,z);wall.put(at,world.getBlockState(at));
            world.setBlockState(at,Blocks.BEDROCK.getDefaultState(),2);
        }
        var scanner=ModEntities.SCANNER.create(world);
        var cow=EntityType.COW.create(world);
        scanner.setPosition(Vec3d.ofBottomCenter(base));scanner.setAiDisabled(true);scanner.setPersistent();
        cow.setPosition(Vec3d.ofBottomCenter(base.add(9,0,0)));cow.setAiDisabled(true);cow.setNoGravity(true);cow.setPersistent();cow.setInvulnerable(true);
        var active=new boolean[1];var closed=new boolean[1];var entered=new boolean[1];var elapsed=new int[1];
        Runnable finish=()->{closed[0]=true;scanner.discard();cow.discard();wall.forEach((at,state)->world.setBlockState(at,state,2));lease.close();};
        c.runAtEveryTick(()->{
            if(closed[0])return;
            try{
                world.resetIdleTimeout();
                if(!active[0]){
                    if(!lease.entityTicking(scanner.getBlockPos(),cow.getBlockPos()))return;
                    c.assertTrue(world.spawnEntity(scanner)&&world.spawnEntity(cow),"spawn native airborne scanner and prey");
                    c.assertTrue(!FlightRouteSpace.clearSight(scanner,scanner.getEyePos(),cow.getEyePos(),42),"real bedrock blocks initial firing lane");
                    scanner.setTarget(cow);scanner.setAiDisabled(false);active[0]=true;return;
                }
                var at=scanner.getPos();
                if(at.x>=base.getX()+2&&at.x<=base.getX()+6&&at.y>=base.getY()+1.3&&Math.abs(at.z-base.getZ()-.5)<=2)entered[0]=true;
                if(++elapsed[0]>=395||scanner.getFirePhase()!=com.terminaldetector.drmd.entity.mob.ScannerEntity.Fire.LASER){
                    boolean fired=scanner.getFirePhase()!=com.terminaldetector.drmd.entity.mob.ScannerEntity.Fire.LASER;
                    c.assertTrue(entered[0]&&fired&&wall.entrySet().stream().allMatch(e->world.getBlockState(e.getKey()).isOf(Blocks.BEDROCK)),
                        "native combat goal climbs to the elevated firing lane and fires behind intact cover, delta="+at.subtract(Vec3d.of(base)));
                    finish.run();c.complete();
                }
            }catch(Throwable failure){finish.run();throw failure;}
        });
    }
    private static void route(TestContext c,boolean vertical) {
        var w=c.getWorld();var base=c.getAbsolutePos(new BlockPos(vertical?2000:1000,80,1000));
        var start=Vec3d.ofBottomCenter(base).add(.27,.37,.19);
        var goal=start.add(vertical?0:6,vertical?6:0,0);
        var chunks=new HashSet<ChunkPos>();
        for(int x=(base.getX()>>4)-2;x<=(base.getX()>>4)+2;x++)for(int z=(base.getZ()>>4)-2;z<=(base.getZ()>>4)+2;z++) {
            var chunk=new ChunkPos(x,z);if(!w.getForcedChunks().contains(chunk.toLong())){w.setChunkForced(x,z,true);chunks.add(chunk);}
        }
        var wall=new ArrayList<BlockPos>();
        for(int a=-20;a<=20;a++)for(int b=-20;b<=20;b++) {
            // Both apertures require a three-block detour perpendicular to the direct pursuit.
            if(a==3&&b==0)continue;
            var p=base.add(vertical?a:3,vertical?3:a,b);wall.add(p);w.setBlockState(p,Blocks.BEDROCK.getDefaultState(),3);
        }
        var drone=ModEntities.DRONE.create(w);var ally=ModEntities.DRONE.create(w);var threat=EntityType.COW.create(w);
        drone.applyRole(AiRole.SUPPORT);drone.setPosition(start);drone.setPersistent();drone.setInvulnerable(true);drone.setAiDisabled(true);
        ally.applyRole(AiRole.MG);ally.setPosition(goal);ally.setHealth(1);ally.setAiDisabled(true);ally.setPersistent();ally.setInvulnerable(true);
        threat.setPosition(start.add(0,0,-6));threat.setAiDisabled(true);threat.setNoGravity(true);threat.setInvulnerable(true);
        c.assertTrue(w.spawnEntity(drone)&&w.spawnEntity(ally)&&w.spawnEntity(threat),"real route actors spawned");
        // One threat assignment isolates routing from detection; no manual ticks, velocity or follow teleports.
        drone.setTarget(threat);DroneSwarmAi.clear();
        int[] ticks={0},admission={0};boolean[] finished={false},started={false},entered={false};
        Runnable cleanup=()->{drone.discard();ally.discard();threat.discard();for(var p:wall)w.setBlockState(p,Blocks.AIR.getDefaultState(),3);for(var ch:chunks)w.setChunkForced(ch.x,ch.z,false);DroneSwarmAi.clear();};
        c.runAtEveryTick(()->{
            if(finished[0])return;
            if(!started[0]) {
                c.assertTrue(++admission[0]<80,"fixture actors admitted before routing");
                if(drone.age<5||ally.age<5||w.getEntity(drone.getUuid())!=drone||w.getEntity(ally.getUuid())!=ally)return;
                DroneSwarmAi.clear();drone.setAiDisabled(false);started[0]=true;
            }
            int tick=++ticks[0];var at=drone.getPos();
            if(Boolean.getBoolean("drmd.debugDroneNavigation")&&(tick%40==0||tick<12))System.out.println("ROUTE_ACTOR tick="+tick+" age="+drone.age+" vertical="+vertical+" local="+at.subtract(Vec3d.of(base))+" velocity="+drone.getVelocity()+" collision="+drone.horizontalCollision+","+drone.verticalCollision+" role="+drone.getRole()+" health="+drone.getHealth()+" aiDisabled="+drone.isAiDisabled()+" alive="+drone.isAlive()+" allyPos="+ally.getPos()+" ally="+ally.getHealth()+" target="+drone.getTarget());
            var box=drone.getBoundingBox();double epsilon=1e-5;
            boolean slab=vertical?box.maxY>base.getY()+3+epsilon&&box.minY<base.getY()+4-epsilon:box.maxX>base.getX()+3+epsilon&&box.minX<base.getX()+4-epsilon;
            boolean inHole=vertical?box.minX>=base.getX()+3-epsilon&&box.maxX<=base.getX()+4+epsilon:box.minY>=base.getY()+3-epsilon&&box.maxY<=base.getY()+4+epsilon;
            if(slab&&inHole&&box.minZ>=base.getZ()-epsilon&&box.maxZ<=base.getZ()+1+epsilon)entered[0]=true;
            boolean crossed=vertical?at.y>base.getY()+4.5:at.x>base.getX()+4.5;
            if(crossed||tick>=380) {
                finished[0]=true;boolean intact=wall.stream().allMatch(p->w.getBlockState(p).isOf(Blocks.BEDROCK));cleanup.run();
                c.assertTrue(crossed&&intact&&entered[0],"physical route through intact aperture: vertical="+vertical+" tick="+tick+" local="+at.subtract(Vec3d.of(base)));
                c.complete();
            }
        });
    }
}
