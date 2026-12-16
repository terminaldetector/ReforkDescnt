package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.mechanism.BodyMountedWeapons;
import com.terminaldetector.drmd.world.contraption.mechanism.MountedWeaponEmitter;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

@GameTestPrefix("drmd.orbitalbeltgametests")
public final class OrbitalBeltGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "orbital-station-laser")
    public void physicalLaserLocksOneLineAcceptsCoverAndStopsOnSabotage(TestContext ctx) {
        var world = ctx.getWorld();
        var difficulty = world.getDifficulty();
        if (difficulty == net.minecraft.world.Difficulty.PEACEFUL) world.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        var origin = Vec3d.ofCenter(ctx.getAbsolutePos(new BlockPos(12, 45, 10))).add(.19, 0, .23);
        var dock = BlockBodyEntity.createLocal(world, OrbitalBeltSector.LASER_DOCK.boardingModule(), origin, Quat.IDENTITY, Vec3d.ZERO, Vec3d.ZERO);
        var section = OrbitalStationEngineering.attach(world, dock);
        var muzzle = MountedWeaponEmitter.muzzle(dock, OrbitalStationLaser.EMITTER);
        var wall = BlockPos.ofFloored(muzzle.add(0, -4, 0));
        var previous = world.getBlockState(wall);
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "orbit-pilot");
        var data = net.minecraft.server.network.ConnectedClientData.createDefault(profile, false);
        var player = new net.minecraft.server.network.ServerPlayerEntity(world.getServer(), world, profile, data.syncedOptions());
        var connection = new net.minecraft.network.ClientConnection(net.minecraft.network.NetworkSide.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(connection);
        var pig = net.minecraft.entity.EntityType.PIG.create(world);
        try {
            world.getServer().getPlayerManager().onPlayerConnect(connection, player, data);
            player.changeGameMode(net.minecraft.world.GameMode.CREATIVE);
            var id = dock.getUuid();
            var power = section.getUuid();
            var laser = new OrbitalStationLaser();
            player.setPosition(muzzle.add(0, -11, 0));
            ctx.assertTrue(!laser.tick(world, id, power, 0, null), "creative pilot does not start a targeting window");
            player.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
            player.setNoGravity(true);
            ctx.assertTrue(laser.tick(world, id, power, 0, null) && laser.write().getUuid("target").equals(player.getUuid()),
                    "the surviving physical station warns the chosen Survival pilot");
            ctx.assertTrue(laser.tick(world, id, power, 20, null), "warning advances to the fixed charge line");
            var restored = new OrbitalStationLaser();
            restored.read(laser.write());
            world.setBlockState(wall, Blocks.BEDROCK.getDefaultState());
            int columnX = wall.getX() >> 4, columnZ = wall.getZ() >> 4;
            var exact = new StationLaserPath(world, cube -> cube.x() == columnX && cube.z() == columnZ);
            var lineStart = Vec3d.ofCenter(wall).add(0, 30, 0);
            var lineEnd = Vec3d.ofCenter(wall).add(0, -3, 0);
            var preciseHit = exact.segment(lineStart, lineEnd);
            ctx.assertTrue(preciseHit.terrain() != null && preciseHit.terrain().getBlockPos().equals(wall)
                    && !preciseHit.clipped(), "fully known line reaches the wall while off-axis cubes are unavailable");
            int firstUnknown = wall.getY() >> 4;
            var missing = new StationLaserPath(world, cube -> cube.x() == columnX && cube.z() == columnZ && cube.y() > firstUnknown);
            var clipped = missing.segment(lineStart, lineEnd);
            ctx.assertTrue(clipped.terrain() == null && clipped.clipped() && Math.abs(clipped.end().y - ((firstUnknown + 1) * 16)) < .001,
                    "an actually missing cube on the ray stops it at the exact frontier before the target");
            var edge = new BlockPos(columnX * 16 + 15, wall.getY(), columnZ * 16 + 8);
            var priorEdge = world.getBlockState(edge);
            try {
                var smooth = com.terminaldetector.drmd.world.geometry.OrganicMaterials.intact(Blocks.STONE.getDefaultState());
                world.setBlockState(edge, smooth);
                var edgeStart = Vec3d.ofCenter(edge).add(0, 4, 0);
                var edgeEnd = Vec3d.ofCenter(edge).add(0, -2, 0);
                var unknownShape = exact.segment(edgeStart, edgeEnd);
                ctx.assertTrue(unknownShape.clipped() && unknownShape.terrain() == null
                        && Math.abs(unknownShape.end().y - edge.getY() - 1) < .001,
                        "hybrid material asking for missing adjacent geometry cannot be reported as a confirmed impact");
            } finally { world.setBlockState(edge, priorEdge); }
            // The very first pass can address a coastal pilot before any native station entity exists.
            var catalogueOnly = new OrbitalStationState();
            var remote = java.util.UUID.randomUUID();
            var unused = java.util.UUID.randomUUID();
            var analytic = new AsteroidOrbitRecord.Pose(origin, Quat.IDENTITY, Vec3d.ZERO, Vec3d.ZERO);
            ctx.assertTrue(catalogueOnly.laser.tick(world, remote, unused, 0, () -> analytic)
                        && catalogueOnly.laser.tick(world, remote, unused, 20, () -> analytic),
                    "pristine known catalogue issues the first warning on its world-time pass");
            var inactiveTag = new net.minecraft.nbt.NbtCompound();
            catalogueOnly.write(inactiveTag);
            var cold = new OrbitalStationState();
            cold.read(inactiveTag);
            ctx.assertTrue(!cold.started && cold.laser.tick(world, remote, unused, 60, () -> analytic)
                    && "TERRAIN_CONTACT".equals(cold.laser.write().getString("result")),
                    "even a pre-materialization lock survives restart and terminates against actual cover");
            ctx.assertTrue(!cold.laser.tick(world, remote, unused, 600, null),
                    "a missing previously physical station has no fictitious intact fallback");
            var health = player.getHealth();
            ctx.assertTrue(restored.tick(world, id, power, 60, null), "saved charge fires on its original clock");
            var blocked = restored.visibleStrike(60).orElseThrow();
            ctx.assertTrue(Math.abs(blocked.end().y - (wall.getY() + 1)) < .001 && player.getHealth() == health
                            && "TERRAIN_CONTACT".equals(restored.write().getString("result")),
                    "first real block shields the pilot and terminates the visible strike at the same face");
            laser.read(restored.write());
            ctx.assertTrue(!laser.tick(world, id, power, 60, null) && laser.visibleStrike(80).isEmpty(),
                    "reloading or viewing the same cycle cannot replay a hit");
            world.setBlockState(wall, previous);
            ctx.assertTrue(laser.tick(world, id, power, 600, null) && laser.tick(world, id, power, 620, null), "next regular pass locks independently");
            player.setPosition(muzzle.add(8, -11, 0));
            pig.setPosition(muzzle.add(0, -6, 0));
            pig.setNoGravity(true);
            ctx.assertTrue(world.spawnEntity(pig), "a physical intercepting creature exists in the beam");
            float before = pig.getHealth();
            ctx.assertTrue(laser.tick(world, id, power, 660, null) && pig.getHealth() < before && player.getHealth() == health
                    && "ENTITY_HIT".equals(laser.write().getString("result")), "a dodged fixed ray actually hits the intervening actor");
            player.setPosition(muzzle.add(0, -11, 0));
            ctx.assertTrue(laser.tick(world, id, power, 1200, null) && laser.tick(world, id, power, 1220, null), "third pass charges");
            var lever = section.getLocalBlock(OrbitalStationEngineering.POWER_SWITCH);
            section.setLocalBlock(OrbitalStationEngineering.POWER_SWITCH, lever.with(net.minecraft.state.property.Properties.POWERED, false));
            ctx.assertTrue(laser.tick(world, id, power, 1225, null) && !laser.tick(world, id, power, 1260, null)
                    && laser.visibleStrike(1260).isEmpty(), "opening the real power circuit cancels a charged shot");
            section.setLocalBlock(OrbitalStationEngineering.POWER_SWITCH, lever);
            dock.controlCore().bind(player, OrbitalStationLaser.CORE, 71);
            ctx.assertTrue(!laser.tick(world, id, power, 1800, null), "player authority over the physical core suppresses autonomous fire");
            dock.controlCore().release(71);
            dock.setLocalBlock(OrbitalStationLaser.EMITTER, Blocks.AIR.getDefaultState());
            ctx.assertTrue(!laser.tick(world, id, power, 2400, null), "dismantling the emitter removes the orbital threat");
        } finally {
            if (pig != null) pig.discard();
            if (world.getServer().getPlayerManager().getPlayer(player.getUuid()) == player) world.getServer().getPlayerManager().remove(player);
            player.discard();
            channel.finishAndReleaseAll();
            world.setBlockState(wall, previous);
            dock.discard();
            section.discard();
            if (difficulty == net.minecraft.world.Difficulty.PEACEFUL) world.getServer().setDifficulty(difficulty, true);
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "orbital-station-paging")
    public void aLocalSeamJoinsWithoutBlockingOnTheOtherTwelvePages(TestContext ctx) {
        var world = ctx.getWorld();
        var origin = Vec3d.ofCenter(ctx.getAbsolutePos(new BlockPos(12, 55, 10)));
        var q = new Quat(0, .6, 0, .8);
        var velocity = new Vec3d(2, 0, 3);
        var spin = new Vec3d(.02, .03, 0);
        var dock = BlockBodyEntity.createLocal(world, OrbitalBeltSector.LASER_DOCK.boardingModule(), origin, q, velocity, spin);
        var engineering = OrbitalStationEngineering.attach(world, dock);
        var source = OrbitalStationState.physicalFrame(dock, BlockPos.ORIGIN);
        var pagePose = OrbitalStationPage.atOffset(source, OrbitalStationPage.offset(1));
        var cells = OrbitalStationPage.cells(1);
        BlockBodyEntity page = null;
        var player = ctx.createMockCreativeServerPlayerInWorld();
        try {
            ctx.assertTrue(!AsteroidOrbitSystem.stationIntersects(pagePose, cells, engineering),
                    "touching materials across a padded boundary leave the new page available");
            var protrusion = OrbitalStationEngineering.TOP_SOCKET.up();
            engineering.setLocalBlock(protrusion, Blocks.IRON_BLOCK.getDefaultState());
            ctx.assertTrue(AsteroidOrbitSystem.stationIntersects(pagePose, cells, engineering),
                    "a new armoured block across the socket obstructs the arriving material");
            engineering.setLocalBlock(protrusion, Blocks.AIR.getDefaultState());
            page = BlockBodyEntity.createLocal(world, cells, pagePose.centre(), pagePose.rotation(), pagePose.velocity(), pagePose.angularVelocity());
            var ids = java.util.List.of(dock.getUuid(), page.getUuid());
            var state = new OrbitalStationState();
            state.started = true;
            state.sample(world, ids);
            var seam = engineering.localToWorld(Vec3d.ofCenter(OrbitalStationEngineering.TOP_SOCKET));
            player.setPosition(seam.add(8, 0, 0));
            state.updateWelds(world, dock.getUuid(), engineering.getUuid(), ids);
            var joints = com.terminaldetector.drmd.world.contraption.BodyJointRegistry.get(world);
            var id = OrbitalStationPage.weldId(dock.getUuid(), 1);
            ctx.assertTrue(joints.find(id).isPresent(), "two occupied neighboring sections meet at a genuine FIXED joint");
            player.setPosition(seam.add(128, 0, 0));
            state.updateWelds(world, dock.getUuid(), engineering.getUuid(), ids);
            ctx.assertTrue(joints.find(id).isEmpty(), "empty paged seam releases the solver and distant volume leases");
            player.setPosition(seam.add(8, 0, 0));
            state.updateWelds(world, dock.getUuid(), engineering.getUuid(), ids);
            ctx.assertTrue(joints.find(id).isPresent(), "a pristine matching seam can resume locally");
            joints.remove(id);
            state.updateWelds(world, dock.getUuid(), engineering.getUuid(), ids);
            var saved = new net.minecraft.nbt.NbtCompound();
            state.write(saved);
            var restarted = new OrbitalStationState();
            restarted.read(saved);
            restarted.updateWelds(world, dock.getUuid(), engineering.getUuid(), ids);
            ctx.assertTrue(joints.find(id).isEmpty() && restarted.frame.worldTick() == Long.MIN_VALUE,
                    "an actually severed weld stays severed after loading; unobserved trajectory holds its saved pose");
            int top = -1;
            for (int n = 1; n <= OrbitalStationPage.COUNT; n++) {
                var physical = OrbitalStationPage.cells(n);
                int maxY = physical.stream().mapToInt(cell -> cell.pos().getY()).max().orElseThrow();
                top = OrbitalStationPage.baseY(n) + maxY;
                ctx.assertTrue(physical.stream().allMatch(cell -> BlockBodyEntity.validLocal(cell.pos()) && BlockBodyEntity.supports(cell.state())),
                        "each station section fits one native body grid and uses supported materials");
            }
            ctx.assertTrue(top == 699, "station material spans 700 actual blocks from docking floor to laser crown");
        } finally {
            player.discard();
            if (page != null) page.discard();
            engineering.discard();
            dock.discard();
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "orbital-engineering")
    public void engineeringDecksKeepTheirWeldAndLoseGravityWhenPowerIsCut(TestContext ctx) {
        var world = ctx.getWorld();
        var origin = Vec3d.ofCenter(ctx.getAbsolutePos(new BlockPos(10, 40, 10)));
        var dock = BlockBodyEntity.createLocal(world, OrbitalBeltSector.LASER_DOCK.boardingModule(), origin,
                new Quat(0, .6, 0, .8), new Vec3d(3, 0, 1), new Vec3d(0, .03, 0));
        var section = OrbitalStationEngineering.attach(world, dock);
        var registry = com.terminaldetector.drmd.world.contraption.BodyJointRegistry.get(world);
        var weld = OrbitalStationEngineering.weldId(dock.getUuid());
        var player = ctx.createMockCreativeServerPlayerInWorld();
        try {
            ctx.assertTrue(section.getUuid().equals(OrbitalStationEngineering.sectionId(dock.getUuid()))
                    && registry.find(weld).isPresent(), "engineering has a stable body and physical weld");
            var restored = com.terminaldetector.drmd.world.contraption.BodyJointRegistry.fromNbt(
                    registry.writeNbt(new net.minecraft.nbt.NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
            ctx.assertTrue(restored.find(weld).equals(registry.find(weld)), "material endpoints and body identities survive save/reload");
            var join = dock.localToWorld(new Vec3d(.5, 8, -2.5));
            ctx.assertTrue(join.distanceTo(section.localToWorld(new Vec3d(.5, 0, .5))) < 1e-6
                    && dock.surfaceVelocityAt(join).distanceTo(section.surfaceVelocityAt(join)) < 1e-6,
                    "both sides of the actual seam share position and velocity in a moving tilted frame");
            for (int y : new int[]{0, 20, OrbitalStationEngineering.TOP_DECK}) {
                ctx.assertTrue(!section.getLocalBlock(new BlockPos(0, y, 0)).isAir()
                        && section.getLocalBlock(new BlockPos(2, y, 1)).isAir(), "engineering decks have a passable continuous shaft");
            }
            ctx.assertTrue(section.getLocalBlock(OrbitalStationEngineering.HATCH).isOf(Blocks.OAK_TRAPDOOR)
                    && section.passengerGravity().y() < 0, "welded engineering has a local hatch and powered passenger field");
            player.setPosition(section.localToWorld(Vec3d.ofCenter(OrbitalStationEngineering.POWER_SWITCH).add(0, 0, 1)));
            ctx.assertTrue(BodyMountedWeapons.useLever(player, section, OrbitalStationEngineering.POWER_SWITCH), "actual service switch actuates");
            OrbitalStationEngineering.updateGravity(section);
            var interior=section.passengerField(section.passengerGravity());
            ctx.assertTrue(section.passengerGravity().lengthSquared()==0 && interior.weightless(),
                    "opening local power leaves an explicit inertial room");
            var savedSection=new BlockBodyEntity(com.terminaldetector.drmd.entity.ModEntities.BLOCK_BODY,world);
            try {
                savedSection.readNbt(section.writeNbt(new net.minecraft.nbt.NbtCompound()));
                ctx.assertTrue(savedSection.passengerField(savedSection.passengerGravity()).weightless(),
                        "a saved power cut must not inherit gravity on reload");
                savedSection.setPassengerGravity(savedSection.passengerGravity());
                ctx.assertTrue(!savedSection.hasPassengerField(),"inherit can clear an explicit zero field");
            } finally {savedSection.discard();}
            ctx.assertTrue(BodyMountedWeapons.useLever(player, section, OrbitalStationEngineering.POWER_SWITCH), "service switch closes");
            OrbitalStationEngineering.updateGravity(section);
            ctx.assertTrue(section.passengerGravity().y() < 0, "powered intact generator restores field");
            section.setLocalBlock(OrbitalStationEngineering.POWER_CELL, Blocks.IRON_BLOCK.getDefaultState());
            OrbitalStationEngineering.updateGravity(section);
            ctx.assertTrue(section.passengerGravity().lengthSquared() == 0, "removing the actual generator cuts power with the switch still closed");
            var speed = section.physics().linearVelocity();
            ctx.assertTrue(dock.setLocalBlock(OrbitalStationEngineering.DOCK_MAST, Blocks.AIR.getDefaultState())
                    && registry.find(weld).isEmpty(), "loss of the physical dock socket releases the engineering section");
            ctx.assertTrue(!section.isRemoved() && speed.equals(section.physics().linearVelocity()), "released decks preserve momentum");
        } finally {
            player.discard();
            dock.discard();
            section.discard();
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "orbital-salvage")
    public void ringMemberGeometryBecomesADestructibleMovingGrid(TestContext ctx) {
        var sector = OrbitalBeltSector.SHEARED_GALLERY;
        var cells = sector.orbitalGeometry(3);
        var origin = Vec3d.ofCenter(ctx.getAbsolutePos(new BlockPos(6, 32, 6)));
        var body = BlockBodyEntity.createLocal(ctx.getWorld(), cells, origin, Quat.IDENTITY, new Vec3d(2, 0, 1), Vec3d.ZERO);
        try {
            ctx.assertTrue(body.cells().size() == cells.size() && body.cells().size() < BlockBodyEntity.MAX_BLOCKS,
                    "a distant truss transfers its complete bounded voxel grid to one physical body");
            var light = cells.stream().filter(c -> c.state().isOf(Blocks.SEA_LANTERN)).findFirst().orElseThrow().pos();
            ctx.assertTrue(body.setLocalBlock(light, Blocks.AIR.getDefaultState()) && body.getLocalBlock(light).isAir(),
                    "boarding crew can salvage actual illuminated material");
        } finally {
            body.discard();
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "orbital-belt")
    public void onlyTheIntactDockHasAWorkingPhysicalLaser(TestContext ctx) {
        var world = ctx.getWorld();
        var origin = Vec3d.ofCenter(ctx.getAbsolutePos(new BlockPos(4, 18, 4)));
        var layouts = new HashSet<Set<BlockPos>>();
        for (var sector : OrbitalBeltSector.values()) {
            var cells = sector.boardingModule();
            ctx.assertTrue(layouts.add(cells.stream().map(BlockBodyEntity.Cell::pos).collect(Collectors.toSet())),
                    "every boarding site has its own hull silhouette");
            for (var cell : cells) {
                double far = Vec3d.ofCenter(cell.pos()).length() + Math.sqrt(3) / 2;
                ctx.assertTrue(far + 1.5 < OrbitalBeltSector.ADMISSION_REACH, "admission includes the rotated hull and its motion halo");
            }
            var body = BlockBodyEntity.createLocal(world, cells, origin, Quat.IDENTITY, new Vec3d(0, 0, 1),
                    Vec3d.ZERO, sector.initial(world.getSeed()).id());
            try {
                var laser = new BlockPos(0, 1, 5);
                if (sector == OrbitalBeltSector.LASER_DOCK) {
                    ctx.assertTrue(body.getLocalBlock(new BlockPos(0, 1, 0)).isOf(ModWorldBlocks.SHIP_CONTROL_CORE), "real ship core");
                    ctx.assertTrue(body.cells().stream().filter(c -> c.state().isOf(ModWorldBlocks.SHIP_THRUSTER)).count() == 4, "four fitted pods");
                    ctx.assertTrue(BodyMountedWeapons.locallyControlled(body, laser), "the installed lever actuates this laser");
                    var shot = MountedWeaponEmitter.emit(body, body, laser);
                    ctx.assertTrue(shot != null && shot.getOwnerEntity() == body, "the intact boarding deck fires its actual mounted gun");
                    shot.discard();
                    ctx.assertTrue(body.setLocalBlock(laser.up(), Blocks.AIR.getDefaultState()), "crew can disconnect the switch");
                    ctx.assertTrue(body.setLocalBlock(laser, Blocks.AIR.getDefaultState()), "boarding crew can dismantle the gun");
                    ctx.assertTrue(MountedWeaponEmitter.emit(body, body, laser) == null, "removed laser stops firing");
                } else {
                    ctx.assertTrue(body.cells().stream().noneMatch(c -> c.state().isOf(ModWorldBlocks.SHIP_CONTROL_CORE)
                            || BodyMountedWeapons.isWeapon(c.state())), "derelicts have neither working core nor weapon");
                }
            } finally {
                body.discard();
            }
        }
        ctx.complete();
    }
}
