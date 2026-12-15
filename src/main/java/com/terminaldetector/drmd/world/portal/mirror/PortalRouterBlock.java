package com.terminaldetector.drmd.world.portal.mirror;

import com.mojang.serialization.MapCodec;
import com.terminaldetector.drmd.entity.ModBlockEntities;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.portal.gun.PortalPlacementPolicy;
import com.terminaldetector.drmd.world.portal.mirror.PortalNetwork.Node;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.*;

/** Program by visiting the hub and each exit, then install or use a router. The
 * unfinished selection belongs to the player session, never to client item NBT. */
public final class PortalRouterBlock extends BlockWithEntity {
    private static final MapCodec<PortalRouterBlock> CODEC = createCodec(PortalRouterBlock::new);
    private static final int MAX_EXITS = 32;
    private record Draft(RegistryKey<World> world, List<Node> points) {}
    private static final Map<ServerPlayerEntity, Draft> DRAFTS = new WeakHashMap<>();

    public PortalRouterBlock(Settings settings) { super(settings); }
    @Override protected MapCodec<PortalRouterBlock> getCodec() { return CODEC; }
    @Override protected BlockRenderType getRenderType(BlockState state) { return BlockRenderType.MODEL; }
    @Override public BlockEntity createBlockEntity(BlockPos at, BlockState state) { return new Router(at, state); }

    @Override public void appendTooltip(ItemStack stack, Item.TooltipContext context, List<Text> lines, TooltipType type) {
        super.appendTooltip(stack, context, lines, type);
        lines.add(Text.translatable("tooltip.drmd.portal_router.program", MAX_EXITS));
        lines.add(Text.translatable("tooltip.drmd.portal_router.use"));
        lines.add(Text.translatable("tooltip.drmd.portal_router.off"));
    }

    private static void feedback(ServerPlayerEntity player, String key, Object... args) {
        player.sendMessage(Text.translatable("message.drmd.portal.router." + key, args), true);
    }

    static boolean cancel(ServerPlayerEntity player) { return DRAFTS.remove(player) != null; }

    static void record(ServerWorld world, ServerPlayerEntity player, BlockPos pos, BlockHitResult hit) {
        if (!world.getServer().isOnThread() || !player.getMainHandStack().isOf(ModWorldBlocks.PORTAL_ROUTER.asItem())
                || !StaticPortalActivation.hitAllowed(world, player, pos, hit)) {
            feedback(player, "denied");
            return;
        }
        var state = WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        if (state == null || !(state.getBlock() instanceof PortalPanelBlock)
                || state.get(PortalPanelBlock.CHANNEL) != 0 || state.get(PortalPanelBlock.LINKED)
                || !(world.getBlockEntity(pos) instanceof PortalPanelBlockEntity panel)
                || !panel.ordinaryPanel() || panel.isLinked() || panel.networkLinked()
                || panel.getLinkPartnerPos() != null || panel.getLinkPartnerDim() != null) {
            feedback(player, "busy");
            return;
        }
        var node = Node.capture(panel, state);
        if (!StaticPortalActivation.allowed(player, node.bounds())) {
            feedback(player, "denied");
            return;
        }
        StaticPortalActivation.cancel(player);
        PortalTileLink.cancel(player);
        var draft = DRAFTS.get(player);
        if (draft == null || !draft.world.equals(world.getRegistryKey())) {
            draft = new Draft(world.getRegistryKey(), new ArrayList<>());
            DRAFTS.put(player, draft);
        }
        var points = draft.points;
        if (!points.contains(node)) {
            if (points.size() > MAX_EXITS) { feedback(player, "full", MAX_EXITS); return; }
            for (var point : points) {
                if (!node.compatible(point)) { feedback(player, "size"); return; }
            }
            points.add(node);
        }
        if (points.size() == 1) feedback(player, "hub", pos.toShortString());
        else feedback(player, "recorded", points.size() - 1, pos.toShortString());
    }

    @Override public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (world instanceof ServerWorld server && placer instanceof ServerPlayerEntity player
                && server.getBlockEntity(pos) instanceof Router router) {
            router.owner = player.getUuid();
            router.id = UUID.randomUUID();
            router.points = List.of();
            router.selected = 0;
            router.markDirty();
            router.use(server, player);
        }
    }

    @Override protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        var hand = player.getMainHandStack();
        if (!hand.isEmpty() && !hand.isOf(ModWorldBlocks.PORTAL_ROUTER.asItem())) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        if (world instanceof ServerWorld server && player instanceof ServerPlayerEntity actor
                && StaticPortalActivation.hitAllowed(server, actor, pos, hit)
                && server.getBlockEntity(pos) instanceof Router router) router.use(server, actor);
        return ActionResult.CONSUME;
    }

    @Override protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (!next.isOf(this) && world instanceof ServerWorld server && world.getBlockEntity(pos) instanceof Router router)
            PortalNetwork.get(server).disconnect(server, router.id);
        super.onStateReplaced(state, world, pos, next, moved);
    }

    public static final class Router extends BlockEntity {
        private UUID id = UUID.randomUUID();
        private UUID owner;
        private List<Node> points = List.of();
        private int selected;

        public Router(BlockPos pos, BlockState state) { super(ModBlockEntities.PORTAL_ROUTER, pos, state); }
        @Override public boolean copyItemDataRequiresOperator() { return true; }

        private void use(ServerWorld world, ServerPlayerEntity player) {
            if (player.getServerWorld() != world || !PortalPlacementPolicy.allowed(player, pos)
                    || !player.canModifyAt(world, pos) || !player.canInteractWithBlockAt(pos, 0)
                    || owner != null && !owner.equals(player.getUuid())) {
                feedback(player, "denied");
                return;
            }
            var network = PortalNetwork.get(world);
            if (player.isSneaking()) {
                if (cancel(player)) feedback(player, "reset");
                else if (network.switchPair(player, id, null, null)) {
                    selected = 0;
                    markDirty();
                    feedback(player, "off");
                } else feedback(player, "denied");
                return;
            }
            var draft = DRAFTS.get(player);
            if (draft != null && !draft.world.equals(world.getRegistryKey())) { feedback(player, "dimension"); return; }
            var program = draft != null ? draft.points : points;
            if (program.size() < 2) { feedback(player, "empty"); return; }
            // A missing or occupied exit must not strand the controller on that slot.
            int count = program.size() - 1;
            int cursor = draft == null ? selected : 0;
            for (int offset = 0; offset < count; offset++) {
                int next = 1 + (cursor + offset) % count;
                Node exit = program.get(next);
                if (!network.switchPair(player, id, program.getFirst(), exit)) continue;
                owner = player.getUuid();
                points = List.copyOf(program);
                selected = next;
                markDirty();
                DRAFTS.remove(player);
                feedback(player, "active", next, count, exit.pos().toShortString());
                world.playSound(null, pos, SoundEvents.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.BLOCKS, .7f, 1.2f);
                return;
            }
            feedback(player, "unavailable");
        }

        @Override protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
            super.writeNbt(nbt, lookup);
            nbt.putUuid("controller", id);
            nbt.putIntArray("anchor", new int[]{pos.getX(), pos.getY(), pos.getZ()});
            if (owner != null) nbt.putUuid("owner", owner);
            nbt.putInt("selected", selected);
            var members = new NbtList();
            for (var point : points) members.add(point.save());
            nbt.put("points", members);
        }

        @Override protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
            super.readNbt(nbt, lookup);
            id = UUID.randomUUID();
            owner = null;
            points = List.of();
            selected = 0;
            var at = nbt.getIntArray("anchor");
            if (at.length != 3 || at[0] != pos.getX() || at[1] != pos.getY() || at[2] != pos.getZ()
                    || !nbt.containsUuid("controller") || !nbt.containsUuid("owner")) return;
            id = nbt.getUuid("controller");
            owner = nbt.getUuid("owner");
            var members = nbt.getList("points", NbtElement.COMPOUND_TYPE);
            if (members.size() < 2 || members.size() > MAX_EXITS + 1) return;
            var saved = new ArrayList<Node>();
            for (int i = 0; i < members.size(); i++) {
                var node = Node.read(members.getCompound(i));
                if (node == null || saved.stream().anyMatch(other -> !node.compatible(other))) return;
                saved.add(node);
            }
            points = List.copyOf(saved);
            int slot = nbt.getInt("selected");
            if (slot > 0 && slot < points.size()) selected = slot;
        }
    }
}
