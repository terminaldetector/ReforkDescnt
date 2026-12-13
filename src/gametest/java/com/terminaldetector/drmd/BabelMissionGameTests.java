package com.terminaldetector.drmd;

import com.mojang.authlib.GameProfile;
import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.babel.BabelSystem;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class BabelMissionGameTests {
    private static final BlockPos RELAY = new BlockPos(1424001,82,1424001);
    private static final BlockPos A = RELAY.add(-9,128,-150);
    private static final BlockPos B = RELAY.add(-1,128,-14);

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "babel-mission", tickLimit = 140)
    public void twoTerminalsSharePowerButNotPersonalRewards(TestContext c) {
        var world = c.getWorld();
        var near = new AiFixtureChunks(world,RELAY,1);
        var far = new AiFixtureChunks(world,A,0);
        c.runAtEveryTick(new Runnable() {
            int waiting;
            @Override public void run() {
                world.resetIdleTimeout();
                if ((!near.entityTicking(RELAY,B) || !far.entityTicking(A)) && ++waiting < 120) return;
                try (near; far) {
                    c.assertTrue(waiting < 120, "relay and both terminal columns must tick");
                    try {
                        world.setBlockState(RELAY,Blocks.AIR.getDefaultState(),2);
                        world.setBlockState(RELAY,ModBlocks.BABEL_RELAY.getDefaultState(),2);
                        world.setBlockState(A,ModBlocks.BABEL_TERMINAL.getDefaultState(),2);
                        world.setBlockState(B,ModBlocks.BABEL_TERMINAL.getDefaultState(),2);
                        c.assertTrue(BabelSystem.bind(world,RELAY),"bind actual Babel station");
                        try (var first = connect(c,"babel-first"); var second = connect(c,"babel-second")) {
                            mission(c,first.player,second.player);
                        }
                    } finally {
                        for (var pos : new BlockPos[]{A,B,RELAY}) world.setBlockState(pos,Blocks.AIR.getDefaultState(),2);
                    }
                }
                System.out.println("BABEL_MISSION_PASS survival=2 rewards=2 terminals=2 service=true replaced=true");
                c.complete();
            }
        });
    }

    private static void mission(TestContext c, ServerPlayerEntity first, ServerPlayerEntity second) {
        var world = c.getWorld();
        first.setPosition(Vec3d.ofBottomCenter(RELAY.south()));
        c.assertTrue(!BabelSystem.repair(first,RELAY) && !BabelSystem.view(first).powered(),
                "empty hand cannot restore the station");
        repair(c,first);
        var early = BabelSystem.view(first);
        c.assertTrue(early.available() && early.powered() && early.repaired() && !early.informed()
                && !early.claimed() && modules(first)==0,"personal repair before any conversation");
        c.assertTrue(early.equals(BabelSystem.view(first)),"reading the journal is side-effect free");
        c.assertTrue(!BabelSystem.view(second).seen() && !BabelSystem.view(second).powered(),
                "journal hides global power from an uninformed visitor");
        terminal(first,B);
        rewarded(c,first);
        terminal(first,A);
        rewarded(c,first);

        terminal(second,A);
        var visitor = BabelSystem.view(second);
        c.assertTrue(visitor.informed() && visitor.powered() && !visitor.repaired() && !visitor.claimed()
                && modules(second)==0,"a second visitor learns of the active station without inheriting credit");
        repair(c,second);
        c.assertTrue(BabelSystem.view(first).powered(),"service must not turn off the shared station");
        var bag = second.getInventory();
        for (int i=0; i<bag.main.size(); ++i) bag.setStack(i,new ItemStack(Items.STONE,64));
        terminal(second,A);
        c.assertTrue(!BabelSystem.view(second).claimed() && modules(second)==0,
                "a full inventory must defer the reward without forfeiting it");
        bag.setStack(5,ItemStack.EMPTY);
        terminal(second,A);
        rewarded(c,second);

        world.setBlockState(RELAY,Blocks.AIR.getDefaultState(),2);
        c.assertTrue(!BabelSystem.view(first).powered() && !BabelSystem.view(second).powered(),
                "breaking the actual relay removes power for both players");
        terminal(first,B);
        c.assertTrue(world.isAir(RELAY) && !BabelSystem.view(first).powered(),"journal cannot respawn a lost relay");
        world.setBlockState(RELAY,ModBlocks.BABEL_RELAY.getDefaultState(),2);
        repair(c,first);
        terminal(first,A);
        terminal(first,B);
        terminal(second,B);
        rewarded(c,first);
        rewarded(c,second);
        for (var panel : new BlockPos[]{A,B,RELAY})
            c.assertTrue(world.getEntitiesByClass(ItemEntity.class,new Box(panel).expand(4),
                    e -> e.getStack().isOf(ModItems.SURVEY_MAP_MODULE)).isEmpty(),"no duplicate reward drops");
    }

    private static void repair(TestContext c, ServerPlayerEntity player) {
        player.setPosition(Vec3d.ofBottomCenter(RELAY.south()));
        var inventory = player.getInventory();
        int slot = inventory.getEmptySlot();
        c.assertTrue(slot >= 0 && slot < 9,"free hotbar slot for one ingot");
        inventory.selectedSlot = slot;
        player.setStackInHand(Hand.MAIN_HAND,new ItemStack(Items.COPPER_INGOT));
        c.assertTrue(BabelSystem.repair(player,RELAY) && inventory.count(Items.COPPER_INGOT)==0
                && c.getWorld().getBlockState(RELAY).get(Properties.POWERED),"one ingot powers or services the real relay");
    }

    private static void terminal(ServerPlayerEntity player, BlockPos panel) {
        player.setPosition(Vec3d.ofBottomCenter(panel.south()));
        var world = player.getServerWorld();
        var hit = new BlockHitResult(Vec3d.ofCenter(panel).add(0,0,.5),Direction.SOUTH,panel,false);
        world.getBlockState(panel).onUse(world,player,hit);
    }

    private static int modules(ServerPlayerEntity player) {
        return player.getInventory().count(ModItems.SURVEY_MAP_MODULE);
    }

    private static void rewarded(TestContext c, ServerPlayerEntity player) {
        var view = BabelSystem.view(player);
        c.assertTrue(view.informed() && view.repaired() && view.claimed() && modules(player)==1,
                "exactly one personal module for "+player.getName().getString());
    }

    // TestContext's creative player always returns true from isCreative(), even after a game-mode switch.
    private record Participant(ServerPlayerEntity player, EmbeddedChannel channel) implements AutoCloseable {
        @Override public void close() {
            try { player.getServer().getPlayerManager().remove(player); }
            finally { player.discard(); channel.finishAndReleaseAll(); }
        }
    }

    private static Participant connect(TestContext c, String name) {
        ServerWorld world = c.getWorld();
        var data = ConnectedClientData.createDefault(new GameProfile(UUID.randomUUID(),name),false);
        var player = new ServerPlayerEntity(world.getServer(),world,data.gameProfile(),data.syncedOptions());
        var connection = new ClientConnection(NetworkSide.SERVERBOUND);
        var participant = new Participant(player,new EmbeddedChannel(connection));
        try {
            world.getServer().getPlayerManager().onPlayerConnect(connection,player,data);
            player.changeGameMode(GameMode.SURVIVAL);
            player.getInventory().clear();
            DescentPlayerData.get(player).setEnabled(false);
            c.assertTrue(!player.isCreative() && player.interactionManager.getGameMode()==GameMode.SURVIVAL,
                    "real Survival inventory and costs");
            return participant;
        } catch (Throwable failure) {
            participant.close();
            throw failure;
        }
    }
}
