package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.flight.CrashDamage;
import com.terminaldetector.drmd.flight.FlightSystem;
import com.terminaldetector.drmd.flight.GliderParking;
import com.terminaldetector.drmd.flight.ShipAttitude;
import com.terminaldetector.drmd.inventory.DroneArsenal;
import com.terminaldetector.drmd.inventory.DroneInventory;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.physics.OrientationFrame;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.world.LocalOrientation;
import com.terminaldetector.drmd.world.WorldRules;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereBand;
import com.terminaldetector.drmd.world.build.ConstructionMode;
import com.terminaldetector.drmd.world.contraption.boarding.FlightVolumeInterest;
import com.terminaldetector.drmd.world.gravity.FootGravitySystem;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.vehicle.VehicleEntity;
import net.minecraft.inventory.Inventories;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.GameRules;

import java.util.UUID;

/**
 * Pyro GX transport — 6DoF while piloted (immune to gravity torches).
 * On dismount: walk when a gravity field / solid floor is present; keep free 6DoF in open air.
 *
 * <p>Extends {@link VehicleEntity}, not a mob base — it's piloted, not AI-driven, and never had any
 * AI running ({@code initGoals()} was always empty). {@link com.terminaldetector.drmd.entity
 * .LaserBarrierCartEntity} is this codebase's existing precedent for a non-mob rideable vehicle.
 */
public class PyroShipEntity extends VehicleEntity {
 private static final TrackedData<NbtCompound> LOADOUT=DataTracker.registerData(PyroShipEntity.class,TrackedDataHandlerRegistry.NBT_COMPOUND);
 private static final TrackedData<Boolean> SOL = DataTracker.registerData(PyroShipEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
 private static final TrackedData<Long> SOL_FRAME = DataTracker.registerData(PyroShipEntity.class, TrackedDataHandlerRegistry.LONG);
 private static final TrackedData<Boolean> PERSONAL = DataTracker.registerData(PyroShipEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
 private Quat previousSolFrame, currentSolFrame;
 private int solFrameAge;
 @Override protected void initDataTracker(DataTracker.Builder builder){
     super.initDataTracker(builder);
     builder.add(LOADOUT,new NbtCompound());
     builder.add(SOL, false);
     builder.add(SOL_FRAME, 0L);
     builder.add(PERSONAL, false);
 }
 public void syncLoadout(){if(!getWorld().isClient){var n=new NbtCompound();writeLoadout(n);dataTracker.set(LOADOUT,n);}}
 private void writeLoadout(NbtCompound n){Inventories.writeNbt(n,weaponSlots,getWorld().getRegistryManager());if(!propulsionModule.isEmpty())n.put("Propulsion",propulsionModule.encode(getWorld().getRegistryManager()));}
 @Override public void onTrackedDataSet(TrackedData<?> key){super.onTrackedDataSet(key);
  if (key == SOL_FRAME && getWorld().isClient) {
      long packed = dataTracker.get(SOL_FRAME);
      if (packed == 0) {
          currentSolFrame = previousSolFrame = null;
      } else {
          Quat next = unpackFrame(packed);
          previousSolFrame = currentSolFrame == null ? next : solOrientation(0);
          currentSolFrame = next;
          solFrameAge = age;
      }
  }
  if(key==LOADOUT && getWorld().isClient && weaponSlots!=null){
  weaponSlots.clear();Inventories.readNbt(dataTracker.get(LOADOUT),weaponSlots,getWorld().getRegistryManager());
  propulsionModule=dataTracker.get(LOADOUT).contains("Propulsion")?ItemStack.fromNbt(getWorld().getRegistryManager(),dataTracker.get(LOADOUT).getCompound("Propulsion")).orElse(ItemStack.EMPTY):ItemStack.EMPTY;
 }}
	private boolean wasPiloted;
	private int landTicks;
	/** Last pilot to board — lets {@code FlightSystem.autoMountPyroShip} find this hull again on
	 *  rejoin instead of always minting a fresh one. Not exclusive ownership: boarding an unpiloted
	 *  ship (any owner, or none) claims it. */
	private UUID ownerUuid;

	// Flight stats — same defaults DescentPlayerData used before this hull owned them; that class
	// keeps its own copies as the pilotless free-6DoF fallback (see FlightSystem.tick).
	private float accel = 4200f;
	private float drag = 2.1f;
	private float maxSpeed = 2200f;

	/** The ship's single propulsion hardpoint. An empty stack means no afterburner at all — see
	 *  {@link #getAfterburnerTier()} — not just a low tier; a bare hull has nothing to burn. */
	private ItemStack propulsionModule = ItemStack.EMPTY;

    // Keep the four historical ordinals intact in the entity save and LOADOUT tracker.
    // The two independent starboard sockets follow them in the same list.
    private static final int ORIGINAL_SLOTS = ShipWeaponSlot.values().length;
    private static final int RIGHT_SLOTS = 2;
	private final DefaultedList<ItemStack> weaponSlots =
			DefaultedList.ofSize(ORIGINAL_SLOTS + RIGHT_SLOTS, ItemStack.EMPTY);

	public UUID getOwnerUuid() { return ownerUuid; }
	public void setOwnerUuid(UUID ownerUuid) { this.ownerUuid = ownerUuid; }
	public float getAccel() { return accel; }
	public void setAccel(float accel) { this.accel = accel; }
	public float getDrag() { return drag; }
	public void setDrag(float drag) { this.drag = drag; }
	public float getMaxSpeed() { return maxSpeed; }
	public void setMaxSpeed(float maxSpeed) { this.maxSpeed = maxSpeed; }

	public ItemStack getPropulsionModule() { return propulsionModule; }
	public void setPropulsionModule(ItemStack propulsionModule) { this.propulsionModule = propulsionModule;syncLoadout(); }

	/** 0 (no afterburner available) if the propulsion slot is empty, otherwise the socketed
	 *  module's own tier — see {@link com.terminaldetector.drmd.flight.AcceleratorModuleItem}. Unlike
	 *  every other tier read in the mod, this is deliberately NOT clamped into 1..4: callers must
	 *  treat 0 as "unavailable," not silently floor it to tier 1 (see FlightSystem.tick's own guard). */
	public int getAfterburnerTier() {
		if (propulsionModule.getItem() instanceof com.terminaldetector.drmd.flight.AcceleratorModuleItem module) {
			return module.tier();
		}
		return 0;
	}

	public ItemStack getWeaponSlot(ShipWeaponSlot slot) {
		return weaponSlots.get(slot.ordinal());
	}

	public void setWeaponSlot(ShipWeaponSlot slot, ItemStack stack) {
		weaponSlots.set(slot.ordinal(), stack);syncLoadout();
	}

    public ItemStack getRightModule(int bank) {
        return weaponSlots.get(ORIGINAL_SLOTS + java.util.Objects.checkIndex(bank, RIGHT_SLOTS));
    }

    public void setRightModule(int bank, ItemStack stack) {
        weaponSlots.set(ORIGINAL_SLOTS + java.util.Objects.checkIndex(bank, RIGHT_SLOTS), stack);
        syncLoadout();
    }

	public PyroShipEntity(EntityType<? extends PyroShipEntity> type, World world) {
		super(type, world);
		this.setNoGravity(true);
	}

    public boolean isSolGlider() { return dataTracker.get(SOL); }

    public void setSolGlider(boolean sol) { dataTracker.set(SOL, sol); }

    public boolean isPersonalGlider() { return dataTracker.get(PERSONAL); }

    /** A parked personal hull has no inventory of its own. Only the client's module
     * renderer needs item silhouettes, never item counts, contents or components. */
    public void parkPersonalGlider(ServerPlayerEntity owner) {
        var data = DescentPlayerData.get(owner);
        setOwnerUuid(owner.getUuid());
        setSolGlider(true);
        setInvulnerable(true);
        dataTracker.set(PERSONAL, true);
        var frame = OrientationFrame.decode(data.shipForward(owner), data.shipUp(owner)).orElse(Quat.IDENTITY);
        dataTracker.set(SOL_FRAME, packFrame(frame));
        var modules = DefaultedList.ofSize(weaponSlots.size(), ItemStack.EMPTY);
        var loadout = data.droneLoadout();
        for (int i = 0; i < loadout.size(); i++) {
            if (i == 4) continue;
            var stack = loadout.getStack(i);
            if (!stack.isEmpty() && DroneArsenal.supported(stack))
                modules.set(i < ORIGINAL_SLOTS ? DroneInventory.ORDER[i].ordinal() : i - 1, new ItemStack(stack.getItem()));
        }
        var silhouette = new NbtCompound();
        Inventories.writeNbt(silhouette, modules, getWorld().getRegistryManager());
        var engine = loadout.getStack(4);
        if (engine.getItem() instanceof com.terminaldetector.drmd.flight.AcceleratorModuleItem)
            silhouette.put("Propulsion", new ItemStack(engine.getItem()).encode(getWorld().getRegistryManager()));
        dataTracker.set(LOADOUT, silhouette);
    }

    public Quat solOrientation(float tickDelta) {
        if (getWorld().isClient && currentSolFrame != null) {
            double elapsed = (age - solFrameAge + tickDelta) / 2.0;
            if (elapsed < 1) return ImmPtlQuaternions.interpolate(previousSolFrame, currentSolFrame, Math.max(0, elapsed));
            return currentSolFrame;
        }
        long packed = dataTracker.get(SOL_FRAME);
        if (packed != 0) return unpackFrame(packed);
        Vec3d forward = getRotationVec(1);
        return OrientationFrame.decode(forward, ShipAttitude.levelUpOf(forward)).orElse(Quat.IDENTITY);
    }

    public void crossSolPortal(com.terminaldetector.drmd.d6.D6PortalTransform transform) {
        dataTracker.set(SOL_FRAME, packFrame(transform.transformOrientation(solOrientation(1))));
    }

    public java.util.List<DataTracker.SerializedEntry<?>> portalTrackedPose() {
        return java.util.List.of(DataTracker.SerializedEntry.of(SOL, isSolGlider()),
                DataTracker.SerializedEntry.of(SOL_FRAME, dataTracker.get(SOL_FRAME)));
    }

    @Override public void handleStatus(byte status) {
        if (isSolGlider() && status == DroneEntity.PORTAL_DISCONTINUITY_STATUS) {
            previousSolFrame = currentSolFrame;
            return;
        }
        super.handleStatus(status);
    }

    // Both signs encode the same rotation. Choose one so equivalent frames stay clean in the tracker.
    public static long packFrame(Quat frame) {
        double scale = frame.w() < 0 ? -32767.0 : 32767.0;
        return (Math.round(frame.x() * scale) & 0xffffL) << 48
                | (Math.round(frame.y() * scale) & 0xffffL) << 32
                | (Math.round(frame.z() * scale) & 0xffffL) << 16
                | (Math.round(frame.w() * scale) & 0xffffL);
    }

    public static Quat unpackFrame(long packed) {
        return new Quat((short)(packed >>> 48), (short)(packed >>> 32),
                (short)(packed >>> 16), (short)packed).normalized();
    }

	/** {@code VehicleEntity}'s own hook — the item this entity corresponds to for drop/give
	 *  purposes. Same idiom as {@link LaserBarrierCartEntity#asItem()}: the real placeable item
	 *  that spawns this entity, not a placeholder. */
	@Override
	public Item asItem() {
		return isSolGlider() ? ModItems.SOL_GLIDER : ModItems.PYRO_GX;
	}

    @Override public ItemStack getPickBlockStack() { return isPersonalGlider() ? ItemStack.EMPTY : new ItemStack(asItem()); }
    @Override protected Text getDefaultName() { return isSolGlider() ? ModItems.SOL_GLIDER.getName() : super.getDefaultName(); }

    @Override protected void killAndDropSelf(DamageSource source) {
        if (isPersonalGlider()) return;
        if (!isSolGlider()) {
            super.killAndDropSelf(source);
            return;
        }
        kill();
        if (!getWorld().getGameRules().getBoolean(GameRules.DO_ENTITY_DROPS)) return;
        ItemStack hull = new ItemStack(asItem());
        hull.set(DataComponentTypes.CUSTOM_NAME, getCustomName());
        if (!propulsionModule.isEmpty() || weaponSlots.stream().anyMatch(stack -> !stack.isEmpty())) {
            // The dropped hull format has always carried propulsion at index 4.
            var equipment = new java.util.ArrayList<>(weaponSlots.subList(0, ORIGINAL_SLOTS));
            equipment.add(propulsionModule);
            equipment.addAll(weaponSlots.subList(ORIGINAL_SLOTS, weaponSlots.size()));
            hull.set(DataComponentTypes.CONTAINER, ContainerComponent.fromStacks(equipment));
        }
        dropStack(hull);
    }

    void restoreEquipment(ContainerComponent container) {
        var equipment = DefaultedList.ofSize(weaponSlots.size() + 1, ItemStack.EMPTY);
        container.copyTo(equipment);
        for (int i = 0; i < weaponSlots.size(); i++)
            weaponSlots.set(i, equipment.get(i < ORIGINAL_SLOTS ? i : i + 1));
        propulsionModule = equipment.get(ORIGINAL_SLOTS);
        syncLoadout();
    }

	/** End dimension or near-space / end-space altitude bands. */
	public boolean isZeroGZone() {
		if (getWorld().getRegistryKey() == World.END) return true;
		AtmosphereBand band = AtmosphereBand.at(getY());
		if (band == AtmosphereBand.NEAR_SPACE) return true;
		return WorldRules.practicalLayer(getY()) == WorldRules.Layer.END_SPACE;
	}

	@Override
	public void tick() {
		super.tick();
		this.setNoGravity(true);
		if (!(getWorld() instanceof ServerWorld world)) return;
        if (isPersonalGlider()) {
            if (getVelocity().lengthSquared() != 0) { setVelocity(Vec3d.ZERO); velocityModified = true; }
            if (age == 1 || age % 40 == 0) GliderParking.validate(world, this);
            return;
        }

		// VehicleEntity (unlike the old PathAwareEntity/LivingEntity ancestry) has no built-in
		// velocity-to-position step of its own — super.tick() above does NOT sweep the hull.
		// Every other mover in this codebase pairs setVelocity with an explicit
		// move(MovementType.SELF, ...) call (EntityGravitySystem.tickEntity,
		// FootGravitySystem.tick, ServerPlayerFlightTravelMixin) — this hull needs the same,
		// swept here with *last* tick's velocity, before this tick's target velocity overwrites
		// it below, so the collision check right after reflects a real impact at real speed.
		Vec3d step = getVelocity();
		boolean moveReady = !(getFirstPassenger() instanceof ServerPlayerEntity)
				|| FlightVolumeInterest.permitsShipMove(world, getBoundingBox(), step);
		if (moveReady) this.move(MovementType.SELF, step);

		if (getFirstPassenger() instanceof ServerPlayerEntity pilot) {
			wasPiloted = true;
			landTicks = 0;
			DescentPlayerData data = DescentPlayerData.get(pilot);
			if (moveReady && (this.horizontalCollision || this.verticalCollision)) {
				float crashDmg = CrashDamage.damageFor(data.getFlightVelocity().length());
				if (crashDmg > 0f) {
					pilot.damage(getWorld().getDamageSources().flyIntoWall(), crashDmg);
				}
			}
			if (!data.isEnabled() || !pilot.isAlive() || pilot.isSpectator()) {
                FlightSystem.forceDisable(pilot,data);
                return;
            }
			FootGravitySystem.clear(pilot.getUuid());
			Vec3d vel = data.getFlightVelocity();
			this.setVelocity(vel.multiply(1.0 / DescentMod.TICKS_PER_SECOND));
			this.velocityModified = true;
			this.setYaw(pilot.getYaw());
			this.setPitch(pilot.getPitch());
            if (isSolGlider() && data.hasShipAttitude()) dataTracker.set(SOL_FRAME, packFrame(data.shipOrientation()));
		} else if (isZeroGZone()) {
			this.setVelocity(getVelocity().multiply(0.997));
			this.velocityModified = true;
			wasPiloted = false;
			landTicks = 0;
		} else {
			this.setVelocity(getVelocity().multiply(0.88));
			if (wasPiloted && getVelocity().lengthSquared() < 0.04) {
				landTicks++;
				if (landTicks > 8) wasPiloted = false;
			}
		}
	}

    private ServerPlayerEntity approvedDismountOwner;
    private Vec3d approvedDismountPosition;
    /** Synchronous native callback marker only; never follows or teleports a passenger. */
    public void dismountAt(ServerPlayerEntity passenger,Vec3d loadedClearExit){
        if(!(getWorld() instanceof net.minecraft.server.world.ServerWorld world)||!world.getServer().isOnThread()
            ||passenger.getVehicle()!=this||approvedDismountOwner!=null||loadedClearExit==null)
            throw new IllegalStateException("one server-owned native dismount");
        approvedDismountOwner=passenger;approvedDismountPosition=loadedClearExit;
        try{passenger.stopRiding();}
        finally{approvedDismountPosition=null;approvedDismountOwner=null;}
    }
    @Override public Vec3d updatePassengerForDismount(net.minecraft.entity.LivingEntity passenger){
        return passenger==approvedDismountOwner&&approvedDismountPosition!=null?approvedDismountPosition:super.updatePassengerForDismount(passenger);
    }

	@Override
	protected void removePassenger(Entity passenger) {
		super.removePassenger(passenger);
		// Park in place, not coast — runs on both client (local prediction) and server
		// (authoritative) unconditionally, same reasoning as tick()'s own setNoGravity(true)
		// running before that method's client check: zeroing only inside the server-only guard
		// below would leave the client's own rendered copy drifting until the next sync packet.
		this.setVelocity(Vec3d.ZERO);
		this.velocityModified = true;
		if (!getWorld().isClient && passenger instanceof ServerPlayerEntity sp) {
			DescentPlayerData data = DescentPlayerData.get(sp);
            if(!data.isEnabled() || !sp.isAlive() || isRemoved() || sp.isSpectator()) {
                // Passenger link is already severed; use the same complete cleanup as H-off.
                FlightSystem.forceDisable(sp,data);
                ConstructionMode.set(sp,false);
                return;
            }
            if (isZeroGZone()) {
				LocalOrientation.setUp(sp.getUuid(), new Vec3d(0, 1, 0));
				FootGravitySystem.clear(sp.getUuid());
				ConstructionMode.set(sp, false);
				sp.sendMessage(Text.translatable("message.drmd.ship.parked", getName()), false);
				ModNetworking.syncPlayer(sp, data);
				return;
			}

			// Surface with a gravity field / solid floor → walk. Open air → keep free 6DoF
			// (disabling here made the cockpit/flight "fall off" after every exit).
			GravityFields.Sample field = GravityFields.sample(getWorld(), sp.getPos());
			if (field != null) {
				FlightSystem.disable(sp, data);
				data = DescentPlayerData.get(sp);
				FootGravitySystem.adoptAt(sp, sp.getPos());
				ConstructionMode.onShipLanded(sp);
				String axis = axisName(field.upDir());
				sp.sendMessage(Text.literal(
						"§aLocal gravity §f" + field.label() + " §7— walk with UP=" + axis), false);
				ModNetworking.syncPlayer(sp, data);
				return;
			}

			Direction floor = Direction.UP;
			boolean found = false;
			for (Direction d : Direction.values()) {
				BlockPos p = getBlockPos().offset(d.getOpposite());
				if (getWorld().getBlockState(p).isSolidBlock(getWorld(), p)) {
					floor = d;
					found = true;
					break;
				}
			}
			if (found) {
				FlightSystem.disable(sp, data);
				data = DescentPlayerData.get(sp);
				LocalOrientation.setFromDirection(sp.getUuid(), floor);
				if (!FootGravitySystem.isWorldUp(LocalOrientation.getUp(sp.getUuid()))) {
					FootGravitySystem.adoptServer(sp.getUuid(), LocalOrientation.getUp(sp.getUuid()),"Local floor");
					sp.setNoGravity(true);
				}
				ConstructionMode.onShipLanded(sp);
				sp.sendMessage(Text.literal("§7Local floor locked to §f" + floor.asString()), false);
				ModNetworking.syncPlayer(sp, data);
				return;
			}

			LocalOrientation.setUp(sp.getUuid(), new Vec3d(0, 1, 0));
			FootGravitySystem.clear(sp.getUuid());
			// Deliberately the no-mount variant: super.removePassenger above has already cleared the
			// vehicle link, so plain enable() would auto-mount this same hull straight back under the
			// pilot and make stepping out in open air impossible.
			FlightSystem.enableWithoutMount(sp, data);
			sp.sendMessage(Text.translatable("message.drmd.ship.exit", getName()), false);
		}
	}

	private static String axisName(Vec3d up) {
		double ax = Math.abs(up.x), ay = Math.abs(up.y), az = Math.abs(up.z);
		if (ay >= ax && ay >= az) return up.y >= 0 ? "+Y (floor)" : "-Y (ceiling)";
		if (ax >= az) return up.x >= 0 ? "+X (wall)" : "-X (wall)";
		return up.z >= 0 ? "+Z (wall)" : "-Z (wall)";
	}

	@Override
	public ActionResult interact(PlayerEntity player, Hand hand) {
        if (isPersonalGlider()) {
            if (player instanceof ServerPlayerEntity owner) GliderParking.board(owner, this);
            return ActionResult.SUCCESS;
        }
		if (!getWorld().isClient && !hasPassengers()) {
            if (!player.isAlive() || player.isSpectator() || player.hasVehicle() || !player.startRiding(this))
                return ActionResult.FAIL;
			if (player instanceof ServerPlayerEntity sp) {
				this.ownerUuid = sp.getUuid();
				DescentPlayerData data = DescentPlayerData.get(sp);
				data.setLastShip(this.getUuid(), this.getBlockPos());
				com.terminaldetector.drmd.flight.FlightSystem.enable(sp, data);
				ConstructionMode.set(sp, false);
				LocalOrientation.setUp(sp.getUuid(), new Vec3d(0, 1, 0));
				sp.sendMessage(Text.translatable("message.drmd.ship.boarded", getName()), false);
			}
			return ActionResult.SUCCESS;
		}
		return ActionResult.SUCCESS;
	}

	@Override
	protected boolean canAddPassenger(Entity passenger) {
		return !isPersonalGlider() && getPassengerList().isEmpty();
	}

	@Override
	protected Vec3d getPassengerAttachmentPos(Entity passenger, net.minecraft.entity.EntityDimensions dimensions, float scaleFactor) {
		return new Vec3d(0, 0.35, 0);
	}

	@Override
	public boolean isPushable() {
		return false;
	}

    @Override public boolean canHit() { return !isRemoved(); }

	@Override
	public boolean collidesWith(Entity other) {
		return true;
	}

	// writeCustomDataToNbt/readCustomDataFromNbt are abstract on Entity with no concrete
	// implementation anywhere in the VehicleEntity chain (confirmed by CI: "abstract method ...
	// cannot be accessed directly") — under the old PathAwareEntity/LivingEntity ancestry there
	// was one to call via super, but it only ever wrote LivingEntity-tier data (health, effects)
	// this ship never used anyway, so there's nothing lost by these two methods being the entity's
	// whole NBT contract now, not a super-augmented one.
	@Override
	public void writeCustomDataToNbt(NbtCompound nbt) {
		nbt.putString("hull", isSolGlider() ? "sol" : "pyro");
        long frame = dataTracker.get(SOL_FRAME);
        if (isSolGlider() && frame != 0) nbt.putLong("solFrame", frame);
		if (ownerUuid != null) nbt.putUuid("owner", ownerUuid);
        if (isPersonalGlider()) {
            nbt.put("parkedSol", dataTracker.get(LOADOUT).copy());
            return;
        }
		nbt.putFloat("accel", accel);
		nbt.putFloat("drag", drag);
		nbt.putFloat("maxSpeed", maxSpeed);
		NbtCompound weapons = new NbtCompound();
		Inventories.writeNbt(weapons, weaponSlots, getWorld().getRegistryManager());
		nbt.put("weapons", weapons);
		// Single-slot round-trip reuses Inventories.writeNbt/readNbt (proven above for the four
		// weapon hardpoints) via a throwaway one-element list, rather than a second, separate
		// ItemStack<->NBT encoding for just this one field.
		NbtCompound propulsion = new NbtCompound();
		Inventories.writeNbt(propulsion, DefaultedList.copyOf(ItemStack.EMPTY, propulsionModule), getWorld().getRegistryManager());
		nbt.put("propulsion", propulsion);
	}

	@Override
	public void readCustomDataFromNbt(NbtCompound nbt) {
        setSolGlider("sol".equals(nbt.getString("hull")));
        dataTracker.set(SOL_FRAME, isSolGlider() ? nbt.getLong("solFrame") : 0L);
		ownerUuid = nbt.containsUuid("owner") ? nbt.getUuid("owner") : null;
        if (isSolGlider() && nbt.contains("parkedSol") && ownerUuid != null) {
            dataTracker.set(PERSONAL, true);
            dataTracker.set(LOADOUT, nbt.getCompound("parkedSol").copy());
            setInvulnerable(true);
            return;
        }
		if (nbt.contains("accel")) accel = nbt.getFloat("accel");
		if (nbt.contains("drag")) drag = nbt.getFloat("drag");
		if (nbt.contains("maxSpeed")) maxSpeed = nbt.getFloat("maxSpeed");
        weaponSlots.clear();
		if (nbt.contains("weapons")) {
			Inventories.readNbt(nbt.getCompound("weapons"), weaponSlots, getWorld().getRegistryManager());
		}
		if (nbt.contains("propulsion")) {
			DefaultedList<ItemStack> tmp = DefaultedList.ofSize(1, ItemStack.EMPTY);
			Inventories.readNbt(nbt.getCompound("propulsion"), tmp, getWorld().getRegistryManager());
			propulsionModule = tmp.get(0);
		}
        syncLoadout();
	}
}
