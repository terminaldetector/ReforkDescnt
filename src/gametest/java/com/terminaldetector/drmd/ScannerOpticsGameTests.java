package com.terminaldetector.drmd;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.ai.DroneSquadCoordinator;
import com.terminaldetector.drmd.ai.ScannerContact;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.model.ScannerRig;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class ScannerOpticsGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="scanner-optics",tickLimit=240)
    public void actualRelayAndBankedOpticLossSurviveReload(TestContext c) {
        var world=c.getWorld();
        var at=c.getAbsolutePos(new BlockPos(608000,140,65000));
        var chunks=new AiFixtureChunks(world,at,2);
        var scout=ModEntities.SCANNER.create(world);
        var wing=ModEntities.DRONE.create(world);
        var prey=EntityType.COW.create(world);
        c.runAtEveryTick(new Runnable(){
            boolean spawned,closed;
            long time;
            void close(){
                closed=true;
                scout.discard();wing.discard();prey.discard();chunks.close();
            }
            @Override public void run(){
                if(closed)return;
                try{
                    world.resetIdleTimeout();
                    if(!spawned){
                        if(!chunks.entityTicking(at,at.add(21,0,0),at.add(-7,0,0)))return;
                        scout.setPersistent();scout.setPosition(Vec3d.ofCenter(at));
                        prey.setPersistent();prey.setAiDisabled(true);prey.setNoGravity(true);
                        prey.setPosition(Vec3d.ofCenter(at.add(21,0,0)));
                        prey.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE,-1,4,false,false));
                        wing.applyRole(AiRole.SUPPORT);wing.setPersistent();wing.setPosition(Vec3d.ofCenter(at.add(-7,0,0)));
                        c.assertTrue(world.spawnEntity(scout)&&world.spawnEntity(prey)&&world.spawnEntity(wing),"real actors");
                        spawned=true;time=world.getTime();
                        return;
                    }
                    var mail=DroneSquadCoordinator.message(wing).orElse(null);
                    if(mail==null || !mail.scout().equals(scout.getUuid())){
                        c.assertTrue(world.getTime()-time<140,"natural scanner transmission to allied drone");
                        return;
                    }
                    c.assertTrue(mail.target().equals(prey.getUuid()) && scout.scanPhase()==ScannerContact.Phase.RELAY,
                        "hardware feedback follows accepted mailbox delivery");
                    var origin=scout.physicsCentre();
                    var front=scout.getRotationVec(1).normalize();
                    var from=origin.add(front.multiply(2));
                    var glass=scout.physicsRaycast(from,origin).orElseThrow();
                    var aft=scout.physicsRaycast(origin.subtract(front.multiply(2)),origin).orElseThrow();
                    scout.weaponHit(aft,front,12);
                    c.assertTrue(scout.opticsHealth()==ScannerRig.EYE_HP,"aft shell cannot break optics");
                    double before=scout.getAttributeValue(EntityAttributes.GENERIC_FOLLOW_RANGE);
                    scout.weaponHit(glass,front.negate(),12);
                    c.assertTrue(scout.getAttributeValue(EntityAttributes.GENERIC_FOLLOW_RANGE)<before,"damaged sight range");
                    scout.weaponHit(glass,front.negate(),24);
                    c.assertTrue(scout.getTarget()==null && scout.scanPhase()==ScannerContact.Phase.OFF,"sight loss drops pursuit");
                    var copy=ModEntities.SCANNER.create(world);
                    copy.readNbt(scout.writeNbt(new NbtCompound()));
                    copy.setTarget(prey);
                    c.assertTrue(copy.getTarget()==null && copy.opticsHealth()==0 && copy.isAlive(),"disabled optics survive reload");
                    copy.discard();
                    System.out.println("SCANNER_OPTICS_PASS relay=true vision=36->24->0");
                    close();c.complete();
                }catch(Throwable failure){close();throw failure;}
            }
        });
    }
}
