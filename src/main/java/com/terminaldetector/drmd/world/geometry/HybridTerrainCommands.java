package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.micro.BlockDamage;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.command.argument.Vec3ArgumentType;
import net.minecraft.block.Block;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import static net.minecraft.server.command.CommandManager.*;

/** Explicit authoring mode until generators can retain terrain/building provenance. */
public final class HybridTerrainCommands {
    public static final TagKey<Block> ORGANIC_MATERIALS=TagKey.of(RegistryKeys.BLOCK,Identifier.of("drmd","organic_materials"));
    private HybridTerrainCommands() {}
    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher,access,environment) -> {
            var root=literal("d6terrain").requires(source -> source.hasPermissionLevel(2));
            for (String mode:new String[]{"smooth","rigid"}) {
                root.then(literal(mode).then(argument("from",BlockPosArgumentType.blockPos())
                    .then(argument("to",BlockPosArgumentType.blockPos()).executes(ctx -> {
                        try {
                            int count=apply(ctx.getSource().getWorld(),
                                BlockPosArgumentType.getLoadedBlockPos(ctx,"from"),
                                BlockPosArgumentType.getLoadedBlockPos(ctx,"to"),mode.equals("smooth"));
                            ctx.getSource().sendFeedback(() -> Text.literal("Terrain "+mode+": "+count+" blocks changed (unsupported materials skipped)"),false);
                            return count;
                        } catch (IllegalArgumentException e) {
                            ctx.getSource().sendError(Text.literal(e.getMessage())); return 0;
                        }
                    }))));
            }
            var sculpt = literal("sculpt");
            for (boolean restore : new boolean[]{false, true}) {
                sculpt.then(literal(restore ? "restore" : "cut")
                        .then(argument("radius", DoubleArgumentType.doubleArg(SculptBrush.MIN_RADIUS, SculptBrush.MAX_RADIUS))
                                .executes(ctx -> TerrainSculpt.apply(ctx.getSource(), restore,
                                        DoubleArgumentType.getDouble(ctx, "radius"), null))
                                .then(argument("centre", Vec3ArgumentType.vec3(false))
                                        .executes(ctx -> TerrainSculpt.apply(ctx.getSource(), restore,
                                                DoubleArgumentType.getDouble(ctx, "radius"),
                                                Vec3ArgumentType.getVec3(ctx, "centre"))))));
            }
            root.then(sculpt);
            // Inclusive X/Y/Z indices in the existing 4³ lattice. Never expose direct BE writes to a client.
            var cut = argument("cell", BlockPosArgumentType.blockPos());
            var tail = argument("z1", IntegerArgumentType.integer(0, 3)).executes(ctx -> {
                var source = ctx.getSource();
                var world = source.getWorld();
                var pos = BlockPosArgumentType.getLoadedBlockPos(ctx, "cell");
                if (!WorldEditSafety.mayChange(world, pos, source.getEntity())) return 0;
                int x = IntegerArgumentType.getInteger(ctx, "x0"), y = IntegerArgumentType.getInteger(ctx, "y0"),
                        z = IntegerArgumentType.getInteger(ctx, "z0");
                int u = IntegerArgumentType.getInteger(ctx, "x1"), v = IntegerArgumentType.getInteger(ctx, "y1"),
                        w = IntegerArgumentType.getInteger(ctx, "z1");
                long removed = MicroGrid.build((i,j,k) -> between(i,x,u) && between(j,y,v) && between(k,z,w));
                var piece = cut(world,pos,removed);
                if (piece == null) {
                    source.sendError(Text.literal("No change. Select a loaded, carvable block and leave some material."));
                    return 0;
                }
                return inspect(source,piece);
            });
            for (String name : new String[]{"y1","x1","z0","y0","x0"})
                tail = argument(name, IntegerArgumentType.integer(0, 3)).then(tail);
            root.then(literal("cut").then(cut.then(tail)));
            root.then(literal("inspect").then(argument("cell",BlockPosArgumentType.blockPos()).executes(ctx -> {
                var pos = BlockPosArgumentType.getLoadedBlockPos(ctx,"cell");
                var source = ctx.getSource();
                if (!(source.getWorld().getBlockEntity(pos) instanceof CarvedBlockEntity piece)) return 0;
                return inspect(source,piece);
            })));
            dispatcher.register(root);
        });
    }
    private static boolean between(int n, int a, int b) {
        return n >= Math.min(a,b) && n <= Math.max(a,b);
    }

    private static int inspect(net.minecraft.server.command.ServerCommandSource source, CarvedBlockEntity piece) {
        var snapshot = piece.geometry();
        int count = Long.bitCount(snapshot.mask());
        String profile = piece.organic() ? "smooth" : piece.authoredRigid() ? "rigid" : "fracture";
        source.sendFeedback(() -> Text.literal("HyRender · " + profile + " · " + count + "/64 · revision "
                + snapshot.revision() + " · " + piece.getPos().toShortString() + " · "
                + Registries.BLOCK.getId(piece.source().getBlock())), false);
        return count;
    }

    private static CarvedBlockEntity cut(ServerWorld world, BlockPos pos, long removed) {
        var state = world.getBlockState(pos);
        if (!BlockDamage.isDamageable(world,pos,state)) return null;
        var piece = world.getBlockEntity(pos) instanceof CarvedBlockEntity c ? c : null;
        long before = piece == null ? MicroGrid.FULL : piece.mask();
        if ((before & removed) == 0 || (before & ~removed) == 0) return null;
        if (piece == null) piece = CarvedBlock.replace(world,pos,state,MicroGrid.FULL);
        if (piece == null || piece.thermalReadOnly()) return null;
        var snapshot = piece.geometry();
        if (!piece.submit(new EditRequest(snapshot.nextOperation(),snapshot.revision(),removed,0))) return null;
        world.getChunkManager().getLightingProvider().checkBlock(pos);
        return piece;
    }

    public static int apply(ServerWorld world,BlockPos from,BlockPos to,boolean organic) {
        if (!com.terminaldetector.drmd.world.access.CubicAvailability.onWorldThread(world))
            throw new IllegalArgumentException("Terrain authoring requires the world owner thread");
        long dx=Math.abs((long)from.getX()-to.getX())+1,dy=Math.abs((long)from.getY()-to.getY())+1,dz=Math.abs((long)from.getZ()-to.getZ())+1;
        if (dx>4096 || dy>4096 || dz>4096 || dx*dy*dz>4096)
            throw new IllegalArgumentException("Select at most 4096 blocks per operation");
        for (BlockPos p:BlockPos.iterate(from,to)) {
            if (world.isOutOfHeightLimit(p) || !world.getWorldBorder().contains(p)
                || !com.terminaldetector.drmd.world.edit.WorldEditSafety.neighbourhoodLoaded(world,p)
                || com.terminaldetector.drmd.world.access.WorldAccess.of(world).readIfLoaded(p).isEmpty())
                throw new IllegalArgumentException("The entire selection must be loaded and inside the current world height");
        }
        int changed=0;
        for (BlockPos cursor:BlockPos.iterate(from,to)) {
            BlockPos p=cursor.toImmutable();var state=world.getBlockState(p);
            var existing=world.getBlockEntity(p) instanceof CarvedBlockEntity c?c:null;
            var source=existing==null?OrganicMaterials.materialSource(state):existing.source();
            boolean intactCell=state.getFluidState().isEmpty()
                && (existing==null || existing.mask()==MicroGrid.FULL && existing.thermal()==null && !existing.thermalReadOnly());
            if (!organic) {
                if (state.getBlock() instanceof RigidTerrainBlock) continue;
                var rigid=OrganicMaterials.rigid(source);
                if (rigid!=null && intactCell) {
                    if (world.setBlockState(p,rigid,Block.NOTIFY_ALL)) changed++;
                } else if (existing!=null && (rigid!=null || existing.naturalSurface() || CarvedBlock.rigidMaterial(source))
                        && existing.authorSurface(false)) {
                    changed++;
                }
                continue;
            }
            if (state.getBlock() instanceof OrganicBlock) continue;
            if (!source.isIn(ORGANIC_MATERIALS) || !source.isOpaque() || !source.getFluidState().isEmpty()) continue;
            var intact=OrganicMaterials.intact(source);
            if (intact!=null && intactCell) {
                if (existing==null && !BlockDamage.isDamageable(world,p,state)) continue;
                if(world.setBlockState(p,intact,Block.NOTIFY_ALL))changed++;
                continue;
            }
            if (existing!=null && existing.naturalSurface()) continue;
            if (existing==null) {
                if (!BlockDamage.isDamageable(world,p,state)) continue;
                existing=CarvedBlock.replace(world,p,state,MicroGrid.FULL);
            }
            if (existing!=null) {
                existing.authorSurface(true);
                changed++;
            }
        }
        return changed;
    }
}
