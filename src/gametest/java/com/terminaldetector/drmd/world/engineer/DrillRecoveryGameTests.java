package com.terminaldetector.drmd.world.engineer;

import com.mojang.authlib.GameProfile;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.UUID;
import java.util.function.Consumer;

@GameTestPrefix("drmd.drillrecoverygametests")
public final class DrillRecoveryGameTests {
    @GameTest(templateName="drmd:collapse_lab",batchId="drill-recovery",tickLimit=100)
    public void rejectedStackSurvivesSaveAndReturnsOnce(TestContext c) {
        var world = c.getWorld();
        var pos = c.getAbsolutePos(new BlockPos(12,8,12));
        var point = Vec3d.ofCenter(pos);
        var playerProfile = new GameProfile(UUID.randomUUID(),"drill-recovery");
        var player = new ServerPlayerEntity(world.getServer(),world,playerProfile,
                ConnectedClientData.createDefault(playerProfile,false).syncedOptions());
        player.setPosition(point.add(0,0,2));
        for (int i=0;i<36;i++) player.getInventory().setStack(i,new ItemStack(Items.DIRT,64));
        world.setBlockState(pos,Blocks.STONE.getDefaultState(),2);
        int[] cancelled = {0};
        Consumer<EntityJoinLevelEvent> veto = event -> {
            if (event.getEntity() instanceof ItemEntity item && item.squaredDistanceTo(point)<.01
                    && item.getStack().isOf(Items.COBBLESTONE)) {
                cancelled[0]++;
                event.setCanceled(true);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(veto);
        try (var drops = new HeavyDrillDrops(world,player,point)) {
            c.assertTrue(drops.breakBlock(pos),"cut committed before output veto");
        } finally {
            MinecraftForge.EVENT_BUS.unregister(veto);
            player.discard();
        }
        c.assertTrue(cancelled[0]==1,"Forge cancelled one item");
        var registry = world.getRegistryManager();
        var saved = DrillRecovery.get(world).writeNbt(new NbtCompound(),registry);
        c.assertTrue(saved.getList("pending",10).size()==1,"one pending stack");
        world.getPersistentStateManager().set("drmd_drill_recovery",DrillRecovery.read(saved,registry));
        // Give the drop a floor so it stays in range through a second retry period.
        // ItemEntity has random horizontal velocity. A one-block floor lets
        // some seeds fall through the bottom of the test fixture before tick 43.
        for (var floor : BlockPos.iterate(pos.add(-5,-1,-5),pos.add(5,-1,5)))
            world.setBlockState(floor,Blocks.BEDROCK.getDefaultState(),2);
        c.waitAndRun(43,()->{
            var items=world.getEntitiesByClass(ItemEntity.class,new Box(pos).expand(6),i->i.getStack().isOf(Items.COBBLESTONE));
            c.assertTrue(items.size()==1 && items.getFirst().getStack().getCount()==1,"exactly one recovered item, got "+items.size()+" queue "+DrillRecovery.get(world).writeNbt(new NbtCompound(),registry));
            c.assertTrue(DrillRecovery.get(world).writeNbt(new NbtCompound(),registry).getList("pending",10).isEmpty(),"queue drained");
            items.forEach(ItemEntity::discard);
            c.complete();
        });
    }
}
