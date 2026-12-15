package com.terminaldetector.drmd.world.fire;

import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Advanced Fire — 3D volume spread (ceilings, walls, industrial halls).
 * Multi-level with smoke: local fire blocks + tracked foci for secondary ignition.
 */
public final class FireSystem {
	public static final class Focus {
		public BlockPos pos;
		public int intensity;
		public int life;
		/** Which world this focus burns in — foci are tracked globally, so ticking must filter. */
		public final net.minecraft.registry.RegistryKey<net.minecraft.world.World> worldKey;

		Focus(net.minecraft.registry.RegistryKey<net.minecraft.world.World> worldKey,
			  BlockPos pos, int intensity, int life) {
			this.worldKey = worldKey;
			this.pos = pos.toImmutable();
			this.intensity = intensity;
			this.life = life;
		}
	}

	private record Key(net.minecraft.registry.RegistryKey<net.minecraft.world.World> world, BlockPos pos) {}
	private static final Map<Key, Focus> FOCI = new ConcurrentHashMap<>();

	private FireSystem() {}

	public static void clear() {
		FOCI.clear();
	}

	public static void ignite(ServerWorld world, BlockPos pos, int intensity) {
		if (!world.getServer().isOnThread() || !WorldEditSafety.mayChange(world, pos, null)) return;
		var state = WorldAccess.of(world).readIfLoaded(pos).orElse(null);
		if (state == null || !state.getFluidState().isEmpty()) return;
        var key = new Key(world.getRegistryKey(), pos.toImmutable());
        if (FOCI.containsKey(key) || FOCI.size() >= 96) return;
        if (state.isAir() || state.isReplaceable()) {
            var flame = Blocks.FIRE.getDefaultState();
            if (!flame.canPlaceAt(world, pos) || !world.setBlockState(pos, flame, Block.NOTIFY_ALL)) return;
        } else if (!isFlammable(state)) return;
        FOCI.put(key, new Focus(world.getRegistryKey(), pos, intensity, 100 + intensity * 20));
		SmokeSystem.emit(world, Vec3d.ofCenter(pos), SmokeSystem.Source.FIRE, 1.2f, 0.7f, 80);
	}

	/** Bombardment / explosion aftermath — multiple foci. */
	public static void igniteBlast(ServerWorld world, BlockPos center, int count, int radius) {
        if (!world.getGameRules().getBoolean(GameRules.DO_FIRE_TICK)) return;
        for (int i = 0; i < Math.min(count,8); i++) {
			int dx = world.getRandom().nextInt(radius * 2 + 1) - radius;
			int dy = world.getRandom().nextInt(Math.max(1, radius)) - radius / 2;
			int dz = world.getRandom().nextInt(radius * 2 + 1) - radius;
			BlockPos p = center.add(dx, dy, dz);
			var state = WorldAccess.of(world).readIfLoaded(p).orElse(null);
			if (state != null && (state.isAir() || isFlammable(state))) {
				ignite(world, p, 2 + world.getRandom().nextInt(3));
			}
		}
	}

	public static void tick(ServerWorld world) {
		List<Key> dead = new ArrayList<>();
		List<Focus> spread = new ArrayList<>();
		for (Focus f : FOCI.values()) {
			// One global map, many worlds: only age and spread the ones burning in this one.
			if (f.worldKey != world.getRegistryKey()) continue;
			f.life--;
			if (f.life <= 0) {
				dead.add(new Key(f.worldKey, f.pos));
				continue;
			}
			var access = WorldAccess.of(world);
            var current = access.readIfLoaded(f.pos).orElse(null);
            if (current == null) continue;
            if (!(current.getBlock() instanceof net.minecraft.block.AbstractFireBlock) && !isFlammable(current)) {
                dead.add(new Key(f.worldKey, f.pos));
                continue;
            }
			if ((world.getTime() + f.pos.hashCode()) % 10 == 0) {
				SmokeSystem.emit(world, Vec3d.ofCenter(f.pos).add(0, 0.5, 0),
						SmokeSystem.Source.FIRE, 0.8f + f.intensity * 0.3f, 0.5f, 40);
			}
			// 3D spread: all 6 directions including ceilings
			if (spread.size() < 4 && world.getGameRules().getBoolean(GameRules.DO_FIRE_TICK) && world.getRandom().nextInt(12) == 0) {
				Direction dir = Direction.random(world.getRandom());
				BlockPos next = f.pos.offset(dir);
				var state = access.readIfLoaded(next).orElse(null);
				if (state != null && (isFlammable(state) || dir == Direction.UP && state.isAir()
						&& access.readIfLoaded(next.up()).map(FireSystem::isFlammable).orElse(false))) {
					spread.add(new Focus(world.getRegistryKey(), next,
							Math.max(1, f.intensity - 1), 60 + f.intensity * 10));
				}
			}
		}
		dead.forEach(FOCI::remove);
		for (Focus f : spread) {
			ignite(world, f.pos, f.intensity);
		}
	}

	/**
	 * Whether a block will carry the fire.
	 *
	 * <p>Deliberately uses the vanilla burnable flag rather than a blast-resistance threshold: the
	 * old {@code blastResistance < 1.5} catch-all matched dirt, grass, sand, gravel and netherrack,
	 * so a single energy hit on open ground could chain across the terrain until it hit the focus cap.
	 */
	private static boolean isFlammable(BlockState st) {
		if (st.isAir() || !st.getFluidState().isEmpty()) return false;
		return st.isBurnable()
				|| st.isIn(net.minecraft.registry.tag.BlockTags.LOGS)
				|| st.isIn(net.minecraft.registry.tag.BlockTags.PLANKS)
				|| st.isIn(net.minecraft.registry.tag.BlockTags.LEAVES)
				|| st.isIn(net.minecraft.registry.tag.BlockTags.WOOL)
				|| st.isOf(Blocks.HAY_BLOCK) || st.isOf(Blocks.BOOKSHELF)
				|| st.isOf(Blocks.BARREL) || st.isOf(Blocks.CRAFTING_TABLE) || st.isOf(Blocks.CHEST);
	}

	public static int focusCount() {
		return FOCI.size();
	}
}
