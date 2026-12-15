package com.terminaldetector.drmd.world.mega;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.ai.FlightRouteSpace;
import com.terminaldetector.drmd.ai.HostileEnvironment;
import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.entity.model.DroneModuleRig;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.world.access.WorldAccess;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/** The carrier owns a finite deployment ledger. Each admitted drone owns its own flight and combat state. */
public final class SkyUfoEscorts {
    public enum Slot {
        GUNNER("gunner", AiRole.MG, AiRole.MG, new Vec3d(-1, 0, 1), 0xffd17a),
        MISSILE("missile", AiRole.HEAVY, AiRole.HEAVY, new Vec3d(1, 0, 1), 0xff754a),
        LASER("laser", AiRole.LASER, AiRole.LASER, new Vec3d(1, 0, -1), 0x65dfff),
        SUPPORT("support", AiRole.SUPPORT, AiRole.GRAV, new Vec3d(-1, 0, -1), 0x91ff8b);

        private final String id;
        private final AiRole role, weapon;
        private final Vec3d side;
        private final int color;
        private final BlockPos dock;
        private final Vec3d dockingPoint, nozzle;

        Slot(String id, AiRole role, AiRole weapon, Vec3d side, int color) {
            this.id = id;
            this.role = role;
            this.weapon = weapon;
            this.side = side;
            this.color = color;
            dock = new BlockPos((int)side.x * SkyUfoMothership.BAY_X, SkyUfoMothership.BAY_Y,
                    (int)side.z * SkyUfoMothership.BAY_Z);
            dockingPoint = Vec3d.ofCenter(dock).add(0, -4, 0);
            nozzle = Vec3d.ofCenter(dock).add(0, -.6, 0);
        }

        public AiRole weapon() { return weapon; }

        public String id() { return id; }
        public BlockPos dock() { return dock; }
        public AiRole flightRole() { return role; }
        public byte wireId() { return (byte)(ordinal()+1); }
        public static Slot fromWire(int id) { return id>=1 && id<=SLOTS.length ? SLOTS[id-1] : null; }
        public static Slot read(String id) {
            for (var slot : SLOTS) if (slot.id.equals(id)) return slot;
            return null;
        }

        private UUID craftId(UUID carrierId) {
            return UUID.nameUUIDFromBytes(("drmd:sky_ufo/" + carrierId + '/' + id).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final Slot[] SLOTS = Slot.values();
    private static final int DEPLOY_INTERVAL = 12;
    private static final int RETRY_INTERVAL = 20;
    private static final int OWNER_WAIT = 200;
    private static final int EGRESS_TICKS = 120;
    private static final double LEASH = 80;
    private final EnumSet<Slot> deployed = EnumSet.noneOf(Slot.class);
    private int cooldown;

    void tick(SkyUfoEntity carrier, ServerWorld world) {
        if (deployed.size() == SLOTS.length || world.getDifficulty() == Difficulty.PEACEFUL) return;
        if (cooldown > 0) { cooldown--; return; }
        if (world.getPlayers().stream().noneMatch(p -> p.isAlive() && !p.isSpectator() && carrier.squaredDistanceTo(p) < 128 * 128)) {
            cooldown = RETRY_INTERVAL;
            return;
        }
        // A blocked port cannot starve the others. Try each unlaunched slot against loaded geometry.
        for (var slot : SLOTS) {
            if (deployed.contains(slot) || !launch(carrier, world, slot)) continue;
            deployed.add(slot);
            cooldown = DEPLOY_INTERVAL;
            return;
        }
        cooldown = RETRY_INTERVAL;
    }

    boolean owns(SkyUfoEntity carrier, DroneEntity drone) {
        var assignment = drone.ufoEscort();
        return assignment != null && assignment.carrierId.equals(carrier.getUuid())
                && deployed.contains(assignment.slot) && drone.getWorld() == carrier.getWorld()
                && assignment.slot.craftId(carrier.getUuid()).equals(drone.getUuid());
    }

    private static boolean launch(SkyUfoEntity carrier, ServerWorld world, Slot slot) {
        UUID id = slot.craftId(carrier.getUuid());
        Entity existing = world.getEntity(id);
        if (existing != null) {
            return existing instanceof DroneEntity drone && drone.ufoEscort() != null
                && drone.ufoEscort().matches(carrier.getUuid(), slot);
        }
        if (carrier.isMothership() && !carrier.bayIntact(slot)) return false;
        var at = carrier.localToWorld(carrier.isMothership() ? slot.dockingPoint : slot.side.multiply(4).add(0, -5, 0));
        var access = WorldAccess.of(world);
        var base = BlockPos.ofFloored(at);
        for (var pos : BlockPos.iterate(base.add(-1, -1, -1), base.add(1, 1, 1))) {
            var state = access.readIfLoaded(pos);
            if (state.isEmpty() || !state.get().isAir()) return false;
        }
        var drone = ModEntities.DRONE.create(world);
        if (drone == null) return false;
        drone.setUuid(id);
        drone.assignUfoEscort(new Assignment(carrier.getUuid(), slot));
        drone.refreshPositionAndAngles(at.x, at.y, at.z, carrier.getYaw(), 0);
        if (carrier.isMothership() && (!FlightRouteSpace.clearMovement(drone, Vec3d.ZERO)
                || !FlightRouteSpace.clearSight(drone, drone.physicsCentre(), carrier.localToWorld(slot.nozzle), 6))) return false;
        if (!world.isSpaceEmpty(drone, drone.getBoundingBox())) return false;
        drone.setVelocity(carrier.surfaceVelocityAt(at).multiply(.05));
        return world.spawnEntity(drone);
    }

    void carrierLost(SkyUfoEntity carrier, ServerWorld world) {
        for (var slot : deployed) {
            var entity = world.getEntity(slot.craftId(carrier.getUuid()));
            if (entity instanceof DroneEntity drone && drone.ufoEscort() != null
                && drone.ufoEscort().matches(carrier.getUuid(), slot)) {
                drone.ufoEscort().beginEgress(drone, carrier);
            }
        }
    }

    void read(NbtCompound data, UUID carrier) {
        deployed.clear();
        cooldown = Math.clamp(data.getInt("bayCooldown"), 0, 100);
        var list = data.getList("swarm", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(list.size(), SLOTS.length); i++) {
            var item = list.getCompound(i);
            var slot = Slot.read(item.getString("slot"));
            if (slot != null && item.containsUuid("id") && slot.craftId(carrier).equals(item.getUuid("id"))) {
                deployed.add(slot);
            }
        }
        // Older saves contain ordinary drones with no slot. Their entities remain independent.
    }

    void write(NbtCompound data, UUID carrier) {
        data.putInt("bayCooldown", cooldown);
        var list = new NbtList();
        for (var slot : deployed) {
            var item = new NbtCompound();
            item.putString("slot", slot.id);
            item.putUuid("id", slot.craftId(carrier));
            list.add(item);
        }
        data.put("swarm", list);
    }

    public static final class Assignment {
        private final UUID carrierId;
        private final Slot slot;
        private final List<UUID> wingmen;
        private final UUID tenderId;
        public static final double SERVICE_RANGE=56;
        private int ownerMissing, egressTicks;
        private Vec3d egressDirection;
        private boolean lostCarrier, returningToBay;
        private int retryDockAt;
        public boolean returningToBay() { return returningToBay; }
        private Vec3d rally, flank, normal;
        public boolean regrouped(){return rally!=null;}

        private Assignment(UUID carrierId, Slot slot) {
            this.carrierId = carrierId;
            this.slot = slot;
            tenderId=Slot.SUPPORT.craftId(carrierId);
            wingmen = Arrays.stream(SLOTS).filter(other -> other != slot).map(other -> other.craftId(carrierId)).toList();
        }

        public UUID carrierId() { return carrierId; }
        public Slot slot() { return slot; }
        public AiRole flightRole() { return slot.role; }
        public boolean withdrawing() { return egressDirection != null; }

        private boolean matches(UUID owner, Slot station) { return carrierId.equals(owner) && slot == station; }

        private SkyUfoEntity carrier(DroneEntity drone) {
            if (drone.getWorld() instanceof ServerWorld world && world.getEntity(carrierId) instanceof SkyUfoEntity body) return body;
            return null;
        }

        private boolean active(SkyUfoEntity carrier) {
            return !withdrawing() && carrier != null && carrier.hasPoweredReactor() && carrier.autopilotEnabled()
                && carrier.getWorld().getDifficulty() != Difficulty.PEACEFUL && !UfoControlSystem.hasPilot(carrier);
        }

        public boolean engages(DroneEntity drone, LivingEntity target) {
            return engages(drone, target, carrier(drone));
        }

        private boolean engages(DroneEntity drone, LivingEntity target, SkyUfoEntity carrier) {
            return !returningToBay && active(carrier) && HostileEnvironment.isHostileTarget(drone, target) && target.getWorld() == drone.getWorld()
                && drone.squaredDistanceTo(carrier) < LEASH * LEASH && target.squaredDistanceTo(carrier) < LEASH * LEASH
                && !carrier.containsPos(target.getPos());
        }

        /** Dock guidance follows the actual rolling hull. A disabled port falls back to the wing's tender. */
        private void updateDocking(DroneEntity drone, SkyUfoEntity carrier) {
            returningToBay = carrier != null && carrier.isMothership() && drone.age >= retryDockAt && !drone.isAiDisabled()
                    && SkyUfoMothership.returnToBay(returningToBay, carrier.repairStock(),
                        drone.moduleState() != 0, drone.getHealth(), drone.getMaxHealth())
                    && active(carrier) && carrier.bayIntact(slot)
                    && carrier.hasSimulatedPhysics() && drone.squaredDistanceTo(carrier) < LEASH * LEASH;
            if (!returningToBay || Math.floorMod(drone.age + slot.ordinal(),
                    SkyUfoMothership.SERVICE_INTERVAL) != 0) return;
            var contact = carrier.localToWorld(slot.dockingPoint);
            var nozzle = carrier.localToWorld(slot.nozzle);
            if (!FlightRouteSpace.clearSight(drone, contact, nozzle, 6)
                    || !FlightRouteSpace.clearMovementFrom(drone, contact, Vec3d.ZERO)) {
                returningToBay = false;
                retryDockAt = drone.age + 60;
                return;
            }
            if (drone.physicsCentre().squaredDistanceTo(contact) <= 2.5 * 2.5
                    && FlightRouteSpace.clearSight(drone, drone.physicsCentre(), nozzle, 6)) carrier.serviceEscort(drone);
        }

        public void tick(DroneEntity drone) {
            if (!drone.isAlive()) return;
            var carrier = carrier(drone);
            if (carrier == null) {
                if (++ownerMissing >= OWNER_WAIT) beginEgress(drone, null);
            } else {
                ownerMissing = 0;
                if (carrier.isCrashing()) beginEgress(drone, carrier);
                else if(withdrawing()&&!lostCarrier){
                    // A temporarily unloaded pivot can rejoin its surviving formation.
                    egressDirection=rally=flank=normal=null;
                    egressTicks=0;
                }
            }
            updateDocking(drone, carrier);
            if (withdrawing()) {
                drone.setTarget(null);
                if (egressTicks<EGRESS_TICKS)egressTicks++;
                if(egressTicks>=EGRESS_TICKS&&!regrouped())regroup(drone);
                return;
            }
            if (engages(drone, drone.getTarget(), carrier)) return;
            drone.setTarget(null);
            if (!active(carrier) || Math.floorMod(drone.age + slot.ordinal(), 10) != 0) return;
            var threat = carrier.autonomousTarget().orElse(null);
            if (engages(drone, threat, carrier) && FlightRouteSpace.clearSight(drone, drone.getEyePos(), threat.getEyePos(), 96)) {
                drone.setTarget(threat);
            }
        }

        private void beginEgress(DroneEntity drone, SkyUfoEntity carrier) {
            returningToBay = false;
            if(carrier!=null)lostCarrier=true;
            if (withdrawing()) return;
            var outward = carrier == null ? drone.getRotationVector() : drone.getPos().subtract(carrier.physicsCentre()).normalize();
            var up=com.terminaldetector.drmd.ai.FlightAttitude.upOf(drone.getRotationVector(),drone.getFlightRoll());
            egressDirection = outward.add(up.multiply(.55)).normalize();
            if (egressDirection.lengthSquared() < .5) egressDirection = new Vec3d(0, 1, 0);
            drone.setTarget(null);
        }

        private void frame(Vec3d centre){
            rally=centre;
            var reference=Math.abs(egressDirection.y)<.85?new Vec3d(0,1,0):new Vec3d(1,0,0);
            flank=reference.crossProduct(egressDirection).normalize();
            normal=egressDirection.crossProduct(flank);
        }
        private void regroup(DroneEntity drone){
            Vec3d centre=drone.getPos();
            // Three known UUIDs only. Do not load a missing wingman or consult the
            // carrier position once its last sector is gone.
            if(drone.getWorld() instanceof ServerWorld world)for(var id:wingmen){
                if(!(world.getEntity(id) instanceof DroneEntity other)||!other.isAlive()||!isWingman(other))continue;
                var link=other.ufoEscort();
                if(link.regrouped()&&centre.squaredDistanceTo(link.rally)<48*48){
                    centre=link.rally;
                    egressDirection=link.egressDirection;
                    break;
                }
            }
            frame(centre);
        }

        /** Carrier-local lanes move in the same attitude frame as their landing ports.
         * The three patrols differ in radius, period and vertical excursion. The tender
         * stays in the upper service pocket, outside the carrier's collision hull. */
        public Vec3d flightStation(DroneEntity drone) {
            long time=drone.getWorld().getTime();
            if(regrouped()){
                double phase=cycle(time,400)+slot.ordinal()*Math.PI*.5;
                double radius=switch(slot){case GUNNER->4.6;case MISSILE->3.3;case LASER->5.7;case SUPPORT->.9;};
                return rally.add(flank.multiply(Math.cos(phase)*radius)).add(normal.multiply(Math.sin(phase)*radius))
                    .add(egressDirection.multiply(Math.cos(phase*2)*1.35));
            }
            if (withdrawing()) return drone.getPos().add(egressDirection.multiply(14));
            var carrier = carrier(drone);
            if (carrier == null) return drone.getPos();
            if (returningToBay) return carrier.localToWorld(slot.dockingPoint).subtract(0, drone.getHeight() * .5, 0);
            double t=cycle(time,switch(slot){case GUNNER->260;case MISSILE->480;case LASER->200;case SUPPORT->360;});
            var station=switch(slot){
                case GUNNER -> new Vec3d(-13+3*Math.sin(t),-6,15+2*Math.cos(t));
                case MISSILE -> new Vec3d(13+Math.sin(t),-4+3*Math.cos(t),13);
                case LASER -> new Vec3d(16+3*Math.sin(t),-7+3*Math.sin(t*2),-16+3*Math.cos(t));
                case SUPPORT -> new Vec3d(-9+2*Math.cos(t),8,-9+2*Math.sin(t));
            };
            return carrier.localToWorld(station);
        }

        private static double cycle(long time,int period){
            return Math.floorMod(time,period)*(2*Math.PI/period);
        }

        /** A damaged machine approaches the actual moving tender. No service across
         * unloaded cells, no new entity and no target lock on a missing technician. */
        public DroneEntity requestService(DroneEntity drone){
            if(slot==Slot.SUPPORT||withdrawing()&&!regrouped()||!canSupport(drone)
                ||!(drone.getWorld() instanceof ServerWorld world))return null;
            if(!(world.getEntity(tenderId) instanceof DroneEntity tender)||!tender.isAlive()||tender.isAiDisabled()
                ||!tender.canOperate()||!mayService(tender)||drone.squaredDistanceTo(tender)>SERVICE_RANGE*SERVICE_RANGE
                ||tender.getHealth()<tender.getMaxHealth()*.22f||drone.serviceCondition(tender)>=.85f)return null;
            return tender;
        }

        /** Keep momentum after release and limit steering with the remaining actuators.
         * The live contact rig supplies mass including its missing side sections. */
        public Vec3d accelerate(DroneEntity drone,Vec3d request){
            var velocity=drone.getVelocity();
            var difference=request.subtract(velocity);
            double force=switch(slot){case GUNNER->.53;case MISSILE->.39;case LASER->.54;case SUPPORT->.51;};
            double step=force*drone.thrustFactor()/Math.max(1,drone.physicsMass());
            return difference.lengthSquared()<=step*step?request:velocity.add(difference.normalize().multiply(step));
        }

        public float thrust(int state){
            float drive=DroneModuleRig.wear(state,DroneModuleRig.DRIVE)/(float)DroneModuleRig.HEALTH;
            float fins=(DroneModuleRig.wear(state,DroneModuleRig.PORT)+DroneModuleRig.wear(state,DroneModuleRig.STARBOARD))
                /(2f*DroneModuleRig.HEALTH);
            float sideShare=switch(slot){case MISSILE,LASER->.46f;case GUNNER,SUPPORT->.24f;};
            return Math.max(.1f,1-(.90f-sideShare)*drive-sideShare*fins);
        }

        public float trim(int state){
            float imbalance=DroneModuleRig.wear(state,DroneModuleRig.STARBOARD)-DroneModuleRig.wear(state,DroneModuleRig.PORT);
            return imbalance*(slot==Slot.LASER?22f:13f)/DroneModuleRig.HEALTH;
        }

        public boolean canSupport(DroneEntity drone) { return !returningToBay && (regrouped()||active(carrier(drone))); }
        public boolean mayService(DroneEntity other){
            return isWingman(other)&&!other.ufoEscort().returningToBay&&(regrouped()?other.ufoEscort().regrouped():!other.ufoEscort().withdrawing());
        }

        public boolean isWingman(DroneEntity ally) {
            return wingmen.contains(ally.getUuid()) && ally.ufoEscort() != null && carrierId.equals(ally.ufoEscort().carrierId);
        }

        public DroneEntity injuredWingman(DroneEntity drone, double range) {
            if (!(drone.getWorld() instanceof ServerWorld world)) return null;
            DroneEntity best = null;
            double lowest = .85;
            for (var id : wingmen) {
                if (!(world.getEntity(id) instanceof DroneEntity ally) || !ally.isAlive() || !mayService(ally) || drone.squaredDistanceTo(ally) > range * range) continue;
                double health = ally.serviceCondition(drone);
                if (health < lowest) { best = ally; lowest = health; }
            }
            return best;
        }

        public boolean shotAllowed(DroneEntity drone, LivingEntity target, Vec3d from, Vec3d hit) {
            var carrier = carrier(drone);
            if (!engages(drone, target, carrier) || !FlightRouteSpace.clearSight(drone, from, hit, LEASH)) return false;
            var world = (ServerWorld) drone.getWorld();
            double blast = DescentMod.su(slot.weapon.weaponSplashRadius);
            var unsafe = new Box(hit, hit).expand(blast);
            if (blast > 0 && carrier.getBoundingBox().intersects(unsafe)) return false;
            for (var id : wingmen) {
                var entity = world.getEntity(id);
                if (!(entity instanceof DroneEntity ally) || !ally.isAlive()) continue;
                var bounds = ally.getBoundingBox().expand(.2);
                if (bounds.contains(from) || bounds.raycast(from, hit).isPresent() || blast > 0 && bounds.intersects(unsafe)) return false;
            }
            return true;
        }

        public void configureShot(WeaponCore.FireConfig shot) {
            shot.colorR = slot.color >> 16;
            shot.colorG = slot.color >> 8 & 255;
            shot.colorB = slot.color & 255;
            if (slot == Slot.SUPPORT) shot.meshKind = ProjectileEntity.MESH_ORB;
        }

        public void write(NbtCompound drone) {
            var data = new NbtCompound();
            data.putUuid("carrier", carrierId);
            data.putString("slot", slot.id);
            data.putInt("ownerMissing", ownerMissing);
            if (returningToBay) data.putBoolean("returningToBay", true);
            if (withdrawing()) {
                data.putInt("egressTicks", egressTicks);
                data.putBoolean("lostCarrier",lostCarrier);
                if(regrouped()){
                    data.putDouble("rallyX",rally.x);
                    data.putDouble("rallyY",rally.y);
                    data.putDouble("rallyZ",rally.z);
                }
                data.putDouble("egressX", egressDirection.x);
                data.putDouble("egressY", egressDirection.y);
                data.putDouble("egressZ", egressDirection.z);
            }
            drone.put("ufoEscort", data);
        }

        public static Assignment read(NbtCompound drone, UUID craftId) {
            var data = drone.getCompound("ufoEscort");
            var slot = Slot.read(data.getString("slot"));
            if (slot == null || !data.containsUuid("carrier")) return null;
            var carrier = data.getUuid("carrier");
            if (!slot.craftId(carrier).equals(craftId)) return null;
            var result = new Assignment(carrier, slot);
            result.returningToBay = data.getBoolean("returningToBay");
            result.ownerMissing = Math.clamp(data.getInt("ownerMissing"), 0, OWNER_WAIT);
            if (data.contains("egressTicks", NbtElement.INT_TYPE)) {
                var direction = new Vec3d(data.getDouble("egressX"), data.getDouble("egressY"), data.getDouble("egressZ"));
                result.egressDirection = Double.isFinite(direction.lengthSquared()) && direction.lengthSquared() > .5
                    ? direction.normalize() : new Vec3d(0, 1, 0);
                result.egressTicks = Math.clamp(data.getInt("egressTicks"), 0, EGRESS_TICKS);
                result.lostCarrier=data.getBoolean("lostCarrier");
                if(result.egressTicks==EGRESS_TICKS&&data.contains("rallyX",NbtElement.DOUBLE_TYPE)
                        &&data.contains("rallyY",NbtElement.DOUBLE_TYPE)&&data.contains("rallyZ",NbtElement.DOUBLE_TYPE)){
                    var centre=new Vec3d(data.getDouble("rallyX"),data.getDouble("rallyY"),data.getDouble("rallyZ"));
                    if(Double.isFinite(centre.lengthSquared()))result.frame(centre);
                }
            }
            return result;
        }
    }
}
