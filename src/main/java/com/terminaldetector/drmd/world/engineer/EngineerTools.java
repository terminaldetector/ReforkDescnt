package com.terminaldetector.drmd.world.engineer;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.energy.ModuleEnergy;
import com.terminaldetector.drmd.weapon.core.WeaponCore;

import com.terminaldetector.drmd.weapon.fx.WeaponFx;
import com.terminaldetector.drmd.world.LocalOrientation;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BlockBodyWorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.micro.ThermalDrillCut;
import com.terminaldetector.drmd.world.micro.TunnelCarving;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.UseAction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import net.minecraft.world.GameMode;
import org.joml.Vector3f;

/**
 * Specialized engineer tools replacing pickaxe workflow in 6DoF volume.
 * Mining laser = continuous drill / melt installation (hold use).
 */
public final class EngineerTools {
    private static Vec3d toolOrigin(PlayerEntity pilot) {
        Vec3d socket = com.terminaldetector.drmd.entity.SolHardpoints.equippedMuzzle(pilot);
        return socket == null ? pilot.getEyePos() : socket;
    }

	private EngineerTools() {}

	/**
	 * @deprecated Use {@link com.terminaldetector.drmd.world.build.ConstructLaserItem} tiers.
	 * Kept as green-tier alias for old references.
	 */
	@Deprecated
	public static class ConstructionLaserItem extends com.terminaldetector.drmd.world.build.ConstructLaserItem {
		public ConstructionLaserItem(Settings settings) {
			super(settings, com.terminaldetector.drmd.world.build.ConstructLaserTier.GREEN);
		}
	}

	public static class RepairLaserItem extends Item {
		public RepairLaserItem(Settings settings) { super(settings.maxCount(1)); }

		@Override
		public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
			ItemStack stack = user.getStackInHand(hand);
			if (world.isClient) return TypedActionResult.success(stack);
			if (!(world instanceof ServerWorld sw) || !(user instanceof ServerPlayerEntity sp)
					|| !user.isAlive() || user.isSpectator() || !user.getAbilities().allowModifyWorld
					|| !(sp.interactionManager.getGameMode()==GameMode.SURVIVAL || sp.interactionManager.getGameMode()==GameMode.CREATIVE)) return TypedActionResult.fail(stack);
			Vec3d eye = toolOrigin(user), direction = WeaponCore.aimDir(user);
			if (!Double.isFinite(direction.lengthSquared()) || direction.lengthSquared()<1e-12) return TypedActionResult.fail(stack);
			Vec3d end=WorldEditSafety.loadedEnd(world,eye,eye.add(direction.normalize().multiply(16)));
			if (eye.squaredDistanceTo(end)<1e-12) return TypedActionResult.fail(stack);
			BlockHitResult hit=world.raycast(new RaycastContext(eye,end,RaycastContext.ShapeType.OUTLINE,RaycastContext.FluidHandling.NONE,user));
			Vec3d limit=hit.getType()==HitResult.Type.BLOCK?hit.getPos():end;
			var bodies=BodySpatialIndex.query(world,new net.minecraft.util.math.Box(eye,limit).expand(.01));
			if (bodies.size()>32) return TypedActionResult.fail(stack);
			BlockBodyEntity nearest=null;BlockBodyWorldAccess.BodyHit bodyHit=null;double fraction=1;
			for (var body:bodies) {
				var candidate=new BlockBodyWorldAccess(body).raycastBlockBody(eye,limit);
				if (candidate.isPresent() && candidate.get().fraction()<fraction-1e-7) {
					nearest=body;bodyHit=candidate.get();fraction=bodyHit.fraction();
				}
			}
			if (nearest!=null) {
				var point=bodyHit.worldPoint();Vec3d at=new Vec3d(point.x(),point.y(),point.z());
				// The nearest solid cell owns the result even if it has no damage;
				// never pass through an intact/unauthorized hull to repair another.
				if (!WorldEditSafety.loadedSegment(world,eye,at) || !WorldEditSafety.mayChange(sw,BlockPos.ofFloored(at),sp)
						|| !nearest.repairLocalMaterial(bodyHit.localBlock())) return TypedActionResult.fail(stack);
				feedback(world,user,at);return TypedActionResult.success(stack);
			}
			if (hit.getType() == HitResult.Type.BLOCK) {
				BlockPos pos = hit.getBlockPos();
				if (!WorldEditSafety.mayChange(sw,pos,sp)) return TypedActionResult.fail(stack);
				BlockState st = world.getBlockState(pos);
                // The crafted tool restores existing damaged material; it never synthesizes
                // destroyed blocks or rewards a no-op with health/shield/resources.
                BlockState repaired=st.isOf(Blocks.CRACKED_STONE_BRICKS)?Blocks.STONE_BRICKS.getDefaultState()
                    :st.isOf(Blocks.CRACKED_DEEPSLATE_BRICKS)?Blocks.DEEPSLATE_BRICKS.getDefaultState()
                    :st.isOf(Blocks.CRACKED_NETHER_BRICKS)?Blocks.NETHER_BRICKS.getDefaultState():null;
                if(repaired==null) {
                    // Missing voxels are lost material, unlike cracks/stress. Refill a known
                    // constructed cell from one matching inventory block; terrain, heat and
                    // opaque saved geometry are not authority to synthesize a complete wall.
                    if(!(world.getBlockEntity(pos) instanceof CarvedBlockEntity carved)
                        ||carved.mask()==MicroGrid.FULL||carved.mask()==MicroGrid.EMPTY
                        ||carved.organic()||carved.thermalReadOnly()||carved.thermal()!=null)
                        return TypedActionResult.fail(stack);
                    repaired=carved.source();
                    if(repaired.isAir()||repaired.getBlock() instanceof CarvedBlock||repaired.hasBlockEntity()
                        ||repaired.getHardness(world,pos)<0||!repaired.isFullCube(world,pos)
                        ||!world.getOtherEntities(null,new net.minecraft.util.math.Box(pos),e->e.isAlive()&&!e.isSpectator()
                            &&(e instanceof LivingEntity||e instanceof BlockBodyEntity)).isEmpty())return TypedActionResult.fail(stack);
                    Item material=repaired.getBlock().asItem();int slot=-1;
                    if(material==net.minecraft.item.Items.AIR)return TypedActionResult.fail(stack);
                    if(!sp.isCreative()) {
                        for(int i=0;i<sp.getInventory().size();i++)if(sp.getInventory().getStack(i).isOf(material)){slot=i;break;}
                        if(slot<0)return TypedActionResult.fail(stack);
                    }
                    if(!world.setBlockState(pos,repaired,Block.NOTIFY_ALL))return TypedActionResult.fail(stack);
                    if(slot>=0){sp.getInventory().removeStack(slot,1);sp.getInventory().markDirty();sp.playerScreenHandler.sendContentUpdates();}
                }else if(!world.setBlockState(pos,repaired,Block.NOTIFY_ALL))return TypedActionResult.fail(stack);
				for (LivingEntity e : world.getEntitiesByClass(LivingEntity.class,
						new net.minecraft.util.math.Box(pos).expand(3), LivingEntity::isAlive)) {
					e.heal(4f);
				}
				DescentShieldBoost(sp);
				feedback(world,user,pos.toCenterPos());
                return TypedActionResult.success(stack);
			}
			return TypedActionResult.fail(stack);
		}

        @Override public void appendTooltip(ItemStack stack,TooltipContext context,java.util.List<Text> tooltip,net.minecraft.item.tooltip.TooltipType type){
            tooltip.add(Text.translatable("tooltip.drmd.repair.partial"));
            tooltip.add(Text.translatable("tooltip.drmd.repair.replacement"));
        }

		private static void feedback(World world,PlayerEntity user,Vec3d at) {
			beam(world,user,at,new Vector3f(0.3f,1f,0.4f));
			world.playSound(null,BlockPos.ofFloored(at),SoundEvents.BLOCK_ANVIL_USE,SoundCategory.BLOCKS,0.35f,1.6f);
			user.sendMessage(Text.translatable("message.drmd.repair.done").formatted(net.minecraft.util.Formatting.GREEN),true);
		}

		private static void DescentShieldBoost(ServerPlayerEntity sp) {
			var data = com.terminaldetector.drmd.DescentPlayerData.get(sp);
			data.setShield(Math.min(data.getShieldMax(), data.getShield() + 8f));
		}
	}

	/** Hand drills cut one circular capsule at the first material hit. */
	public static class MiningLaserItem extends Item {
		public enum Profile {
			MINING(26, 40, 1.75, 2.35, .75, .75),
			PILOT(34, 42, .85, .85, 2.8, 3.5);

			private final double range, extendedRange, radius, wideRadius, depth, extendedDepth;

			Profile(double range, double extendedRange, double radius, double wideRadius,
					double depth, double extendedDepth) {
				this.range = range;
				this.extendedRange = extendedRange;
				this.radius = radius;
				this.wideRadius = wideRadius;
				this.depth = depth;
				this.extendedDepth = extendedDepth;
			}
		}

		private final Profile profile;

		public float pulseCost() { return profile == Profile.MINING ? 1f : 2f; }

		public MiningLaserItem(Settings settings) { this(settings, Profile.MINING); }

		public MiningLaserItem(Settings settings, Profile profile) {
			super(settings.maxCount(1));
			this.profile = profile;
		}

		@Override
		public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
			if (world instanceof ServerWorld server) TunnelCarving.stop(server,user);
			user.setCurrentHand(hand);
			return TypedActionResult.consume(user.getStackInHand(hand));
		}

		@Override
		public UseAction getUseAction(ItemStack stack) { return UseAction.BOW; }

		@Override
		public int getMaxUseTime(ItemStack stack, LivingEntity user) { return 72000; }

		@Override
		public void usageTick(World world, LivingEntity user, ItemStack stack, int remainingUseTicks) {
			if (!(world instanceof ServerWorld sw) || !(user instanceof PlayerEntity player)
					|| remainingUseTicks % ModuleEnergy.MINING_INTERVAL != 0 || !player.isAlive() || player.isSpectator()
					|| !player.getAbilities().allowModifyWorld) return;
			boolean extended = player.isSneaking();
			double range = extended ? profile.extendedRange : profile.range;
			Vec3d eye = toolOrigin(player);
			Vec3d direction = WeaponCore.aimDir(player);
			if (!Double.isFinite(direction.lengthSquared()) || direction.lengthSquared() < 1e-12) return;
			direction = direction.normalize();
			Vec3d end = WorldEditSafety.loadedEnd(world, eye, eye.add(direction.multiply(range)));
			if (eye.squaredDistanceTo(end) < 1e-12) return;
			var hit = world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE,
					RaycastContext.FluidHandling.NONE, player));
			var data = DescentPlayerData.get(player);
			var axis = direction;
			ModuleEnergy.activate(data, data.isEnabled() ? pulseCost() : 0, () -> {
				var pulse = TunnelCarving.held(sw, player, eye, axis, hit,
						extended ? profile.wideRadius : profile.radius, extended ? profile.extendedDepth : profile.depth);
				WeaponFx.beamColdDrill(sw, eye, pulse.surface(), profile == Profile.PILOT, pulse.changes() > 0);
				return pulse.changes() > 0;
			});
        }

        @Override
        public void onStoppedUsing(ItemStack stack, World world, LivingEntity user, int remainingUseTicks) {
            if (world instanceof ServerWorld server) TunnelCarving.stop(server,user);
        }

		@Override
		public ActionResult useOnBlock(ItemUsageContext context) {
			PlayerEntity user = context.getPlayer();
			if (user == null) return ActionResult.PASS;
			if (context.getWorld() instanceof ServerWorld server) TunnelCarving.stop(server,user);
			user.setCurrentHand(context.getHand());
			return ActionResult.CONSUME;
		}

		@Override
		public void appendTooltip(ItemStack stack, TooltipContext context, java.util.List<Text> tooltip,
				net.minecraft.item.tooltip.TooltipType type) {
			tooltip.add(Text.translatable(profile == Profile.PILOT ? "tooltip.drmd.pilot_drill" : "tooltip.drmd.mining_drill"));
		}
	}

	/**
	 * Heavy tunnel laser — hold RMB to bore a walkable cylinder along look.
	 * Radius 2 (sneak 3), advances several blocks per pulse with industrial smoke.
	 */
	public static class TunnelLaserItem extends Item {
		public TunnelLaserItem(Settings settings) { super(settings.maxCount(1)); }

		@Override
		public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
			if (world instanceof ServerWorld server) ThermalDrillCut.stop(server, user);
			user.setCurrentHand(hand);
			return TypedActionResult.consume(user.getStackInHand(hand));
		}

		@Override
		public UseAction getUseAction(ItemStack stack) {
			return UseAction.BOW;
		}

		@Override
		public int getMaxUseTime(ItemStack stack, LivingEntity user) {
			return 72000;
		}

		@Override
		public void usageTick(World world, LivingEntity user, ItemStack stack, int remainingUseTicks) {
			if (!(world instanceof ServerWorld sw) || !(user instanceof PlayerEntity player)
					|| remainingUseTicks % ModuleEnergy.TUNNEL_INTERVAL != 0) return;
			if (!player.isAlive() || player.isSpectator() || !player.getAbilities().allowModifyWorld) {
				ThermalDrillCut.stop(sw, player);
				return;
			}
			Vec3d eye = toolOrigin(player);
			Vec3d dir = WeaponCore.aimDir(player);
			if (!Double.isFinite(dir.lengthSquared()) || dir.lengthSquared() < 1e-12) {
				ThermalDrillCut.stop(sw, player);
				return;
			}
			dir = dir.normalize();
			Vec3d end = WorldEditSafety.loadedEnd(world, eye, eye.add(dir.multiply(48)));
			if (eye.squaredDistanceTo(end) < 1e-12) {
				ThermalDrillCut.stop(sw, player);
				return;
			}
			BlockHitResult hit = world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE,
					RaycastContext.FluidHandling.NONE, player));
			boolean wide = player.isSneaking();
			var data = DescentPlayerData.get(player);
			var axis = dir;
			ModuleEnergy.activate(data, data.isEnabled() ? ModuleEnergy.TUNNEL_PULSE : 0, () -> {
				var pulse = ThermalDrillCut.pulseHeld(sw, hit, eye, axis, player, wide ? 3 : 2, wide ? 5 : 3);
				WeaponFx.beamDrill(sw, eye, pulse.beamEnd(), true, pulse.materialContact());
				if (pulse.changes() > 0) {
					player.sendMessage(Text.literal("§6Tunnel bore §f" + pulse.changes() + " §7blocks"), true);
				}
				if (pulse.materialContact()) {
					world.playSound(null, BlockPos.ofFloored(pulse.beamEnd()), SoundEvents.BLOCK_BEACON_AMBIENT,
							SoundCategory.BLOCKS, 0.45f, 0.55f + world.getRandom().nextFloat() * 0.25f);
				}
				return pulse.changes() > 0;
			});
		}

		@Override
		public void onStoppedUsing(ItemStack stack, World world, LivingEntity user, int remainingUseTicks) {
			if (world instanceof ServerWorld server) ThermalDrillCut.stop(server, user);
		}

		@Override
		public ActionResult useOnBlock(ItemUsageContext context) {
			PlayerEntity user = context.getPlayer();
			if (user != null) {
				if (context.getWorld() instanceof ServerWorld server) ThermalDrillCut.stop(server, user);
				user.setCurrentHand(context.getHand());
				return ActionResult.CONSUME;
			}
			return ActionResult.PASS;
		}
	}

	public static class GravityScannerItem extends Item {
		public GravityScannerItem(Settings settings) { super(settings.maxCount(1)); }

		@Override
		public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
			ItemStack stack = user.getStackInHand(hand);
			if (world.isClient) return TypedActionResult.success(stack);
			Vec3d up = LocalOrientation.getUp(user.getUuid());
			Vec3d down = LocalOrientation.gravityDir(user.getUuid());
			GravityFields.Sample sample = GravityFields.sample(world, user.getPos());
			String field = sample == null ? "none" : sample.label() + " p=" + String.format("%.2f", sample.maxPower());
			user.sendMessage(Text.literal(String.format(
					"§aGravity Scanner §7UP=(%.2f,%.2f,%.2f) DOWN=(%.2f,%.2f,%.2f) field=%s",
					up.x, up.y, up.z, down.x, down.y, down.z, field)), false);
			if (world instanceof ServerWorld sw) {
				Vec3d eye = user.getEyePos();
				for (int i = 1; i <= 12; i++) {
					Vec3d p = eye.add(down.multiply(i * 0.5));
					sw.spawnParticles(new DustParticleEffect(new Vector3f(0.2f, 1f, 0.5f), 1.2f),
							p.x, p.y, p.z, 1, 0, 0, 0, 0);
				}
				for (GravityFields.Field f : GravityFields.all()) {
					sw.spawnParticles(ParticleTypes.END_ROD,
							f.origin().getX() + 0.5, f.origin().getY() + 0.5, f.origin().getZ() + 0.5,
							8, 0.4, 0.4, 0.4, 0.02);
				}
			}
			return TypedActionResult.success(stack);
		}
	}

	private static void beam(World world, PlayerEntity user, Vec3d target, Vector3f color) {
		if (!(world instanceof ServerWorld sw)) return;
		WeaponFx.beam(sw, user.getEyePos(), target, color, 0.9f);
	}
}
