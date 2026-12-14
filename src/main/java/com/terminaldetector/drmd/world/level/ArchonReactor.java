package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.end.EndReactorState.Phase;
import com.terminaldetector.drmd.world.mega.ReactorEscapeWindow;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.PersistentState;

/** Physical nodes on the lunar service route. Solar-system outcomes never share the End fight's save. */
public final class ArchonReactor {
    private static final int CORE = 3;
    private static final int RELAYS = (1 << CORE) - 1;
    private static final int ESCAPE_TICKS = 600;
    private static final int FIELD_RANGE = 192;
    private static final int HATCH_CELLS = 5 * 5 * 32;
    private static final BlockPos[] NODES = {
            local(0, -6952, 22), local(22, -6104, 0), local(-22, -5208, 0), local(0, 0, 98)
    };
    private static final BlockPos[][] SCALED = java.util.Arrays.stream(PlanetScale.values())
            .map(ArchonReactor::nodesFor).toArray(BlockPos[][]::new);

    private static BlockPos[] nodesFor(PlanetScale scale) {
        var result = new BlockPos[NODES.length];
        for (int i=0; i<NODES.length; i++) {
            var old = NODES[i];
            int dy = (old.getY() - ArchonMoon.CENTER_Y) * scale.moonEdge() / 70_000;
            // Keep the relay above the open junction, even on a 500-block Light shield.
            if (i==0) dy = Math.max(dy, -scale.moonEdge()/10 + 48);
            result[i] = new BlockPos(old.getX(),scale.moonCenterY()+dy,old.getZ());
        }
        return result;
    }

    static BlockPos node(PlanetScale scale, int id) {
        return scale == null ? NODES[id] : SCALED[scale.ordinal()][id];
    }

    private static final PersistentState.Type<State> TYPE = new PersistentState.Type<>(State::new, State::read, null);

    private ArchonReactor() {}

    private static BlockPos local(int x, int y, int z) {
        return new BlockPos(ArchonMoon.CENTER_X + x, ArchonMoon.CENTER_Y + y, ArchonMoon.CENTER_Z + z);
    }

    static int nodeAt(int x, int y, int z) {
        return nodeAt(null,x,y,z);
    }

    static int nodeAt(PlanetScale scale, int x, int y, int z) {
        for (int i = 0; i < NODES.length; i++) {
            var p = node(scale,i);
            if (p.getY() == y && p.getX() == x && p.getZ() == z) return i;
        }
        return -1;
    }

    static boolean hatchCell(int x, int y, int z) {
        return x >= ArchonMoon.CENTER_X + 30 && x < ArchonMoon.CENTER_X + 35
                && y >= ArchonMoon.CENTER_Y + 22 && y < ArchonMoon.CENTER_Y + 27
                && z >= ArchonMoon.CENTER_Z + 96 && z < ArchonMoon.CENTER_Z + 128;
    }

    private static BlockPos hatchPos(int index) {
        return local(30 + index % 5, 22 + index / 5 % 5, 96 + index / 25);
    }

    static State state(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, "drmd_archon_reactor");
    }

    public static Phase phase(ServerWorld world) { return state(world).phase(); }

    public static boolean isFailed(ServerWorld world) { return phase(world) == Phase.DEFEATED; }

    /** Immutable projection of the single saved core breach. A late observer or restored save gets
     * the same event as a witness at the core, without re-emitting any terrain effects. */
    public record Failure(java.util.UUID eventId,long tick,BlockPos core) {}

    public static Failure failure(ServerWorld world) {
        if(!ContinuumAltitudeProfile.hasCubicMoon(world))return null;
        return state(world).failure(world.getSeed(),PlanetScale.of(world));
    }

    /** Called by the actual unstable reactor block for mining, projectiles, explosions and other replacements. */
    public static boolean isNode(ServerWorld world, BlockPos pos) {
        return nodeAt(PlanetScale.of(world),pos.getX(), pos.getY(), pos.getZ()) >= 0 && ContinuumAltitudeProfile.hasCubicMoon(world);
    }

    public static boolean onRemoved(ServerWorld world, BlockPos pos) {
        int node = nodeAt(PlanetScale.of(world),pos.getX(), pos.getY(), pos.getZ());
        if (node < 0 || !ContinuumAltitudeProfile.hasCubicMoon(world)) return false;
        state(world).sever(node, world.getTime());
        return true;
    }

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(ArchonReactor::tick);
        com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity,world)->{
            if (entity instanceof com.terminaldetector.drmd.world.contraption.BlockBodyEntity body
                    && !body.getCommandTags().isEmpty()) LunarDebrisBelt.loaded(world,body);
        });
        com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents.UNLOAD.register((server,world)->{
            if (PlanetScale.of(world)!=null) LunarDistricts.clearLab();
        });
    }

    private static void tick(ServerWorld world) {
        if (!ContinuumAltitudeProfile.hasCubicMoon(world)) return;
        long now = world.getTime();
        State state = state(world);
        if (!state.writable()) return;
        if (now % 20 == 0) {
            var access = WorldAccess.of(world);
            var scale = PlanetScale.of(world);
            if (scale!=null) LunarDistricts.of(scale).updateLab(world,access);
            for (int i = 0; i < NODES.length; i++) {
                if (state.severed(i)) continue;
                var cell = access.readIfLoaded(node(scale,i));
                if (cell.isPresent()) state.observe(i, cell.get().isOf(ModWorldBlocks.UNSTABLE_REACTOR), now);
            }
            state.advance(now);
            for (var player : world.getPlayers()) {
                var point = player.getPos();
                if (state.phase() == Phase.CRITICAL && (scale == null
                        ? ArchonMoon.contains(point.x, point.y, point.z) : scale.moonDepth(point.x,point.y,point.z)>=0)) {
                    player.sendMessage(Text.translatable("message.drmd.archon.escape", (state.remaining(now) + 19) / 20), true);
                } else if (now % 40 == 0 && state.phase() != Phase.DEFEATED) {
                    double field = shieldedField(world, state, point);
                    if (field > .05) player.sendMessage(Text.translatable("message.drmd.archon.emp", (int)Math.round(100 * field)), true);
                }
            }
        }
        if (state.phase() == Phase.CRITICAL || state.phase() == Phase.DEFEATED) openHatch(world, state);
        if (state.phase() == Phase.DEFEATED) {
            ArchonShellFragments.tick(world,state,now);
            LunarDebrisBelt.tick(world,state,now);
        }
    }

    /** Only consume cells authored as frangible lining. A changed block or a player's repair survives. */
    private static void openHatch(ServerWorld world, State state) {
        if (state.hatch >= HATCH_CELLS) return;
        var access = WorldAccess.of(world);
        int start = state.hatch;
        var scale = PlanetScale.of(world);
        int shift = scale == null ? 0 : scale.moonCenterY() - ArchonMoon.CENTER_Y;
        for (int n = 0; n < 16 && state.hatch < HATCH_CELLS; n++) {
            var pos = hatchPos(state.hatch).up(shift);
            var cell = access.readIfLoaded(pos);
            if (cell.isEmpty()) break;
            if (cell.get().isOf(Blocks.CRACKED_DEEPSLATE_TILES)) {
                if (!WorldEditSafety.mayChange(world, pos, null) || !world.removeBlock(pos, false)) break;
            }
            state.hatch++;
        }
        if (start != state.hatch) state.markDirty();
    }

    public static float guidanceScale(ServerWorld world, Vec3d position) {
        // The cheap spatial test keeps all normal-world shots and nearly all lunar shots off the persistence path.
        if (position.y < ContinuumAltitudeProfile.MOON_BASE_Y) return 1f;
        var scale = PlanetScale.of(world);
        if (position.y < node(scale,0).getY() - FIELD_RANGE || position.y > node(scale,2).getY() + FIELD_RANGE
                || Math.abs(position.x - ArchonMoon.CENTER_X) > FIELD_RANGE + 24
                || Math.abs(position.z - ArchonMoon.CENTER_Z) > FIELD_RANGE + 24
                || !ContinuumAltitudeProfile.hasCubicMoon(world)) return 1f;
        return (float)(1 - .75 * shieldedField(world, state(world), position));
    }

    /** A nearby plate or intact engineered wall between the receiver and its relay shields its electronics.
     * The short ray visits only confirmed blocks; normal flight outside an active field never casts it. */
    private static double shieldedField(ServerWorld world, State state, Vec3d point) {
        var scale = PlanetScale.of(world);
        double base = state.field(scale,point);
        if (base == 0) return 0;
        for (int i = 0; i < CORE; i++) {
            Vec3d towardRelay = Vec3d.ofCenter(node(scale,i)).subtract(point);
            double distance = towardRelay.length();
            if (distance >= FIELD_RANGE || distance <= 4) continue;
            var end = point.add(towardRelay.multiply(Math.min(8, distance - 4) / distance));
            boolean screened = BlockView.raycast(point, end, WorldAccess.of(world),
                    (access, probe) -> access.readIfLoaded(probe).filter(ArchonReactor::screensField).isPresent()
                            ? Boolean.TRUE : null, ignored -> Boolean.FALSE);
            if (screened) return base * .25;
        }
        return base;
    }

    private static boolean screensField(BlockState state) {
        return state.isOf(Blocks.COPPER_BLOCK) || state.isOf(Blocks.IRON_BLOCK)
                || state.isOf(Blocks.DEEPSLATE_TILES) || state.isOf(Blocks.CHISELED_STONE_BRICKS);
    }

    static final class State extends PersistentState {
        int seen, broken, hatch, shellMask;
        long beltMask;
        boolean beltWarning;

        /** A set bit belongs to the persistent entity, even if it later splits,
         * is captured, unloaded or destroyed. Only a failed publication rolls back. */
        boolean reserveDebris(int index) {
            if (!writable() || !failed || index<0 || index>=LunarDebrisBelt.COUNT
                    || (beltMask & (1L<<index))!=0) return false;
            beltMask|=1L<<index;
            markDirty();
            return true;
        }

        void releaseDebris(int index) {
            if (!writable() || index<0 || index>=LunarDebrisBelt.COUNT) return;
            beltMask &= ~(1L<<index);
            markDirty();
        }
        long breachTime = -1;
        boolean failed;
        private NbtCompound opaque;

        boolean writable() { return opaque == null; }
        boolean severed(int id) { return (broken & (1 << id)) != 0; }

        void observe(int id, boolean present, long time) {
            int bit = 1 << id;
            if (!writable() || severed(id)) return;
            if (present && (seen & bit) == 0) {
                seen |= bit;
                markDirty();
            } else if (!present && (seen & bit) != 0) sever(id, time);
        }

        void sever(int id, long time) {
            if (!writable() || severed(id)) return;
            seen |= 1 << id;
            broken |= 1 << id;
            if (id == CORE) breachTime = time;
            markDirty();
        }

        Phase phase() {
            if (failed) return Phase.DEFEATED;
            if (breachTime >= 0) return Phase.CRITICAL;
            return (broken & RELAYS) == RELAYS ? Phase.EXPOSED : Phase.SHIELDED;
        }

        Failure failure(long seed,PlanetScale scale) {
            if (!failed || !writable())return null;
            var core=node(scale,CORE);
            var key="drmd:lunar_megareactor/"+seed+"/"+breachTime+"/"+core.toShortString();
            var id=java.util.UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return new Failure(id,breachTime+ESCAPE_TICKS,core);
        }

        int remaining(long time) {
            int elapsed = (int)Math.clamp(time - breachTime, 0L, (long)ESCAPE_TICKS);
            return ReactorEscapeWindow.remaining(ESCAPE_TICKS, elapsed);
        }

        void advance(long time) {
            if (writable() && phase() == Phase.CRITICAL && remaining(time) == 0) {
                failed = true;
                markDirty();
            }
        }

        double field(Vec3d pos) { return field(null,pos); }

        double field(PlanetScale scale, Vec3d pos) {
            if (!writable() || failed || !Double.isFinite(pos.lengthSquared())) return 0;
            double field = 0;
            for (int i = 0; i < CORE; i++) {
                if (((seen & ~broken) & 1 << i) == 0) continue;
                double d2 = node(scale,i).getSquaredDistance(pos);
                if (d2 < FIELD_RANGE * FIELD_RANGE) field = Math.max(field, 1 - Math.sqrt(d2) / FIELD_RANGE);
            }
            return field;
        }

        static State read(NbtCompound n, RegistryWrapper.WrapperLookup lookup) {
            var state = new State();
            if (!n.contains("schema", NbtElement.INT_TYPE) || n.getInt("schema") != 1
                    || !n.contains("seen", NbtElement.INT_TYPE) || !n.contains("broken", NbtElement.INT_TYPE)
                    || !n.contains("breach", NbtElement.LONG_TYPE) || !n.contains("hatch", NbtElement.INT_TYPE)
                    || !n.contains("failed", NbtElement.BYTE_TYPE)) { state.opaque = n.copy(); return state; }
            int seen = n.getInt("seen"), broken = n.getInt("broken"), hatch = n.getInt("hatch");
            long breach = n.getLong("breach");
            boolean failed = n.getBoolean("failed"), coreGone = (broken & (1 << CORE)) != 0;
            int shellMask = n.getInt("shellMask");
            long belt=n.getLong("lunarBeltMask");
            if (n.contains("shellMask") && !n.contains("shellMask", NbtElement.INT_TYPE)
                    || n.contains("lunarBeltMask") && !n.contains("lunarBeltMask",NbtElement.LONG_TYPE)
                    || belt!=0 && !failed
                    || (shellMask & ~ArchonShellFragments.ALL) != 0 || shellMask != 0 && !failed
                    || (seen & ~15) != 0 || (broken & ~seen) != 0 || breach < -1
                    || breach > Long.MAX_VALUE-ESCAPE_TICKS || coreGone != (breach >= 0)
                    || (failed || hatch > 0) && !coreGone || hatch < 0 || hatch > HATCH_CELLS) {
                state.opaque = n.copy();
                return state;
            }
            state.beltMask=belt;
            state.seen = seen; state.broken = broken; state.breachTime = breach; state.failed = failed; state.hatch = hatch; state.shellMask = shellMask;
            return state;
        }

        @Override public NbtCompound writeNbt(NbtCompound n, RegistryWrapper.WrapperLookup lookup) {
            if (!writable()) return opaque.copy();
            n.putInt("schema", 1); n.putInt("seen", seen); n.putInt("broken", broken);
            n.putLong("breach", breachTime); n.putInt("hatch", hatch); n.putBoolean("failed", failed);
            if (shellMask != 0) n.putInt("shellMask", shellMask);
            if (beltMask != 0) n.putLong("lunarBeltMask",beltMask);
            return n;
        }
    }
}
