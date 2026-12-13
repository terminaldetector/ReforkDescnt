package com.terminaldetector.drmd;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.RubblePile;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroStore;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.List;

@GameTestPrefix("drmd.supportlossgametests")
public final class RubbleGameTests {
    private static BlockBodyEntity drop(ServerWorld world, BlockPos at, double height, long mask) {
        var cell = new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.BRICKS.getDefaultState(),
                new CellSnapshot(mask, 10, 73));
        var body = BlockBodyEntity.createLocal(world, List.of(cell), Vec3d.of(at).add(0, height, 0));
        body.setPhysicsGravity(true);
        return body;
    }

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE, batchId="hyrender-rubble", tickLimit=1650)
    public void sleepingShardsMergePersistAndWakeWhenUnsupported(TestContext c) {
        var world = c.getWorld();
        var at = new BlockPos(-9, 251, 1536087);
        var area = new Box(at).expand(3);
        var chunks = AiFixtureChunks.request(world, at, 1);
        var falling = new BlockBodyEntity[2];
        long[] phase = {-1};
        c.runAtEveryTick(() -> {
            try {
                world.resetIdleTimeout();
                c.assertTrue(c.getTick() < 1640, "waiting for falling brickwork and loss of support");
                if (!chunks.entityTicking(at)) return;
                if (falling[0] == null) {
                    world.setBlockState(at.down(), Blocks.BEDROCK.getDefaultState(), 2);
                    falling[0] = drop(world, at, .01, 0xffffL);
                    phase[0] = world.getTime();
                    return;
                }
                long elapsed = world.getTime() - phase[0];
                if (phase[0] >= 0 && elapsed > 180) {
                    var stuck = falling[1] == null ? falling[0] : falling[1];
                    c.assertTrue(false,"Shard " + (falling[1] == null ? 1 : 2) + " remained mobile at " + stuck.physicsCentre() + " v="
                            + stuck.physicsVelocity() + " spin=" + stuck.physicsAngularVelocity());
                }
                if (falling[1] == null) {
                    if (!falling[0].isRemoved()) return;
                    c.assertTrue(elapsed >= 39 && world.getBlockEntity(at) instanceof CarvedBlockEntity pile
                            && pile.rubble() && pile.mask() == RubblePile.combine(0, 0xffffL), "first settled pile");
                    falling[1] = drop(world, at, .51, 0x660L);
                    phase[0] = world.getTime();
                    return;
                }
                long expected = RubblePile.combine(RubblePile.combine(0, 0xffffL), 0x660L);
                if (phase[0] >= 0) {
                    if (!falling[1].isRemoved()) return;
                    var pile = (CarvedBlockEntity) world.getBlockEntity(at);
                    c.assertTrue(pile != null && pile.rubble() && pile.mask() == expected
                            && MicroStore.get(world).mask(at) == expected, "one owner for all twenty quarter cells");
                    var state = world.getBlockState(at);
                    var saved = pile.createNbt(world.getRegistryManager());
                    world.setBlockState(at, Blocks.AIR.getDefaultState(), 2);
                    world.setBlockState(at, state, 2);
                    var loaded = (CarvedBlockEntity) world.getBlockEntity(at);
                    loaded.read(saved, world.getRegistryManager());
                    c.assertTrue(loaded.rubble() && loaded.mask() == expected && loaded.source().isOf(Blocks.BRICKS)
                            && !loaded.appendRubble(world, pile.geometry(), loaded.source(), 1)
                            && !loaded.appendRubble(world, loaded.geometry(), Blocks.STONE.getDefaultState(), 1),
                            "reload keeps material and rejects stale and mixed appends");
                    var shape = state.getCollisionShape(world, at);
                    c.assertTrue(Math.abs(shape.getBoundingBox().maxY - .5) < 1e-6, "half-height crest");
                    world.setBlockState(at.down(), Blocks.AIR.getDefaultState(), 3);
                    phase[0] = -1;
                    return;
                }
                if (!world.getBlockState(at).isAir()) return;
                var bodies = world.getEntitiesByClass(BlockBodyEntity.class, area, Entity::isAlive);
                c.assertTrue(bodies.size() == 1 && bodies.getFirst().localCut(BlockPos.ORIGIN).mask() == expected
                        && Math.abs(bodies.getFirst().physicsMass() - 20.0/64) < 1e-8
                        && world.getEntitiesByClass(ItemEntity.class, area, Entity::isAlive).isEmpty(),
                        "support loss returns the pile to one body without drops");
                System.out.println("HYRENDER_RUBBLE_PASS merged=20/64 collision=true reload=true wake=true drops=0");
                bodies.getFirst().discard();
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                for (var body : world.getEntitiesByClass(BlockBodyEntity.class, area, Entity::isAlive)) body.discard();
                chunks.close();
                throw failure;
            }
        });
    }
}
