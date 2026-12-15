package com.terminaldetector.drmd.world.mega;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/** Creative placement of an intact physical saucer. The client only supplies the use action. */
public final class SkyUfoBeaconItem extends Item {
    public SkyUfoBeaconItem(Settings settings) { super(settings); }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        var stack = user.getStackInHand(hand);
        if (world.isClient) return TypedActionResult.success(stack);
        if (!(user instanceof ServerPlayerEntity player) || summon(player, player.isSneaking(),
                hand == Hand.OFF_HAND && player.getMainHandStack().isEmpty()) == null)
            return TypedActionResult.fail(stack);
        return TypedActionResult.consume(stack);
    }

    @Override public ActionResult useOnBlock(ItemUsageContext context) {
        var player = context.getPlayer();
        return player == null ? ActionResult.FAIL : use(context.getWorld(), player, context.getHand()).getResult();
    }

    @Override public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("tooltip.drmd.sky_ufo_beacon.use"));
        tooltip.add(Text.translatable("tooltip.drmd.sky_ufo_beacon.training"));
        tooltip.add(Text.translatable("tooltip.drmd.sky_ufo_beacon.carrier"));
    }

    /** Ignore pitch so aiming at a nearby block cannot put the hull into the ground. */
    public static BlockPos spawnOrigin(ServerPlayerEntity player) {
        var forward = Vec3d.fromPolar(0, player.getYaw()).multiply(24);
        return player.getBlockPos().add((int) Math.round(forward.x), 14, (int) Math.round(forward.z));
    }

    public static SkyUfoEntity summon(ServerPlayerEntity player, boolean training) {
        return summon(player, training, false);
    }

    private static SkyUfoEntity summon(ServerPlayerEntity player, boolean training, boolean mothership) {
        var world = player.getServerWorld();
        if (!world.getServer().isOnThread() || !player.isAlive() || player.isRemoved()) return null;
        if (player.interactionManager.getGameMode() != GameMode.CREATIVE) return reject(player, "creative");
        var cooldown = player.getItemCooldownManager();
        if (cooldown.isCoolingDown(ModItems.SKY_UFO_BEACON)) return null;

        var launch=prepareLaunch(world,spawnOrigin(player),mothership);
        var ship=launch.ship();
        if (ship==null) return reject(player,launch.failure());
        if (!world.spawnEntity(ship)) return reject(player, "failed");
        if (training) ship.setTrainingTarget(player);
        cooldown.set(ModItems.SKY_UFO_BEACON, 40);
        player.sendMessage(Text.translatable(training ? "message.drmd.sky_ufo_beacon.training"
                : mothership ? "message.drmd.sky_ufo_beacon.carrier" : "message.drmd.sky_ufo_beacon.launched"), true);
        return ship;
    }

    /** Server-side construction only. The owning terminal or hangar publishes
     * this hull after recording its own slot. Never bypass the loaded-volume check. */
    public record Launch(SkyUfoEntity ship, String failure) {}
    public static Launch prepareLaunch(ServerWorld world, BlockPos origin) {
        return prepareLaunch(world, origin, false);
    }

    public static Launch prepareLaunch(ServerWorld world, BlockPos origin, boolean mothership) {
        if (!world.getServer().isOnThread()) return new Launch(null,"failed");
        int r = SkyUfoHull.MAJOR, h = SkyUfoHull.MINOR;
        int span = mothership ? SkyUfoMothership.HALF_SPAN : r;
        var min = origin.add(-span, -h, -r);
        var max = origin.add(span, h + 1, r);
        if (world.isOutOfHeightLimit(min) || world.isOutOfHeightLimit(max)
                || !world.getWorldBorder().contains(min) || !world.getWorldBorder().contains(max))
            return new Launch(null, "bounds");
        var failure = checkSpace(world, min, max);
        if (failure != null) return new Launch(null, failure);

        var ship = ModEntities.SKY_UFO.create(world);
        if (ship == null) return new Launch(null, "failed");
        if (mothership) ship.configureMothership();
        ship.refreshPositionAndAngles(origin.getX(), origin.getY(), origin.getZ(), 0, 0);
        // Reserve the whole blueprint immediately, even for two players using beacons on the same tick.
        ship.setBoundingBox(Box.enclosing(min, max));
        ship.setAutopilot(true);
        return new Launch(ship,null);
    }

    private static String checkSpace(ServerWorld world, BlockPos min, BlockPos max) {
        var area = Box.enclosing(min, max);
        if (!BodySpatialIndex.query(world, area).isEmpty()) return "occupied";
        var actors = new ArrayList<Entity>(1);
        world.collectEntitiesByType(TypeFilter.instanceOf(Entity.class), area,
                entity -> entity.isAlive() && !entity.isSpectator(), actors, 1);
        if (!actors.isEmpty()) return "occupied";

        // Inspect the full deck and interior, too. Read each section only from its already FULL
        // column, without asking the world for a chunk or invoking neighbouring collision shapes.
        for (var section : BlockPos.iterate(min.getX() >> 4, min.getY() >> 4, min.getZ() >> 4,
                max.getX() >> 4, max.getY() >> 4, max.getZ() >> 4)) {
            var cube = new D6ChunkPos(section.getX(), section.getY(), section.getZ());
            var column = CubicAvailability.fullColumnAt(world, cube);
            if (column == null) return "unloaded";
            int x = cube.minBlockX(), y = cube.minBlockY(), z = cube.minBlockZ();
            for (var cell : BlockPos.iterate(
                    Math.max(x, min.getX()), Math.max(y, min.getY()), Math.max(z, min.getZ()),
                    Math.min(x + 15, max.getX()), Math.min(y + 15, max.getY()), Math.min(z + 15, max.getZ()))) {
                if (!column.getBlockState(cell).isAir()) return "occupied";
            }
        }
        return null;
    }

    private static SkyUfoEntity reject(ServerPlayerEntity player, String reason) {
        player.sendMessage(Text.translatable("message.drmd.sky_ufo_beacon." + reason), true);
        return null;
    }
}
