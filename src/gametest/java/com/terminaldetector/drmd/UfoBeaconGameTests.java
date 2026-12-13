package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.mega.SkyUfoBeaconItem;
import com.terminaldetector.drmd.world.mega.SkyUfoEntity;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.HashSet;
import java.util.UUID;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class UfoBeaconGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE, batchId="ufo-beacon", tickLimit=340)
    public void onlySneakingOptsCreativePlayerIntoRealCarrierFire(TestContext c) {
        var world = c.getWorld();
        var centre = c.getAbsolutePos(new BlockPos(606000, 178, 65000));
        var chunks = new AiFixtureChunks(world, centre, 3);
        c.runAtEveryTick(new Runnable() {
            ServerPlayerEntity player;
            SkyUfoEntity ship;
            int waiting, age;
            boolean training;

            @Override public void run() {
                try {
                    world.resetIdleTimeout();
                    if (player == null) {
                        if (!chunks.entityTicking(centre, centre.south(24), centre.north(32))) {
                            c.assertTrue(++waiting < 80, "beacon test columns are not ticking");
                            return;
                        }
                        player = c.createMockCreativeServerPlayerInWorld();
                        player.setPosition(Vec3d.ofCenter(centre.south(24).down(14)));
                        player.setYaw(180);
                        player.setNoGravity(true);
                        player.setVelocity(Vec3d.ZERO);
                        DescentPlayerData.get(player).setEnabled(false);
                        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.SKY_UFO_BEACON));
                        player.changeGameMode(GameMode.SURVIVAL);
                        c.assertTrue(!use(), "Survival cannot use the creative beacon");
                        player.changeGameMode(GameMode.CREATIVE);
                        c.assertTrue(player.interactionManager.getGameMode() == GameMode.CREATIVE, "server Creative mode");
                        var edge = SkyUfoBeaconItem.spawnOrigin(player).add(11, 5, -11);
                        var previous = world.getBlockState(edge);
                        try {
                            world.setBlockState(edge, Blocks.BEDROCK.getDefaultState(), 2);
                            c.assertTrue(!use(), "even a blocked top corner prevents placement");
                        } finally {
                            world.setBlockState(edge, previous, 2);
                        }
                        launch(false);
                        return;
                    }
                    age++;
                    boolean shot = !world.getEntitiesByClass(ProjectileEntity.class, ship.getBoundingBox().expand(96), p -> {
                        var data = p.writeNbt(new NbtCompound());
                        return data.containsUuid("owner") && ship.getUuid().equals(data.getUuid("owner"));
                    }).isEmpty();
                    if (!training) {
                        c.assertTrue(!shot && ship.autonomousTarget().isEmpty(), "ordinary use ignores Creative");
                        if (age == 45) {
                            c.assertTrue(ship.hasPoweredReactor(), "ordinary beacon creates a live BlockBody");
                            removeShip();
                            player.getItemCooldownManager().remove(ModItems.SKY_UFO_BEACON);
                            launch(true);
                        }
                    } else if (shot) {
                        c.assertTrue(ship.autonomousTarget().orElse(null) == player, "shot belongs to the opted-in encounter");
                        close();
                        c.complete();
                    } else c.assertTrue(age < 200, "no hull-owned projectile in the training encounter");
                } catch (Throwable failure) {
                    close();
                    throw failure;
                }
            }

            private boolean use() {
                return player.getMainHandStack().use(world, player, Hand.MAIN_HAND).getResult().isAccepted();
            }

            private void launch(boolean optIn) {
                training = optIn;
                age = 0;
                player.setSneaking(optIn);
                var origin = SkyUfoBeaconItem.spawnOrigin(player);
                c.assertTrue(use(), "beacon use in open sky, sneaking=" + optIn);
                var ships = world.getEntitiesByClass(SkyUfoEntity.class, new Box(origin), e -> e.isAlive());
                c.assertTrue(ships.size() == 1, "exactly one real UFO at the beacon origin");
                ship = ships.getFirst();
                c.assertTrue(ship.autopilotEnabled() && !use(), "autopilot enabled and duplicate use suppressed");
                player.setSneaking(false);
            }

            private void removeShip() {
                if (ship == null) return;
                var ids = new HashSet<UUID>();
                ids.add(ship.getUuid());
                var swarm = ship.writeNbt(new NbtCompound()).getList("swarm", NbtElement.COMPOUND_TYPE);
                for (int i = 0; i < swarm.size(); i++)
                    if (swarm.getCompound(i).containsUuid("id")) ids.add(swarm.getCompound(i).getUuid("id"));
                for (var shot : world.getEntitiesByClass(ProjectileEntity.class, ship.getBoundingBox().expand(128),
                        p -> p.getOwnerEntity() != null && ids.contains(p.getOwnerEntity().getUuid()))) shot.discard();
                for (var id : ids) {
                    var entity = world.getEntity(id);
                    if (entity != null) entity.discard();
                }
                ship = null;
            }

            private void close() {
                removeShip();
                if (player != null) player.discard();
                chunks.close();
            }
        });
    }
}
