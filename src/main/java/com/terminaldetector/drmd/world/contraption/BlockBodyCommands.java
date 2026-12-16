package com.terminaldetector.drmd.world.contraption;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.registry.Registries;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import static net.minecraft.server.command.CommandManager.*;

/** Operator-only laboratory commands; no blocks are removed until the complete selection validates. */
public final class BlockBodyCommands {
    private BlockBodyCommands() {}
    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> {
            var root = literal("d6body").requires(source -> source.hasPermissionLevel(2));
            var heavy=literal("heavy_operator");
            heavy.then(argument("at",BlockPosArgumentType.blockPos()).executes(ctx->{
                try{
                    var at=BlockPosArgumentType.getLoadedBlockPos(ctx,"at");
                    var operator=com.terminaldetector.drmd.world.contraption.mechanism.HeavyOperatorSystem.assemble(ctx.getSource().getWorld(),net.minecraft.util.math.Vec3d.of(at),
                        com.terminaldetector.drmd.client.portal.PortalTransform.Quat.IDENTITY,net.minecraft.util.math.Vec3d.ZERO,net.minecraft.util.math.Vec3d.ZERO);
                    ctx.getSource().sendFeedback(()->Text.literal("Heavy operator "+operator.base().getUuid()+": three physical bodies, laser and shoulder rockets"),false);return 1;
                }catch(IllegalArgumentException|IllegalStateException e){return error(ctx,e);}
            }));
            heavy.then(literal("bind").then(argument("base",EntityArgumentType.entity()).then(argument("yaw",EntityArgumentType.entity()).then(argument("barrel",EntityArgumentType.entity()).executes(ctx->{
                if(!(EntityArgumentType.getEntity(ctx,"base") instanceof BlockBodyEntity base)||!(EntityArgumentType.getEntity(ctx,"yaw") instanceof BlockBodyEntity yaw)||!(EntityArgumentType.getEntity(ctx,"barrel") instanceof BlockBodyEntity barrel))return 0;
                return com.terminaldetector.drmd.world.contraption.mechanism.HeavyOperatorSystem.bind(ctx.getSource().getWorld(),new com.terminaldetector.drmd.world.contraption.mechanism.HeavyOperatorSystem.Assembly(base,yaw,barrel))?1:0;
            })))));
            root.then(heavy);
            root.then(literal("recheck").then(argument("at",BlockPosArgumentType.blockPos()).executes(ctx->{
                var at = BlockPosArgumentType.getLoadedBlockPos(ctx,"at");
                if (!SupportLossQueue.recheck(ctx.getSource().getWorld(),at)) {
                    ctx.getSource().sendError(Text.literal("Select loaded, unprotected structural material in Expanded physics."));
                    return 0;
                }
                ctx.getSource().sendFeedback(() -> Text.literal("Support check queued at " + at.toShortString()),false);
                return 1;
            })));
            root.then(literal("assemble").then(argument("from", BlockPosArgumentType.blockPos())
                .then(argument("to", BlockPosArgumentType.blockPos()).executes(ctx -> {
                    try {
                        var body = BlockBodyEntity.assemble(ctx.getSource().getWorld(),
                            BlockPosArgumentType.getLoadedBlockPos(ctx, "from"), BlockPosArgumentType.getLoadedBlockPos(ctx, "to"));
                        ctx.getSource().sendFeedback(() -> Text.literal("Body " + body.getUuid() + ": " + body.cells().size() + " blocks"), false);
                        return 1;
                    } catch (IllegalArgumentException | IllegalStateException e) { return error(ctx, e); }
                }))));
            root.then(literal("disassemble").then(argument("body", EntityArgumentType.entity()).executes(ctx -> {
                try { selected(ctx).disassemble(); return 1; }
                catch (IllegalArgumentException | IllegalStateException e) { return error(ctx, e); }
            })));
            root.then(cutCommand(true));
            root.then(cutCommand(false));
            root.then(literal("gravity").then(argument("body", EntityArgumentType.entity())
                    .then(literal("zero").executes(ctx -> clearGravity(ctx,true)))
                    .then(literal("inherit").executes(ctx -> clearGravity(ctx,false)))));
            for (String action : new String[]{"impulse", "spin", "gravity"}) {
                root.then(literal(action).then(argument("body", EntityArgumentType.entity())
                    .then(argument("x", DoubleArgumentType.doubleArg(-10000, 10000))
                    .then(argument("y", DoubleArgumentType.doubleArg(-10000, 10000))
                    .then(argument("z", DoubleArgumentType.doubleArg(-10000, 10000)).executes(ctx -> {
                        try {
                            var body = selected(ctx).physics();
                            Vec3 v = new Vec3(DoubleArgumentType.getDouble(ctx,"x"), DoubleArgumentType.getDouble(ctx,"y"), DoubleArgumentType.getDouble(ctx,"z"));
                            if (action.equals("impulse")) body.applyImpulse(v, new Vec3(0,0,0));
                            else if(action.equals("spin")) body.withAngularMomentum(body.angularMomentum().plus(v));
                            else selected(ctx).setPassengerGravity(v);
                            return 1;
                        } catch (IllegalArgumentException e) { return error(ctx,e); }
                    }))))));
            }
            BlockBodyJointCommands.add(root);
            dispatcher.register(root);
            dispatcher.register(com.terminaldetector.drmd.world.contraption.mech.MechCommands.root());
        });
    }

    // Plain signed integers are in the body's own frame. World positions, offsets
    // and the operator's view direction must never affect a rotating target.
    private static LiteralArgumentBuilder<ServerCommandSource> cutCommand(boolean edit) {
        var local = IntegerArgumentType.integer(BlockBodyEntity.MIN_LOCAL, BlockBodyEntity.MAX_LOCAL - 1);
        var z = argument("z", local);
        if (edit) {
            var micro = IntegerArgumentType.integer(0, MicroGrid.EDGE - 1);
            var tail = argument("z1", micro).executes(ctx -> applyCut(ctx, selection(ctx)));
            for (String name : new String[]{"y1", "x1", "z0", "y0", "x0"})
                tail = argument(name, micro).then(tail);
            z.then(tail);
        } else {
            z.executes(ctx -> applyCut(ctx, MicroGrid.EMPTY));
        }
        return literal(edit ? "cut" : "inspectcut").then(argument("body", EntityArgumentType.entity())
                .then(argument("x", local).then(argument("y", local).then(z))));
    }

    private static BlockPos coordinates(CommandContext<ServerCommandSource> ctx, String suffix) {
        return new BlockPos(IntegerArgumentType.getInteger(ctx, "x" + suffix),
                IntegerArgumentType.getInteger(ctx, "y" + suffix),
                IntegerArgumentType.getInteger(ctx, "z" + suffix));
    }

    private static long selection(CommandContext<ServerCommandSource> ctx) {
        long mask = MicroGrid.EMPTY;
        for (var p : BlockPos.iterate(coordinates(ctx, "0"), coordinates(ctx, "1")))
            mask = MicroGrid.set(mask, p.getX(), p.getY(), p.getZ());
        return mask;
    }

    private static int applyCut(CommandContext<ServerCommandSource> ctx, long selection) throws CommandSyntaxException {
        try {
            var source = ctx.getSource();
            var body = selected(ctx);
            if (body.isRemoved() || body.getWorld() != source.getWorld())
                throw new IllegalArgumentException("Select a loaded body in this world.");
            var pos = coordinates(ctx, "");
            var state = body.getLocalBlock(pos);
            if (state.isAir())
                throw new IllegalArgumentException("No block at local " + pos.toShortString());
            var material = Registries.BLOCK.getId(state.getBlock());
            if (!BlockBodyEntity.canCutMaterial(state))
                throw new IllegalArgumentException("Unsupported material " + material + ". Select rigid stone, bricks or stone bricks.");
            var cut = body.localCut(pos);
            long before = cut == null ? MicroGrid.FULL : cut.mask();
            int removed = MicroGrid.count(before & selection);
            if (selection != MicroGrid.EMPTY) {
                if (removed == 0) throw new IllegalArgumentException("The selected volume is already empty.");
                if ((before & ~selection) == MicroGrid.EMPTY)
                    throw new IllegalArgumentException("Leave at least one occupied cell in this block.");
                if (!body.cutLocalBlock(pos, body.shapeRevision(), selection))
                    throw new IllegalStateException("Body rejected the cut. Inspect the current shape before retrying.");
            }
            // A successful fracture may transfer even the entire surviving block
            // to a different body. Report only what is still owned by this hull.
            var after = body.localCut(pos);
            int kept = after != null ? MicroGrid.count(after.mask())
                    : body.getLocalBlock(pos).isAir() ? 0 : MicroGrid.CELLS;
            int detached = MicroGrid.count(before) - removed - kept;
            String change = removed == 0 ? "" : " · removed " + removed + " · detached " + detached;
            source.sendFeedback(() -> Text.literal("HyRender · " + body.getUuid() + " · local "
                    + pos.toShortString() + " · " + material + " · " + kept + "/" + MicroGrid.CELLS
                    + change + " · body revision " + body.shapeRevision()), false);
            return removed == 0 ? kept : removed;
        } catch (IllegalArgumentException | IllegalStateException e) {
            return error(ctx, e);
        }
    }
    private static int clearGravity(CommandContext<ServerCommandSource> ctx,boolean weightless) throws CommandSyntaxException {
        try {
            var body=selected(ctx);
            if (weightless) body.setPassengerRoomGravity(new Vec3(0,0,0));
            else body.setPassengerGravity(new Vec3(0,0,0));
            return 1;
        } catch (IllegalArgumentException | IllegalStateException e) { return error(ctx,e); }
    }
    private static BlockBodyEntity selected(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        if (EntityArgumentType.getEntity(ctx,"body") instanceof BlockBodyEntity body) return body;
        throw new IllegalArgumentException("Select a drmd:block_body entity");
    }
    private static int error(CommandContext<ServerCommandSource> ctx, RuntimeException e) {
        ctx.getSource().sendError(Text.literal(e.getMessage())); return 0;
    }
}
