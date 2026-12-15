package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.entity.FlightEnemyKind;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.mob.MobEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Variant names match LunarHostileEncounters. Browsing needs only the registered types and game data. */
final class BestiaryIndex {
    enum Category { ALL, AIR, DRONES, GROUND, TRIPODS, SPECIAL }
    enum Model { FLIGHT, DRONE, TRIPOD, SCANNER, MINE, SEEKER, INFANTRY, SPIDER, KEEPER, REACTOR, FORM, BOSS_FORM }

    record Entry(String id, Category category, Model model, AiRole role, FlightEnemyKind flight, TripodClass walker) {
        Entry(String id, Category category, Model model) {
            this(id, category, model, null, null, null);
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
                case KEEPER -> ModEntities.REACTOR_KEEPER;
                case REACTOR -> ModEntities.END_REACTOR_BOSS;
                case FORM, BOSS_FORM -> ModEntities.SUBSPACE_FORM;
            };
        }
    }

    private static List<Entry> roster() {
        var entries = new ArrayList<Entry>();
        for (var kind : FlightEnemyKind.values())
            entries.add(new Entry(kind.id, Category.AIR, Model.FLIGHT, kind.defaultRole, kind, null));
        entries.add(new Entry("scanner", Category.AIR, Model.SCANNER));
        entries.add(new Entry("oblivion_seeker", Category.AIR, Model.SEEKER));
        entries.add(new Entry("air_mine", Category.AIR, Model.MINE));
        for (var role : AiRole.values())
            entries.add(new Entry("drone_" + role.id, Category.DRONES, Model.DRONE, role, null, null));
        entries.add(new Entry("shapes_laser", Category.GROUND, Model.INFANTRY));
        entries.add(new Entry("shapes_rocket", Category.GROUND, Model.INFANTRY));
        entries.add(new Entry("spider_turret", Category.GROUND, Model.SPIDER));
        for (var walker : TripodClass.values()) {
            String key = walker == TripodClass.LIGHT ? "tripod" : "tripod_" + walker.id();
            entries.add(new Entry(key, Category.TRIPODS, Model.TRIPOD, null, null, walker));
        }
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
