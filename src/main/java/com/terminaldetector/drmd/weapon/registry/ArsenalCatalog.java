package com.terminaldetector.drmd.weapon.registry;

import com.terminaldetector.drmd.weapon.items.ModItems;
import net.minecraft.item.Item;
import net.minecraft.text.Text;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Closed Descent arsenal for the strong MC release.
 *
 * <p>Everything outside this catalog stays registered for save compatibility but is
 * hidden from the creative tab and {@code /d6 weapons give_all}.
 */
public final class ArsenalCatalog {
	private ArsenalCatalog() {}

	public enum Family {
		LASER, BLASTER, ROCKET, MINE, UNIQUE, DRILL, BUILD, ORDNANCE
	}

	public record Entry(String id, Family family, Text hudSlot) {}

	private static final Map<String, Entry> BY_ID = new LinkedHashMap<>();

	static {
		// 1) Five laser installations — Descent travel-time bolts from modules
		put("laser", Family.LASER);
		put("laser_pulse", Family.LASER);
		put("quad_laser", Family.LASER);
		put("mega_laser", Family.LASER);
		put("laser_prism", Family.LASER);

		// 2) Blasters — Spreadfire / Fusion / Vulcan / Gatling / Plasma
		put("spread", Family.BLASTER);
		put("fusion", Family.BLASTER);
		put("vulcan", Family.BLASTER);
		put("gatling", Family.BLASTER);
		put("plasma", Family.BLASTER);

		// 2b) Descent 2 super primaries — the halves of the canon that were never ported
		put("gauss", Family.BLASTER);
		put("helix", Family.BLASTER);
		put("phoenix", Family.BLASTER);
		put("omega", Family.BLASTER);

		// 3) Secondaries — the launched half. Canon names, because these are named weapons and not
		// weights: the generic rocket_* ids were the placeholder, not the other way round.
		put("concussion", Family.ROCKET);
		put("homing", Family.ROCKET);
		put("smart_missile", Family.ROCKET);
		put("mega_missile", Family.ROCKET);

		// 3b) Descent 2 super secondaries — one older brother per D1 secondary, same as the primaries.
		// The fifth pair is Proximity Bomb → Smart Mine, and both of those are laid, so they sit in
		// the mine family below rather than here.
		put("flash", Family.ROCKET);
		put("guided", Family.ROCKET);
		put("mercury", Family.ROCKET);
		put("earthshaker", Family.ROCKET);

		// 3c) Two weights that predate the port and answer to nothing in the canon. Kept because they
		// are somebody's loadout by now, named so they do not read as Descent weapons.
		put("rocket_dual", Family.ROCKET);
		put("rocket_heavy", Family.ROCKET);

		// 4) Air mines (no gravity mines) — mine_prox and mine_smart are secondaries 3 and 8 of the
		// canon bank; the other two are extras like the rockets above.
		put("mine_prox", Family.MINE);
		put("mine_plasma", Family.MINE);
		put("mine_energy", Family.MINE);
		put("mine_smart", Family.MINE);

		// 5) Unique
		put("bfg", Family.UNIQUE);
		put("beam_lance", Family.UNIQUE);
		put("warp", Family.UNIQUE);
		put("gravity_swarm", Family.UNIQUE);
		put("gravy_railgun", Family.UNIQUE);
		put("gravity_shift", Family.UNIQUE);

		// 6) Droppable bomb bay (cluster / rocket / guided…) — kept for release
		put("bomb_tnt", Family.ORDNANCE);
		put("bomb_cluster", Family.ORDNANCE);
		put("bomb_heavy_cluster", Family.ORDNANCE);
		put("bomb_rocket", Family.ORDNANCE);
		put("bomb_incendiary", Family.ORDNANCE);
		put("bomb_guided", Family.ORDNANCE);
		put("laser_designator", Family.ORDNANCE);
	}

	private static void put(String id, Family family) {
		BY_ID.put(id, new Entry(id, family, Text.translatable("hud.drmd.slot." + id)));
	}

	public static boolean isOpen(String weaponId) {
		return BY_ID.containsKey(weaponId);
	}

	public static Entry get(String weaponId) {
		return BY_ID.get(weaponId);
	}

	public static List<Entry> all() {
		return List.copyOf(BY_ID.values());
	}

	public static List<Entry> family(Family family) {
		return BY_ID.values().stream().filter(e -> e.family == family).toList();
	}

	/** Items shown in the creative weapons group (combat closed set). */
	public static Item[] creativeWeapons() {
		return new Item[]{
				ModItems.LASER,
				ModItems.LASER_PULSE,
				ModItems.QUAD_LASER,
				ModItems.MEGA_LASER,
				ModItems.LASER_PRISM,
				ModItems.SPREAD,
				ModItems.FUSION,
				ModItems.VULCAN,
				ModItems.GATLING,
				ModItems.PLASMA,
				ModItems.CONCUSSION,
				ModItems.HOMING,
				ModItems.SMART_MISSILE,
				ModItems.MEGA_MISSILE,
				ModItems.FLASH,
				ModItems.GUIDED,
				ModItems.MERCURY,
				ModItems.EARTHSHAKER,
				ModItems.ROCKET_DUAL,
				ModItems.ROCKET_HEAVY,
				ModItems.MINE_PROX,
				ModItems.MINE_PLASMA,
				ModItems.MINE_ENERGY,
				ModItems.MINE_SMART,
				ModItems.BFG,
				ModItems.BEAM_LANCE,
				ModItems.WARP,
				ModItems.GRAVITY_SWARM,
				ModItems.GRAVY_RAILGUN,
				ModItems.GRAVITY_SHIFTER,
				ModItems.BOMB_TNT,
				ModItems.BOMB_CLUSTER,
				ModItems.BOMB_HEAVY_CLUSTER,
				ModItems.BOMB_CLUSTER_VIRUS_NETHER,
				ModItems.BOMB_CLUSTER_VIRUS_SCULK,
				ModItems.BOMB_CLUSTER_LASER,
				ModItems.BOMB_ROCKET,
				ModItems.BOMB_INCENDIARY,
				ModItems.BOMB_GUIDED,
				ModItems.LASER_DESIGNATOR
		};
	}

	/** HUD primary/secondary style list order. */
	public static Item[] hudPrimaryOrder() {
		return new Item[]{
				ModItems.LASER, ModItems.VULCAN, ModItems.SPREAD, ModItems.PLASMA, ModItems.FUSION, ModItems.GATLING
		};
	}

	/** Bank order: the four launched D1 secondaries, then each one's D2 super, then the extras. */
	public static Item[] hudMissileOrder() {
		return new Item[]{
				ModItems.CONCUSSION, ModItems.HOMING, ModItems.SMART_MISSILE, ModItems.MEGA_MISSILE,
				ModItems.FLASH, ModItems.GUIDED, ModItems.MERCURY, ModItems.EARTHSHAKER,
				ModItems.ROCKET_DUAL, ModItems.ROCKET_HEAVY
		};
	}

	public static Item[] hudMineOrder() {
		return new Item[]{
				ModItems.MINE_PROX, ModItems.MINE_PLASMA, ModItems.MINE_ENERGY, ModItems.MINE_SMART
		};
	}

	/** Legacy placeholder ids kept registered but not in the open set. */
	public static Set<String> retiredIds() {
		return Set.of(
				"mg", "heavy", "rockets", "flak", "railmk2", "frag",
				"overdrive", "shockwave", "darklance", "darkfield", "energytrap", "gravmine",
				"plasmamine", "reactor", "telefrag", "whiplash",
				// The generic weights the secondaries wore before their own names came back.
				"rocket_light", "rocket_offense", "rocket_triple", "rocket_mega"
		);
	}

	/**
	 * What each renamed weapon used to be called.
	 *
	 * <p>Anything that filed something away under a weapon id — workshop layouts are the live case —
	 * has to be able to find it again after the rename, so the old key stays readable. Only the
	 * lookups consult this; nothing writes under the old name any more.
	 */
	public static Map<String, String> legacyIdOf() {
		return Map.of(
				"concussion", "rocket_light",
				"homing", "rocket_offense",
				"smart_missile", "rocket_triple",
				"mega_missile", "rocket_mega"
		);
	}
}
