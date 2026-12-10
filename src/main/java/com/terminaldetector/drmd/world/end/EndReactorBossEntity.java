package com.terminaldetector.drmd.world.end;

import com.terminaldetector.drmd.ai.HostileEnvironment;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.weapon.fx.WeaponFx;
import com.terminaldetector.drmd.world.WorldRules;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.fire.FireSystem;
import com.terminaldetector.drmd.world.gen2.MacroEntry;
import com.terminaldetector.drmd.world.gen2.MacroWorld;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.UUID;

/**
 * End mega-reactor core — dragon-analogue phases:
 * SHIELDED (invulnerable while End crystals alive) → EXPOSED → CRITICAL → DEFEATED.
 */
public class EndReactorBossEntity extends HostileEntity {
	private final ServerBossBar bossBar = new ServerBossBar(
			Text.literal("Giga-Reactor Core"), BossBar.Color.PURPLE, BossBar.Style.NOTCHED_10);

	private UUID macroId;
	private Vec3d anchor = Vec3d.ZERO;
	private float orbit;
	private int beamCd;
	private int pulseCd;
	private boolean lunarEncounter;

	public EndReactorBossEntity(EntityType<? extends EndReactorBossEntity> type, World world) {
		super(type, world);
		setNoGravity(true);
		setPersistent();
	}

	public static DefaultAttributeContainer.Builder createAttributes() {
		return HostileEntity.createHostileAttributes()
				.add(EntityAttributes.GENERIC_MAX_HEALTH, 800)
				.add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.15)
				.add(EntityAttributes.GENERIC_FOLLOW_RANGE, 128)
				.add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 22)
				.add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1.0)
				.add(EntityAttributes.GENERIC_FLYING_SPEED, 0.2)
				.add(EntityAttributes.GENERIC_ARMOR, 12);
	}

	public void setAnchor(Vec3d a) { this.anchor = a; }

	/** The same reactor combat, with a phase local to this lunar encounter. */
	public void setLunarEncounter() { lunarEncounter = true; }

	@Override
	protected void initGoals() {}

	@Override
	public void tick() {
		super.tick();
		setNoGravity(true);
		if (!(getWorld() instanceof ServerWorld sw)) return;

		if (anchor == Vec3d.ZERO) anchor = getPos();
		int crystals = lunarEncounter ? 0 : EndReactorSession.countShieldCrystals(sw);
		boolean shielded = crystals > 0;
		boolean critical = getHealth() / getMaxHealth() < 0.35f;
		if (!lunarEncounter) {
			var state = EndReactorState.get(sw);
			var next = shielded ? EndReactorState.Phase.SHIELDED
					: critical ? EndReactorState.Phase.CRITICAL : EndReactorState.Phase.EXPOSED;
			if (state.getPhase() != EndReactorState.Phase.DEFEATED && state.getPhase() != next) state.setPhase(next);
			critical = state.getPhase() == EndReactorState.Phase.CRITICAL;
		}

		bossBar.setName(Text.literal(shielded
				? "Giga-Reactor · SHIELD (" + crystals + " crystals)"
				: (lunarEncounter ? "Lunar Reactor" : "Giga-Reactor") + (critical ? " · CRITICAL" : " · CORE EXPOSED")));
		bossBar.setPercent(MathHelper.clamp(getHealth() / getMaxHealth(), 0f, 1f));
		bossBar.setColor(shielded ? BossBar.Color.BLUE : critical ? BossBar.Color.RED : BossBar.Color.PURPLE);

		orbit += shielded ? 0.008f : 0.02f;
		double r = shielded ? 4.0 : 7.0;
		Vec3d target = anchor.add(Math.cos(orbit) * r, Math.sin(orbit * 0.7) * 2.5, Math.sin(orbit) * r);
		setVelocity(target.subtract(getPos()).multiply(0.08));
		velocityModified = true;

		if (beamCd > 0) beamCd--;
		if (pulseCd > 0) pulseCd--;

		PlayerEntity near = lunarEncounter ? sw.getClosestPlayer(getX(), getY(), getZ(), 64,
				e -> e instanceof PlayerEntity player && HostileEnvironment.isHostileTarget(this, player))
				: sw.getClosestPlayer(this, 64);
		if (lunarEncounter || near != null) setTarget(near);
		if (near != null) {
			lookAt(near);
			boolean beamReady = beamCd <= 0 && squaredDistanceTo(near) < 48 * 48;
			boolean combatReady = !shielded && (beamReady || pulseCd <= 0);
			if (combatReady && lunarEncounter) {
				combatReady = WorldEditSafety.loadedSegment(sw, getEyePos(), near.getEyePos()) && canSee(near);
			}
			if (combatReady && beamReady) {
				fireBeam(sw, near);
				beamCd = critical ? 18 : 32;
			}
			if (combatReady && pulseCd <= 0) {
				pulse(sw);
				pulseCd = critical ? 60 : 100;
			}
		}

		if (age % 20 == 0) {
			sw.spawnParticles(shielded ? ParticleTypes.END_ROD : ParticleTypes.SOUL_FIRE_FLAME,
					getX(), getY() + 1.5, getZ(), shielded ? 8 : 16, 1.2, 1.2, 1.2, 0.02);
		}

		if (!lunarEncounter) {
			if (macroId == null) macroId = UUID.randomUUID();
			MacroWorld.put(new MacroEntry(macroId, MacroEntry.Kind.KEEPER, WorldRules.Layer.END_SPACE,
					getBlockPos(), 32, 28, 32, 0xAA44FF, "End Giga-Reactor"));
		}

		for (ServerPlayerEntity p : bossBar.getPlayers().toArray(new ServerPlayerEntity[0])) {
			if (!p.isAlive() || p.getWorld() != sw || squaredDistanceTo(p) > 96 * 96) bossBar.removePlayer(p);
		}
		for (ServerPlayerEntity p : sw.getPlayers()) {
			if (squaredDistanceTo(p) < 80 * 80) bossBar.addPlayer(p);
		}
	}

	private void lookAt(LivingEntity e) {
		Vec3d look = e.getPos().add(0, e.getHeight() * 0.5, 0).subtract(getPos());
		if (look.lengthSquared() < 1e-4) return;
		setYaw((float) (MathHelper.atan2(-look.x, look.z) * (180.0 / Math.PI)));
		setPitch((float) (MathHelper.atan2(-look.y, Math.sqrt(look.x * look.x + look.z * look.z)) * (180.0 / Math.PI)));
	}

	private void fireBeam(ServerWorld sw, LivingEntity target) {
		Vec3d from = getPos().add(0, 1.5, 0);
		Vec3d to = target.getPos().add(0, target.getHeight() * 0.5, 0);
		WeaponFx.beamExotic(sw, from, to);
		WeaponCore.directDamage(this, target, 14f, DamageClass.ENERGY);
		sw.playSound(null, getBlockPos(), SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.HOSTILE, 1.2f, 0.6f);
		if (!lunarEncounter) scarPlanetFromOrbit(sw, target, 1);
	}

	private void pulse(ServerWorld sw) {
		WeaponFx.explode(this, sw, getPos(), 40f, 6f, DamageClass.EXPLOSIVE, false);
		FireSystem.igniteBlast(sw, getBlockPos(), 6, 4);
		SmokeSystem.emit(sw, getPos(), SmokeSystem.Source.REACTOR, 3f, 0.7f, 80);
		sw.playSound(null, getX(), getY(), getZ(), SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 1.5f, 0.5f);
		if (!lunarEncounter) scarPlanetFromOrbit(sw, getTarget() != null ? getTarget() : this, 2);
	}

	/**
	 * Reactor fire burns the Overworld at the pilot's last surface focus — recorded now, cut into
	 * the ground when that chunk is next loaded.
	 */
	private void scarPlanetFromOrbit(ServerWorld sw, LivingEntity focus, int intensity) {
		ServerWorld ow = sw.getServer().getOverworld();
		if (ow == null) return;
		int x = focus.getBlockX();
		int z = focus.getBlockZ();
		if (focus instanceof net.minecraft.server.network.ServerPlayerEntity sp) {
			var data = com.terminaldetector.drmd.DescentPlayerData.get(sp);
			x = data.getLastOverworldX();
			z = data.getLastOverworldZ();
		}
		// Spread a few cells so the ground reads as a burn zone rather than one crater.
		var map = com.terminaldetector.drmd.world.scar.ScarMapState.get(ow);
		int cx = com.terminaldetector.drmd.world.scar.ScarMapState.cellOf(x);
		int cz = com.terminaldetector.drmd.world.scar.ScarMapState.cellOf(z);
		map.scar(cx, cz);
		map.scar(cx + 1, cz);
		map.scar(cx, cz - 1);
		if (intensity > 1) {
			map.scar(cx - 1, cz + 1);
		}
	}

	@Override
	public boolean damage(DamageSource source, float amount) {
		if (!(getWorld() instanceof ServerWorld sw)) return false;
		if (!lunarEncounter && EndReactorSession.countShieldCrystals(sw) > 0) {
			if (age % 10 == 0) {
				sw.spawnParticles(ParticleTypes.ENCHANTED_HIT, getX(), getY() + 1, getZ(), 12, 1, 1, 1, 0.1);
			}
			return false; // shield up — dragon crystal analogue
		}
		return super.damage(source, amount);
	}

	@Override
	public void onDeath(DamageSource damageSource) {
		super.onDeath(damageSource);
		if (!(getWorld() instanceof ServerWorld sw)) return;
		if (lunarEncounter) {
			WeaponFx.explode(this, sw, getPos(), 60f, 6f, DamageClass.EXPLOSIVE, true);
			SmokeSystem.emitExplosion(sw, getPos(), 3f);
			bossBar.clearPlayers();
			return;
		}
		EndReactorState state = EndReactorState.get(sw);
		state.setPhase(EndReactorState.Phase.DEFEATED);
		WeaponFx.explode(this, sw, getPos(), 120f, 10f, DamageClass.EXPLOSIVE, true);
		SmokeSystem.emitExplosion(sw, getPos(), 6f);
		Vec3d core = anchor.equals(Vec3d.ZERO) ? getPos() : anchor;
		BlockPos pad = BlockPos.ofFloored(core.x, core.y - 12.0, core.z);
		EndReactorSession.placeExitGateways(sw, pad);
		// Final orbital/End fight: station break + asteroid rain on the planet map
		com.terminaldetector.drmd.world.dungeon.ReactorAftermath.onGigaReactorDestroyed(sw, pad);
		boolean inEnd = sw.getRegistryKey() == World.END;
		// Ending 1 — switch the machine off. Silence + slow decay (see WORLD_PHILOSOPHY.md).
		// Not in the real End: that kill unlocks Layer 2 instead — a progression beat, not a
		// world-wide "machine falls silent" narration. The Overworld END-band's own copy of
		// this fight is unaffected.
		if (!inEnd && sw.getServer() != null) {
			com.terminaldetector.drmd.world.fate.WorldEndings.applySilence(sw.getServer(), pad);
		}
		String tail = inEnd
				? "station breaking up — debris falling planetward. Exit gateways online."
				: "landing pad secured; planet scars inbound.";
		for (ServerPlayerEntity p : sw.getPlayers()) {
			p.sendMessage(Text.literal("§dGiga-Reactor destroyed §7— " + tail), false);
			p.sendMessage(Text.literal(
					"§8Enable §ffall aftermath§8 in DRMD settings to corkscrew down and inspect impacts."), false);
		}
		bossBar.clearPlayers();
	}

	@Override
	public void remove(RemovalReason reason) {
		bossBar.clearPlayers();
		if (macroId != null) MacroWorld.remove(macroId);
		super.remove(reason);
	}

	@Override
	public void writeCustomDataToNbt(NbtCompound nbt) {
		super.writeCustomDataToNbt(nbt);
		nbt.putDouble("ax", anchor.x);
		nbt.putDouble("ay", anchor.y);
		nbt.putDouble("az", anchor.z);
		if (lunarEncounter) nbt.putBoolean("LunarEncounter", true);
		if (macroId != null) nbt.putUuid("macro", macroId);
	}

	@Override
	public void readCustomDataFromNbt(NbtCompound nbt) {
		super.readCustomDataFromNbt(nbt);
		anchor = new Vec3d(nbt.getDouble("ax"), nbt.getDouble("ay"), nbt.getDouble("az"));
		lunarEncounter = nbt.getBoolean("LunarEncounter");
		if (nbt.containsUuid("macro")) macroId = nbt.getUuid("macro");
	}

	@Override
	public boolean isFireImmune() { return true; }

	@Override
	public boolean cannotDespawn() { return true; }
}
