package com.terminaldetector.drmd;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.entity.DroneSpawnEggItem;
import com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity;
import com.terminaldetector.drmd.world.level.LunarHostileEncounters;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.weapon.items.ModItems;
import net.minecraft.block.Blocks;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class FlyingTripodGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="bestiary-eggs",tickLimit=200)
    public void missingVariantsSpawnFromBothCreativeLists(TestContext c) {
        var world = c.getWorld();
        var pad = c.getAbsolutePos(new BlockPos(609256,128,65000));
        var chunks = new AiFixtureChunks(world, pad, 1);
        c.runAtEveryTick(() -> {
            if (!chunks.entityTicking(pad)) return;
            var player = c.createMockCreativeServerPlayerInWorld();
            var old = world.getBlockState(pad);
            try {
                world.setBlockState(pad, Blocks.IRON_BLOCK.getDefaultState(), 2);
                var centre = Vec3d.ofCenter(pad);
                player.refreshPositionAndAngles(centre.x, centre.y + 1, centre.z - 4, 0, 0);
                var hit = new BlockHitResult(centre.add(0,.5,0), Direction.UP, pad, false);
                ItemGroups.updateDisplayContext(world.getEnabledFeatures(), true, world.getRegistryManager());
                for (var tab : java.util.List.of(ItemGroups.SPAWN_EGGS, ModItems.GROUP_KEY)) {
                    var entries = Registries.ITEM_GROUP.get(tab).getDisplayStacks();
                    for (var role : AiRole.values()) {
                        c.assertTrue(entries.stream().filter(s -> s.getItem() instanceof DroneSpawnEggItem egg
                                && egg.getRole() == role).count() == 1, "one egg per drone role in " + tab + " / " + role);
                    }
                    for (var item : java.util.List.of(ModItems.EGG_SHAPES_ROCKET, ModItems.EGG_CUBE_GUARD,
                            ModItems.EGG_REACTOR_KEEPER, ModItems.EGG_AIR_MINE, ModItems.PRIME_DRAGON_CALL,
                            ModItems.PRIME_WITHER_CALL, ModItems.MECH_HANGAR, ModItems.SKY_UFO_BEACON))
                        c.assertTrue(entries.stream().filter(s -> s.isOf(item)).count() == 1, "missing or duplicate " + item + " in " + tab);
                }
                c.assertTrue(LunarHostileEncounters.rosterKeys().contains("cube_guard"), "cube missing from patrols");
                var variants = java.util.Map.of(ModItems.EGG_GRAV, ModEntities.DRONE,
                        ModItems.EGG_SHAPES_ROCKET, ModEntities.SHAPES_INFANTRY, ModItems.EGG_CUBE_GUARD, ModEntities.CUBE_GUARD,
                        ModItems.EGG_REACTOR_KEEPER, ModEntities.REACTOR_KEEPER, ModItems.EGG_AIR_MINE, ModEntities.AIR_MINE);
                for (var variant : variants.entrySet()) {
                    var item = variant.getKey();
                    player.setStackInHand(Hand.MAIN_HAND, item.getDefaultStack());
                    var result = item == ModItems.EGG_GRAV ? item.use(world, player, Hand.MAIN_HAND).getResult()
                            : item.useOnBlock(new ItemUsageContext(player, Hand.MAIN_HAND, hit));
                    var mobs = world.getEntitiesByClass(MobEntity.class, new Box(pad.up()).expand(3), e -> e.getType() == variant.getValue());
                    try {
                        c.assertTrue(result.isAccepted() && mobs.size() == 1, "one spawn from " + item);
                        var mob = mobs.getFirst();
                        if (mob instanceof DroneEntity drone) c.assertTrue(drone.getRole() == AiRole.GRAV, "GRAV role");
                        if (mob instanceof ShapesInfantryEntity infantry) c.assertTrue(infantry.infantryRole() == AiRole.RPG, "Shapes variant");
                        c.assertTrue(player.getMainHandStack().isOf(item), "creative must keep " + item);
                    } finally {
                        mobs.forEach(MobEntity::discard);
                    }
                }
                c.complete();
            } finally {
                player.discard();
                world.setBlockState(pad, old, 2);
                chunks.close();
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="tripod-eggs",tickLimit=200)
    public void creativeEggsSpawnAllFiveTripodClasses(TestContext c) {
        var world=c.getWorld();
        var pad=c.getAbsolutePos(new BlockPos(609000,128,65000));
        var chunks=new AiFixtureChunks(world,pad,1);
        c.runAtEveryTick(() -> {
            if (!chunks.entityTicking(pad)) return;
            var player=c.createMockCreativeServerPlayerInWorld();
            var old=world.getBlockState(pad);
            try {
                world.setBlockState(pad,Blocks.IRON_BLOCK.getDefaultState(),2);
                var hit=new BlockHitResult(Vec3d.ofCenter(pad).add(0,.5,0),Direction.UP,pad,false);
                ItemGroups.updateDisplayContext(world.getEnabledFeatures(),true,world.getRegistryManager());
                for (var kind:TripodClass.values()) {
                    var id=Identifier.of("drmd","spawn_egg_tripod"+(kind==TripodClass.LIGHT?"":"_"+kind.id()));
                    var item=Registries.ITEM.get(id);
                    for (var tab:java.util.List.of(ItemGroups.SPAWN_EGGS,ModItems.GROUP_KEY)) {
                        var entries=Registries.ITEM_GROUP.get(tab).getDisplayStacks();
                        c.assertTrue(entries.stream().filter(s -> s.isOf(item)).count()==1,id+" missing or duplicated in "+tab);
                    }
                    player.setStackInHand(Hand.MAIN_HAND,item.getDefaultStack());
                    var result=item.useOnBlock(new ItemUsageContext(player,Hand.MAIN_HAND,hit));
                    var mobs=world.getEntitiesByClass(TripodEntity.class,new Box(pad.up()).expand(2),TripodEntity::isAlive);
                    try {
                        c.assertTrue(result.isAccepted() && mobs.size()==1 && mobs.getFirst().tripodClass()==kind,
                            id+" must spawn exactly one "+kind);
                    } finally {
                        mobs.forEach(TripodEntity::discard);
                    }
                }
                System.out.println("TRIPOD_EGGS_PASS classes=5 tabs=2");
                c.complete();
            } finally {
                player.discard();
                world.setBlockState(pad,old,2);
                chunks.close();
            }
        });
    }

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
