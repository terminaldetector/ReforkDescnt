package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.RagdollEntity;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.entity.mob.TripodSupport;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.contraption.boarding.DynamicBodyAttachment;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;
import java.util.ArrayList;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class TripodPhysicsGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="tripod-rig",tickLimit=200)
    public void sizesFeetDamageSaveAndWreck(TestContext c) {
        var world=c.getWorld();
        var at=c.getAbsolutePos(new BlockPos(604000,106,65000));
        var chunks=new AiFixtureChunks(world,at,2);
        c.runAtEveryTick(()->{
            world.resetIdleTimeout();
            if(!chunks.entityTicking(at,at.add(-15,0,-15),at.add(15,0,15)))return;
            for(var size:TripodClass.values()){
                var walker=ModEntities.TRIPOD.create(world);
                walker.setTripodClass(size);walker.bodyYaw=0;walker.setPosition(Vec3d.ofBottomCenter(at));
                c.assertTrue(Math.abs(walker.getHeight()-size.height())<.01&&Math.abs(walker.getWidth()-size.width())<.01,"dimensions "+size);
                c.assertTrue(walker.getHealth()==size.health&&walker.physicsMass()==size.mass(),"attributes "+size);
                // A lone natural block is rounded by the hybrid mesh. Give each
                // foot a full patch, including the neighbours used for smoothing.
                var feet=new BlockPos[3];
                var material=size==TripodClass.LIGHT?Blocks.IRON_BLOCK:Blocks.BEDROCK;
                for(int i=0;i<3;i++){
                    feet[i]=BlockPos.ofFloored(TripodSupport.foot(walker,i).add(0,-.1,0));
                    for(var f:BlockPos.iterate(feet[i].add(-1,0,-1),feet[i].add(1,0,1)))
                        world.setBlockState(f,material.getDefaultState(),2);
                }
                var mask=TripodSupport.sample(walker);
                c.assertTrue(mask.known()&&mask.mask()==7,"three real feet "+size+" "+mask);
                for(var f:BlockPos.iterate(feet[1].add(-1,0,-1),feet[1].add(1,0,1)))
                    world.setBlockState(f,Blocks.AIR.getDefaultState(),2);
                c.assertTrue(TripodSupport.sample(walker).mask()==5,"one removed footing "+size);
                double speed=walker.getAttributeValue(EntityAttributes.GENERIC_MOVEMENT_SPEED);
                var foot=TripodSupport.foot(walker,0).add(0,size.height()*.025,0);
                var ray=walker.physicsRaycast(foot.add(4,0,0),foot.add(-4,0,0));
                c.assertTrue(ray.isPresent(),"leg hit "+size);
                walker.weaponHit(ray.orElseThrow(),new Vec3d(-1,0,0),60);
                c.assertTrue(walker.legDamage(0)>0&&walker.legDamage(1)==0
                    &&walker.getAttributeValue(EntityAttributes.GENERIC_MOVEMENT_SPEED)<speed,"joint damage slows mover "+size);
                var other=ModEntities.TRIPOD.create(world);
                other.readNbt(walker.writeNbt(new NbtCompound()));
                c.assertTrue(other.tripodClass()==size&&other.getHeight()==walker.getHeight()
                    &&other.legDamage(0)==walker.legDamage(0),"save/load "+size);
                other.discard();
                for(var pad:feet)for(var f:BlockPos.iterate(pad.add(-1,0,-1),pad.add(1,0,1)))
                    world.setBlockState(f,Blocks.AIR.getDefaultState(),2);
                if(size!=TripodClass.LIGHT){walker.discard();continue;}
                c.assertTrue(world.spawnEntity(walker),"live walker spawned");
                walker.setHealth(0);walker.onDeath(world.getDamageSources().fall());walker.onDeath(world.getDamageSources().fall());
                var wrecks=world.getEntitiesByClass(RagdollEntity.class,new Box(at).expand(24),RagdollEntity::tripodHull);
                c.assertTrue(wrecks.size()==1&&wrecks.getFirst().rig().segments().size()==7
                    &&wrecks.getFirst().rig().joints().size()==6,"one articulated wreck");
                wrecks.getFirst().discard();walker.discard();
            }
            System.out.println("TRIPOD_RIG_PASS classes=5 contact=7->5 wrecks=1 parts=7");
            chunks.close();c.complete();
        });
    }
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="tripod-deck",tickLimit=200)
    public void walkingMachinesAndStriderUseRealDeck(TestContext c) {
        var world=c.getWorld();
        var at=c.getAbsolutePos(new BlockPos(604400,109,65000));
        var chunks=new AiFixtureChunks(world,at,2);
        c.runAtEveryTick(new Runnable(){
            BlockBodyEntity platform;
            net.minecraft.scoreboard.Team crew;
            final ArrayList<MobEntity> actors=new ArrayList<>();
            long started;
            int samples;
            final int[] contacts=new int[4];
            final double[] peakUp=new double[4];
            public void run(){
                world.resetIdleTimeout();
                if(platform==null){
                    if(!chunks.entityTicking(at,at.add(-12,0,0),at.add(12,0,0)))return;
                    var cells=new ArrayList<BlockBodyEntity.Cell>();
                    for(int x=-13;x<=13;x++)for(int z=-5;z<=5;z++)
                        cells.add(new BlockBodyEntity.Cell(new BlockPos(x,0,z),Blocks.IRON_BLOCK.getDefaultState()));
                    platform=BlockBodyEntity.createLocal(world,cells,Vec3d.of(at),Quat.IDENTITY,
                        new Vec3d(1.5,0,0),new Vec3d(0,.07,0));
                    actors.add(ModEntities.TRIPOD.create(world));actors.add(EntityType.STRIDER.create(world));
                    actors.add(ModEntities.SPIDER_TURRET.create(world));actors.add(EntityType.PIG.create(world));
                    // Both machines hunt AnimalEntity on a random cadence. Keep native
                    // AI, damage and travel enabled, but put the test crew on one team.
                    crew=world.getScoreboard().addTeam("deck_"+platform.getUuid().toString().substring(0,8));
                    for(int i=0;i<actors.size();i++){
                        var mob=actors.get(i);mob.setPersistent();mob.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED).setBaseValue(0);
                        mob.setPosition(Vec3d.of(at).add(-9+6*i,1.2,.5));
                        c.assertTrue(world.spawnEntity(mob),"spawn "+mob.getType());
                        c.assertTrue(world.getScoreboard().addScoreHolderToTeam(mob.getNameForScoreboard(),crew),"crew "+i);
                    }
                    started=world.getTime();return;
                }
                var walker=(TripodEntity)actors.getFirst();
                if(walker.supportMask()==7)samples++;
                // Weight at one end rolls a free deck. Test the actual support
                // manifold instead of assuming the centre of a wide box touches.
                for(int i=0;i<actors.size();i++){
                    var a=actors.get(i);
                    peakUp[i]=Math.max(peakUp[i],a.getVelocity().y);
                    c.assertTrue(a.getTarget()==null && a.hurtTime==0,
                        "deck interference actor="+i+" age="+a.age+" target="+a.getTarget()+" attacker="+a.getAttacker()+" health="+a.getHealth());
                    var box=DynamicBodyAttachment.box(BoardingSystem.pure(a.getPos()),a.getWidth(),a.getHeight());
                    if(platform.collisionQuery().contacts(box,.012).stream()
                        .anyMatch(h->h.normal().y()>.95&&h.penetration()<=.012))contacts[i]++;
                }
                if(world.getTime()-started<22)return;
                for(int i=0;i<actors.size();i++){
                    var a=actors.get(i);var local=platform.worldToLocal(a.getPos());
                    c.assertTrue(a.isAlive()&&a.age>=18&&local.y>.985&&contacts[i]>=9&&a.getX()>at.getX()-9+6*i+.25,
                        "supported actor "+i+" contacts="+contacts[i]+" age="+a.age+" local="+local+" x="+(a.getX()-at.getX())
                            +" peakUp="+peakUp[i]+" velocity="+a.getVelocity()+" health="+a.getHealth()+" attacker="+a.getAttacker());
                }
                c.assertTrue(samples>8,"three moving contacts "+samples);
                System.out.println("TRIPOD_DECK_PASS actors=4 samples="+samples);
                world.getScoreboard().removeTeam(crew);
                actors.forEach(MobEntity::discard);platform.discard();chunks.close();c.complete();
            }
        });
    }
}
