package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.entity.FlightEnemyKind;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.world.enclave.CyberGolemKind;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.mob.MobEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Patrol ids match LunarHostileEncounters. The pilot, hangar and boss sections have independent access paths. */
final class BestiaryIndex {
    enum Category { ALL, AIR, DRONES, GROUND, TRIPODS, HULLS, SPECIAL }
    enum Model {
        FLIGHT, DRONE, TRIPOD, SCANNER, MINE, SEEKER, INFANTRY, SPIDER, GOLEM, KEEPER, REACTOR, FORM, BOSS_FORM,
        SUPPORTER, CUBE_GUARD, PRIME_DRAGON, PRIME_WITHER, UFO, CARRIER, SWIFT, STRIDER, ATLAS;

        int chassis() { return switch (this) { case SWIFT -> 0; case STRIDER -> 1; case ATLAS -> 2; default -> -1; }; }
    }

    record Entry(String id, Category category, Model model, AiRole role, FlightEnemyKind flight,
                 TripodClass walker, CyberGolemKind golem) {
        Entry(String id, Category category, Model model) {
            this(id, category, model, null, null, null, null);
        }

        /** The actual item name doubles as a search phrase in Creative. No command or synthetic summon. */
        String creativeItem() {
            return switch (model) {
                case FLIGHT, TRIPOD, SCANNER, MINE, SEEKER, SPIDER, KEEPER, CUBE_GUARD -> "spawn_egg_" + id;
                case DRONE -> "spawn_egg_" + role.id;
                case INFANTRY -> id.equals("shapes_laser") ? "spawn_egg_shapes_infantry" : "spawn_egg_shapes_rocket";
                case PRIME_DRAGON, PRIME_WITHER -> id + "_call";
                case UFO, CARRIER -> "sky_ufo_beacon";
                case SWIFT, STRIDER, ATLAS -> "mech_hangar";
                case SUPPORTER, REACTOR, FORM, BOSS_FORM, GOLEM -> null;
            };
        }

        EntityType<? extends MobEntity> type() {
            return switch (model) {
                case FLIGHT -> flight.entityType();
                case DRONE -> ModEntities.DRONE;
                case TRIPOD -> ModEntities.TRIPOD;
                case SCANNER -> ModEntities.SCANNER;
                case MINE -> ModEntities.AIR_MINE;
                case SEEKER -> ModEntities.OBLIVION_SEEKER;
                case INFANTRY -> ModEntities.SHAPES_INFANTRY;
                case SPIDER -> ModEntities.SPIDER_TURRET;
                case GOLEM -> EntityType.IRON_GOLEM;
                case KEEPER -> ModEntities.REACTOR_KEEPER;
                case REACTOR -> ModEntities.END_REACTOR_BOSS;
                case FORM, BOSS_FORM -> ModEntities.SUBSPACE_FORM;
                case SUPPORTER -> ModEntities.SUPPORTER;
                case CUBE_GUARD -> ModEntities.CUBE_GUARD;
                case PRIME_DRAGON -> EntityType.ENDER_DRAGON;
                case PRIME_WITHER -> EntityType.WITHER;
                case UFO, CARRIER, SWIFT, STRIDER, ATLAS ->
                        throw new IllegalStateException("Physical hulls use blueprint statistics");
            };
        }
    }

    private static List<Entry> roster() {
        var entries = new ArrayList<Entry>();
        for (var kind : FlightEnemyKind.values())
            entries.add(new Entry(kind.id, Category.AIR, Model.FLIGHT, kind.defaultRole, kind, null, null));
        entries.add(new Entry("scanner", Category.AIR, Model.SCANNER));
        entries.add(new Entry("oblivion_seeker", Category.AIR, Model.SEEKER));
        entries.add(new Entry("air_mine", Category.AIR, Model.MINE));
        entries.add(new Entry("cube_guard", Category.AIR, Model.CUBE_GUARD));
        for (var role : AiRole.values())
            entries.add(new Entry("drone_" + role.id, Category.DRONES, Model.DRONE, role, null, null, null));
        entries.add(new Entry("supporter", Category.DRONES, Model.SUPPORTER));
        entries.add(new Entry("shapes_laser", Category.GROUND, Model.INFANTRY));
        entries.add(new Entry("shapes_rocket", Category.GROUND, Model.INFANTRY));
        entries.add(new Entry("spider_turret", Category.GROUND, Model.SPIDER));
        for (var kind : CyberGolemKind.values()) {
            var category = kind == CyberGolemKind.ARCHON ? Category.SPECIAL : Category.GROUND;
            entries.add(new Entry("golem_" + kind.id, category, Model.GOLEM, null, null, null, kind));
        }
        for (var walker : TripodClass.values()) {
            String key = walker == TripodClass.LIGHT ? "tripod" : "tripod_" + walker.id();
            entries.add(new Entry(key, Category.TRIPODS, Model.TRIPOD, null, null, walker, null));
        }
        entries.add(new Entry("sky_ufo", Category.HULLS, Model.UFO));
        entries.add(new Entry("mothership", Category.HULLS, Model.CARRIER));
        entries.add(new Entry("mech_swift", Category.HULLS, Model.SWIFT));
        entries.add(new Entry("mech_strider", Category.HULLS, Model.STRIDER));
        entries.add(new Entry("mech_atlas", Category.HULLS, Model.ATLAS));
        entries.add(new Entry("prime_dragon", Category.SPECIAL, Model.PRIME_DRAGON));
        entries.add(new Entry("prime_wither", Category.SPECIAL, Model.PRIME_WITHER));
        entries.add(new Entry("reactor_keeper", Category.SPECIAL, Model.KEEPER));
        entries.add(new Entry("end_reactor_boss", Category.SPECIAL, Model.REACTOR));
        entries.add(new Entry("subspace_form", Category.SPECIAL, Model.FORM));
        entries.add(new Entry("subspace_boss", Category.SPECIAL, Model.BOSS_FORM));
        return List.copyOf(entries);
    }

    private static final List<Entry> ALL = roster();
    private List<Entry> list = ALL;
    private Category category = Category.ALL;
    private int selected;

    Category category() { return category; }
    List<Entry> entries() { return list; }
    int selected() { return selected; }
    Entry current() { return list.get(selected); }
    int first(int rows) { return selected / rows * rows; }
    void select(int index) { selected = Math.floorMod(index, list.size()); }

    void filter(Category next) {
        Entry previous = current();
        category = next;
        list = next == Category.ALL ? ALL : ALL.stream().filter(e -> e.category == next).toList();
        selected = Math.max(0, list.indexOf(previous));
    }

    static String categoryKey(Category category) {
        return "category." + category.name().toLowerCase(Locale.ROOT);
    }
}
