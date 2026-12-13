package com.terminaldetector.drmd.world.enclave;

import com.mojang.authlib.GameProfile;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.network.IntelSync;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.event.TerrainImpactRecord;
import com.terminaldetector.drmd.world.event.WorldEventState;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.TestContext;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.List;
import java.util.UUID;

/** Exercise the actual contact, physical damage and server tick, without injecting a report. */
public final class OrbitalSurveyFixture implements AutoCloseable {
    private final TestContext c;
    private final ServerWorld world;
    private final BlockPos herald, ground;
    private final UUID owner = UUID.randomUUID();
    private final EnclaveOrigin origin;
    private ServerPlayerEntity player;
    private EmbeddedChannel channel;
    private FactionMemory memory;
    private long eventId;
    private long contactTick;
    private boolean arrived;

    public OrbitalSurveyFixture(TestContext c, BlockPos herald, BlockPos ground) {
        this.c = c;
        this.world = c.getWorld();
        this.herald = herald;
        this.ground = ground;
        this.origin = EnclaveSite.generate(world.getSeed(), herald).origin;
    }

    public boolean tick() {
        if (player == null) {
            begin();
            return false;
        }
        long elapsed = world.getTime() - contactTick;
        var note = report();
        c.assertTrue(note != null && note.eventId() == eventId && note.target().equals(ground)
                && note.clue().equals("debris"), "contact must describe this exact debris impact");
        if (!arrived) {
            c.assertTrue(!note.inspected() && memory.getRep(owner, origin) == 3,
                    "hearing the story never grants inspection or reputation");
            if (elapsed >= 12) {
                player.setPosition(Vec3d.ofBottomCenter(ground.north(3)));
                arrived = true;
            }
            return false;
        }
        if (elapsed < 38) return false;
        c.assertTrue(note.inspected() && memory.getRep(owner, origin) == 4,
                "visiting the impact over multiple server checks pays one reputation point");
        talk();
        var saved = FactionMemory.fromNbt(memory.writeNbt(new net.minecraft.nbt.NbtCompound(),
                world.getRegistryManager()), world.getRegistryManager());
        var restored = EnclaveReport.view(saved, owner).orbital();
        c.assertTrue(note.equals(restored) && saved.getRep(owner, origin) == 4,
                "returning to the herald and reloading cannot duplicate or reset the award");
        c.assertTrue(EnclaveReport.view(saved, UUID.randomUUID()).orbital() == null,
                "another player's journal stays private");
        System.out.println("ORBITAL_SURVEY_PASS event=" + eventId + " pos=" + ground
                + " cause=debris inspected=true reputation=3->4 reload=true");
        return true;
    }

    private IntelSync.Note report() { return EnclaveReport.view(memory, owner).orbital(); }

    private void begin() {
        world.setBlockState(herald.down(), Blocks.BEDROCK.getDefaultState(), Block.NOTIFY_LISTENERS);
        world.setBlockState(herald, ModWorldBlocks.ENCLAVE_HERALD.getDefaultState(), Block.NOTIFY_LISTENERS);
        world.setBlockState(ground.down(), Blocks.BEDROCK.getDefaultState(), Block.NOTIFY_LISTENERS);
        world.setBlockState(ground, Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
        var data = ConnectedClientData.createDefault(new GameProfile(owner, "impact-surveyor"), false);
        player = new ServerPlayerEntity(world.getServer(), world, data.gameProfile(), data.syncedOptions());
        var connection = new ClientConnection(NetworkSide.SERVERBOUND);
        channel = new EmbeddedChannel(connection);
        world.getServer().getPlayerManager().onPlayerConnect(connection, player, data);
        player.changeGameMode(GameMode.SURVIVAL);
        player.getInventory().clear();
        DescentPlayerData.get(player).setEnabled(false);
        player.setNoGravity(true);
        player.setPosition(Vec3d.ofBottomCenter(herald.north(3)));
        memory = FactionMemory.of(world);
        memory.addRep(owner, origin, 3);
        var cells = List.of(new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.IRON_BLOCK.getDefaultState()));
        var body = BlockBodyEntity.createOrbitalConstruction(world, cells, Vec3d.of(ground).add(0, .8, 0),
                new Vec3d(0, -18, 0), Vec3d.ZERO);
        try {
            body.attributeOrbitalImpact(player);
            body.tick();
            c.assertTrue(world.getBlockEntity(ground) instanceof CarvedBlockEntity, "impact must carve real stone");
            var impact = WorldEventState.get(world).recentImpacts().getLast();
            c.assertTrue(impact.kind() == TerrainImpactRecord.Kind.DEBRIS && impact.body().equals(body.getUuid())
                    && impact.changed().getFirst().equals(ground), "world history must retain the physical origin");
            eventId = impact.id();
        } finally { body.discard(); }
        c.assertTrue(report() == null, "world damage alone is not a conversation");
        for (int i = 0; i < 3 && report() == null; i++) talk();
        contactTick = world.getTime();
    }

    private void talk() {
        player.setPosition(Vec3d.ofBottomCenter(herald.north(2)));
        var hit = new BlockHitResult(Vec3d.ofCenter(herald).add(0, 0, -.5), Direction.NORTH, herald, false);
        world.getBlockState(herald).onUse(world, player, hit);
    }

    @Override public void close() {
        if (channel == null) return;
        try { world.getServer().getPlayerManager().remove(player); }
        finally {
            player.discard();
            channel.finishAndReleaseAll();
            channel = null;
        }
    }
}
