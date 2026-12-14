package com.terminaldetector.drmd.pickup;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.world.contraption.boarding.LooseItemBodyAccess;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.Vec3d;
import java.util.ArrayList;
import java.util.WeakHashMap;
import net.minecraft.server.world.ServerWorld;

/**
 * Separate loot-capture field around a 6DoF pilot — pulls nearby item entities
 * and auto-consumes shield/energy orbs (Descent powerup feel).
 */
public final class LootField {
	/** Capture radius in blocks while 6DoF is enabled. */
	public static final double RADIUS = 6.5;
	public static final double PULL = 0.28;
	public static final int MAX_ITEMS_PER_TICK = 64;
	private static final int PAGE = 8 * MAX_ITEMS_PER_TICK;
	private static final WeakHashMap<ServerPlayerEntity, Window> WINDOWS = new WeakHashMap<>();

	// A dense field used to scan the same entities twice every tick.
	// Remember IDs only. Nothing in this cache may pin a player, item or world.
	private static final class Window {
		final int[] ids = new int[PAGE];
		int next, end, phase;
		int phases = 1;
		long lastTick;
		Vec3d center;
		net.minecraft.registry.RegistryKey<net.minecraft.world.World> dimension;

		ArrayList<ItemEntity> refill(ServerWorld world, ServerPlayerEntity pilot) {
			center = pilot.getPos();
			dimension = world.getRegistryKey();
			var box = pilot.getBoundingBox().expand(RADIUS);
			var found = new ArrayList<ItemEntity>();
			// One look-ahead entry distinguishes a full page from overflow.
			// Split dense fields by ID only when necessary, never scan past an
			// unbounded ordinal cursor to reach the next group.
			int group = phase;
			world.collectEntitiesByType(ITEMS, box, item ->
				(item.getId() & (phases - 1)) == group && eligible(item,pilot), found, PAGE + 1);
			phase = (phase + 1) & (phases - 1);
			if (found.size() > PAGE && phases < 8) {
				phase = group + phases;
				phases *= 2;
			} else if (found.size() < MAX_ITEMS_PER_TICK && phases > 1) {
				phases /= 2;
				phase &= phases - 1;
			}
			next = 0;
			end = Math.min(PAGE,found.size());
			// The first batch is consumed synchronously with no ID lookups.
			for (int i=MAX_ITEMS_PER_TICK; i<end; i++) ids[i] = found.get(i).getId();
			return found;
		}
	}

	private static boolean eligible(ItemEntity item, ServerPlayerEntity pilot) {
		return item.isAlive() && !item.cannotPickup() && item.squaredDistanceTo(pilot) < RADIUS * RADIUS
			&& (!(item instanceof LooseItemBodyAccess access) || access.drmd$canPickUpAs(pilot.getUuid()));
	}
	private static final TypeFilter<net.minecraft.entity.Entity, ItemEntity> ITEMS = TypeFilter.instanceOf(ItemEntity.class);

	private LootField() {}

	public static void tick(PlayerEntity player, DescentPlayerData data) {
		if (!(player instanceof ServerPlayerEntity pilot) || !data.isEnabled() || player.isSpectator()) return;
		var world = pilot.getServerWorld();
		Vec3d pilotPos = player.getPos();
		var window = WINDOWS.computeIfAbsent(pilot, ignored -> new Window());
		long now = world.getTime();
		if (window.dimension == world.getRegistryKey() && window.lastTick == now) return;
		if (window.dimension != world.getRegistryKey() || window.lastTick + 1 != now
				|| window.center.squaredDistanceTo(pilotPos) > 4) {
			window.next = window.end = window.phase = 0;
			window.phases = 1;
		}
		window.lastTick = now;
		var fresh = window.next >= window.end ? window.refill(world,pilot) : null;
		int limit = Math.min(window.end, window.next + MAX_ITEMS_PER_TICK);
		while (window.next < limit) {
			// Stacks can be picked up, reserved, moved or removed between ticks.
			int index = window.next++;
			ItemEntity entity;
			if (fresh != null) entity = fresh.get(index);
			else if (world.getEntityById(window.ids[index]) instanceof ItemEntity cached
					&& eligible(cached,pilot)) entity = cached;
			else continue;
			ItemStack stack = entity.getStack();
			double dist = entity.squaredDistanceTo(player);
			if (dist < 1.6) {
				if (stack.isOf(com.terminaldetector.drmd.weapon.items.ModItems.SHIELD_ORB)) {
					ShieldOrbItem.apply(player, ShieldOrbItem.RESTORE * stack.getCount());
					entity.discard();
					continue;
				}
				if (stack.isOf(com.terminaldetector.drmd.weapon.items.ModItems.ENERGY_ORB_PICKUP)) {
					com.terminaldetector.drmd.energy.EnergySystem.add(data, EnergyOrbItem.RESTORE * stack.getCount());
					entity.discard();
					continue;
				}
			}
			Vec3d current = entity.getVelocity();
			Vec3d next = pull(pilotPos, entity.getPos(), current, dist);
			if (next == current) continue;
			entity.setVelocity(next);
			entity.velocityModified = true;
		}
	}

	/** One published velocity per moving item, no intermediate displacement or damping vectors. */
	static Vec3d pull(Vec3d pilot, Vec3d item, Vec3d current, double distanceSquared) {
		double dx = pilot.x - item.x, dy = pilot.y + .6 - item.y, dz = pilot.z - item.z;
		double length = dx * dx + dy * dy + dz * dz;
		if (!(length > 1e-6)) return current;
		double force = PULL * (1.0 - Math.sqrt(distanceSquared) / RADIUS) / Math.sqrt(length);
		double x = current.x * .85 + dx * force;
		double y = current.y * .85 + dy * force;
		double z = current.z * .85 + dz * force;
		return current.squaredDistanceTo(x, y, z) < 1e-8 ? current : new Vec3d(x, y, z);
	}
}
