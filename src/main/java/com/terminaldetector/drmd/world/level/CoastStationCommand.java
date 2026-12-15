package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import com.terminaldetector.drmd.network.ModNetworking.CoastStationPayload;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.UUID;
import java.util.WeakHashMap;

import static com.terminaldetector.drmd.world.level.CoastStation.CENTER;
import static net.minecraft.server.command.CommandManager.literal;

/** Remote survey of the north bay. Only the explicit operator retrofit may edit live cubes. */
public final class CoastStationCommand {
    private CoastStationCommand() {}
    private static final int[] RANGES = {1000, 5000, 10000, 20000, 50000};
    private static final BlockPos MARKER = CENTER.up();
    private static final PersistentState.Type<Survey> TYPE =
            new PersistentState.Type<>(Survey::new, Survey::read, null);

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> {
            var view = literal("view").executes(c -> show(c.getSource(), 0));
            for (int range : RANGES) {
                view.then(literal(Integer.toString(range)).executes(c -> show(c.getSource(), range)));
            }
            dispatcher.register(literal("drmdcoast").executes(c -> show(c.getSource(), 0)).then(view)
                    .then(literal("install").requires(s -> s.hasPermissionLevel(2))
                            .executes(c -> preview(c.getSource()))
                            .then(literal("confirm").executes(c -> begin(c.getSource().getPlayerOrThrow())))
                            .then(literal("cancel").executes(c -> cancel(c.getSource())))));
        });
        ServerTickEvents.END_WORLD_TICK.register(CoastStationCommand::tick);
    }

    private static int show(ServerCommandSource source, int range) {
        ServerWorld world = source.getWorld();
        if (!World.OVERWORLD.equals(world.getRegistryKey())) return wrongWorld(source);
        Survey survey = survey(world);
        survey.observe(world);
        if (range == 0) {
            String status = survey.job != null ? "монтаж, осталось секций " + survey.job.pending.size()
                    : survey.visible() ? survey.verified ? "обнаружена" : "по данным генератора"
                    : "не обнаружена";
            source.sendFeedback(() -> Text.literal("Северная бухта • " + status + " • центр "
                    + CENTER.toShortString()), false);
            for (int i=0; i<CoastStation.WINGS; i++) {
                String line = "Локатор " + (i+1) + " • пульт " + CoastStation.core(i).toShortString()
                        + " • зеркало " + CoastStation.dish(i).toShortString();
                source.sendFeedback(() -> Text.literal(line), false);
            }
            if (survey.visible()) suggest(source, "Причал", CENTER.add(0, 1, 52), 0);
            suggest(source, "Обзор", CENTER.add(0, 108, 160), 19);
            if (!survey.visible() && source.hasPermissionLevel(2))
                source.sendFeedback(() -> Text.literal("Ручная установка • /drmdcoast install"), false);
        }
        // Match the EGL survey exactly: aim at (128.5,109.5,-87.5) from above the northern horizon.
        Vec3d target = Vec3d.ofCenter(CENTER).add(0, 35, 0);
        Vec3d offset = new Vec3d(-.42, .17, -.89).normalize();
        double yaw = Math.toDegrees(Math.atan2(offset.x, -offset.z));
        double pitch = Math.toDegrees(Math.asin(offset.y));
        for (int distance : RANGES) {
            if (range != 0 && distance != range) continue;
            Vec3d feet = target.add(offset.multiply(distance)).subtract(0, 1.62, 0);
            BlockPos at = BlockPos.ofFloored(feet);
            if (!world.getWorldBorder().contains(at)) continue;
            String label = distance + " м" + (world.isOutOfHeightLimit(at) ? " (выше границы строительства)" : "");
            suggest(source, label, String.format(Locale.ROOT, "/tp @s %.4f %.4f %.4f %.6f %.6f",
                    feet.x, feet.y, feet.z, yaw, pitch));
        }
        return 1;
    }

    private static void suggest(ServerCommandSource source, String label, BlockPos at, double pitch) {
        if (!source.getWorld().getWorldBorder().contains(at) || source.getWorld().isOutOfHeightLimit(at)) return;
        String command = String.format(Locale.ROOT, "/tp @s %d %d %d %d %.3f",
                at.getX(), at.getY(), at.getZ(), at.getZ() > CENTER.getZ() ? 180 : 0, pitch);
        suggest(source, label, command);
    }

    private static void suggest(ServerCommandSource source, String label, String command) {
        source.sendFeedback(() -> Text.literal(label + "  ").append(Text.literal(command)
                .styled(s -> s.withUnderline(true).withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command)))), false);
    }

    private static int wrongWorld(ServerCommandSource source) {
        source.sendError(Text.literal("Северная бухта находится в Верхнем мире."));
        return 0;
    }

    private static int preview(ServerCommandSource source) {
        if (!World.OVERWORLD.equals(source.getWorld().getRegistryKey())) return wrongWorld(source);
        source.sendFeedback(() -> Text.literal("Область " + CENTER.add(-144,-42,-64).toShortString()
                + " … " + CENTER.add(144,90,64).toShortString()
                + ". Монтаж в загруженном воздухе и воде. Существующие твёрдые блоки останутся."
                + " Для запуска рядом со станцией • /drmdcoast install confirm"
                + " • остановить без отката • /drmdcoast install cancel"), false);
        suggest(source, "Обзор", CENTER.add(0,108,160), 19);
        return 1;
    }

    private static int begin(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        if (!World.OVERWORLD.equals(world.getRegistryKey())) return wrongWorld(player.getCommandSource());
        Survey survey = survey(world);
        if (survey.job != null) {
            player.sendMessage(Text.literal("Монтаж уже выполняется. Осталось секций " + survey.job.pending.size()), false);
            return 0;
        }
        if (!player.getAbilities().allowModifyWorld || player.isSpectator() || world.isOutOfHeightLimit(CENTER.down(42))
                || world.isOutOfHeightLimit(CENTER.up(90))) {
            player.sendMessage(Text.literal("Проверь режим игрока и доступную высоту мира."), false);
            return 0;
        }
        var marker = WorldAccess.of(world).readIfLoaded(MARKER).orElse(null);
        if (marker == null || !(marker.isAir() || marker.isOf(Blocks.WATER) || marker.isOf(Blocks.LODESTONE))
                || !WorldEditSafety.mayChange(world, MARKER, player)) {
            player.sendMessage(Text.literal("Загрузи район центра и проверь доступ к маркеру " + MARKER.toShortString()), false);
            return 0;
        }
        survey.job = new Install(player.getUuid());
        player.sendMessage(Text.literal("Монтаж начат • для прогресса /drmdcoast"), false);
        return 1;
    }

    private static int cancel(ServerCommandSource source) {
        if (!World.OVERWORLD.equals(source.getWorld().getRegistryKey())) return wrongWorld(source);
        Survey survey = survey(source.getWorld());
        if (survey.job == null) return 0;
        survey.job = null;
        source.sendFeedback(() -> Text.literal("Монтаж остановлен. Установленные блоки сохранены."), false);
        return 1;
    }

    private static Survey survey(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, "drmd_coast_station");
    }

    // Version 7 first reserved this bay. Older saves need a physically observed station.
    static void onProfile(ServerWorld world, int creationVersion) {
        survey(world).generated = creationVersion >= 7 && PlanetScale.of(world) != null;
    }

    private static void tick(ServerWorld world) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())) return;
        Survey survey = survey(world);
        if (survey.job != null && survey.job.advance(world)) survey.job = null;
        if (world.getTime() % 10 != 0) return;
        survey.sent.keySet().removeIf(p -> p.getServerWorld() != world);
        if (world.getPlayers().isEmpty()) return;
        survey.observe(world);
        boolean visible = survey.visible();
        for (var player : world.getPlayers()) {
            // Refresh after dimension switches or a client world reload even without a server-side change.
            if (survey.sent.get(player) == Boolean.valueOf(visible) && world.getTime() % 100 != 0) continue;
            if (!ServerPlayNetworking.canSend(player, CoastStationPayload.ID)) continue;
            ServerPlayNetworking.send(player, new CoastStationPayload(visible ? CENTER : null));
            survey.sent.put(player, visible);
        }
    }

    private static final class Survey extends PersistentState {
        boolean verified, present, generated;
        Install job;
        final WeakHashMap<ServerPlayerEntity, Boolean> sent = new WeakHashMap<>();

        boolean visible() {
            return job == null && (verified ? present : generated);
        }

        void observe(ServerWorld world) {
            if (job != null) return;
            // A previously generated area without the marker overrides the generator prediction.
            var access = WorldAccess.of(world);
            var state = access.readIfLoaded(MARKER).orElse(null);
            if (state == null) return;
            boolean found = state.isOf(Blocks.LODESTONE)
                    && access.readIfLoaded(CENTER).filter(s -> s.isOf(Blocks.SEA_LANTERN)).isPresent();
            if (!verified || present != found) {
                verified = true;
                present = found;
                markDirty();
            }
        }

        static Survey read(NbtCompound tag, RegistryWrapper.WrapperLookup lookup) {
            Survey survey = new Survey();
            survey.verified = tag.contains("present");
            survey.present = tag.getBoolean("present");
            return survey;
        }

        @Override public NbtCompound writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup lookup) {
            if (verified) tag.putBoolean("present", present);
            return tag;
        }
    }

    private static final class Section {
        final BlockPos min;
        int offset;
        Section(BlockPos min) { this.min = min; }
    }

    /** Work follows loaded sections as the operator moves. No chunk tickets or deferred world edits on restart. */
    private static final class Install {
        private static final int SCANS = 16384, READS = 768, WRITES = 384;
        final UUID operator;
        final ArrayDeque<Section> pending = new ArrayDeque<>();
        int placed, skipped;
        long nextHint;

        Install(UUID operator) {
            this.operator = operator;
            var lo = CENTER.add(-144,-42,-64);
            var hi = CENTER.add(144,90,64);
            for (int y = lo.getY() & ~15; y <= hi.getY(); y+=16)
                for (int z = lo.getZ() & ~15; z <= hi.getZ(); z+=16)
                    for (int x = lo.getX() & ~15; x <= hi.getX(); x+=16)
                        if (CoastStation.intersects(x,y,z)) pending.add(new Section(new BlockPos(x,y,z)));
        }

        boolean advance(ServerWorld world) {
            var player = world.getServer().getPlayerManager().getPlayer(operator);
            if (player == null || player.getServerWorld() != world || !player.isAlive() || player.isSpectator()
                    || !player.hasPermissionLevel(2) || !player.getAbilities().allowModifyWorld) return true;
            WorldAccess access = WorldAccess.of(world);
            int scans = 0, reads = 0, writes = 0, attempts = Math.min(pending.size(), 32);
            while (attempts-- > 0 && scans < SCANS && reads < READS && writes < WRITES) {
                Section section = pending.removeFirst();
                if (!access.isVolumeAvailable(access.cubeAt(section.min))) {
                    pending.addLast(section);
                    continue;
                }
                boolean stalled = false;
                while (section.offset < 4096 && scans < SCANS && reads < READS && writes < WRITES) {
                    int i = section.offset++;
                    scans++;
                    int x = section.min.getX() + (i & 15), z = section.min.getZ() + (i >> 4 & 15),
                            y = section.min.getY() + (i >> 8);
                    var target = CoastStation.sample(x,y,z);
                    if (target == null) continue;
                    var pos = new BlockPos(x,y,z);
                    // The survey marker commits last, so an interrupted retrofit cannot
                    // advertise an unbuilt array to clients in an older save.
                    if (MARKER.equals(pos)) continue;
                    reads++;
                    var old = access.readIfLoaded(pos).orElse(null);
                    if (old == null || !WorldEditSafety.neighbourhoodLoaded(world, pos)) {
                        section.offset--;
                        stalled = true;
                        break;
                    }
                    if (old.equals(target)) continue;
                    if (!(old.isAir() || old.isOf(Blocks.WATER)) || old.hasBlockEntity()
                            || !WorldEditSafety.mayChange(world, pos, player)) {
                        skipped++;
                        continue;
                    }
                    writes++;
                    if (world.setBlockState(pos, target, Block.NOTIFY_LISTENERS | Block.FORCE_STATE)) placed++;
                    else skipped++;
                }
                if (stalled) pending.addLast(section);
                else if (section.offset < 4096) pending.addFirst(section);
            }
            if (pending.isEmpty()) {
                var old = access.readIfLoaded(MARKER).orElse(null);
                if (old == null || !WorldEditSafety.neighbourhoodLoaded(world, MARKER)) {
                    if (world.getTime() >= nextHint) {
                        nextHint = world.getTime() + 200;
                        player.sendMessage(Text.literal("Для завершения подлети к " + MARKER.toShortString()), false);
                    }
                    return false;
                }
                if (!old.isOf(Blocks.LODESTONE)) {
                    if ((old.isAir() || old.isOf(Blocks.WATER)) && WorldEditSafety.mayChange(world, MARKER, player)
                            && world.setBlockState(MARKER, Blocks.LODESTONE.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE)) placed++;
                    else skipped++;
                }
                player.sendMessage(Text.literal("Северная бухта • установлено " + placed
                        + " • пропущено занятых или недоступных " + skipped), false);
                return true;
            }
            if (scans < 64 && writes == 0 && world.getTime() >= nextHint) {
                nextHint = world.getTime() + 200;
                player.sendMessage(Text.literal("Для продолжения подлети к " + pending.getFirst().min.toShortString()
                        + " • осталось секций " + pending.size()), false);
            }
            return false;
        }
    }
}
