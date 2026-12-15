package com.terminaldetector.drmd.energy;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.weapon.core.DescentLaserFire;
import com.terminaldetector.drmd.weapon.core.DescentMineFire;
import com.terminaldetector.drmd.weapon.core.DescentRocketFire;
import com.terminaldetector.drmd.weapon.core.MegaBeamFire;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import com.terminaldetector.drmd.weapon.items.FusionCannonItem;
import com.terminaldetector.drmd.weapon.registry.WeaponDef;
import com.terminaldetector.drmd.world.engineer.EngineerTools;
import net.minecraft.item.ItemStack;

import java.util.function.BooleanSupplier;

/** Shared capacitor only. Gravity has its own charge and physical cartridges consume items. */
public final class ModuleEnergy {
    public static final int BEAM_INTERVAL = 2;
    public static final int MINING_INTERVAL = 4;
    public static final int TUNNEL_INTERVAL = 3;
    public static final float TUNNEL_PULSE = 3f;

    private ModuleEnergy() {}

    /** One normal tap (or one sustained pulse), then nominal demand at maximum cadence. */
    public record Budget(float burst, float perSecond) {
        static final Budget NONE = new Budget(0, 0);

        static Budget repeating(float cost, int interval) {
            return cost > 0 ? new Budget(cost, cost * 20f / interval) : NONE;
        }
    }

    public static float regen(String preset) {
        return EnergySystem.regenPerSecond(EnergyPreset.fromId(preset).weapons);
    }

    public static int cooldownTicks(WeaponDef def) {
        return Math.max(1, (int) (def.fireRate * 20));
    }

    /** Price of an ordinary activation. Sustained and charged items bill at pulse/release. */
    public static float tapCost(WeaponDef def, ItemStack stack) {
        if ("laser".equals(def.behavior)) return DescentLaserFire.primaryEnergy(DescentLaserFire.levelOf(stack));
        if (def.energyCost > 0) return def.energyCost;
        return switch (def.behavior) {
            case "laser_pulse" -> 2.5f;
            case "laser_prism" -> 6f;
            case "mine_prox", "mine_plasma", "mine_energy", "mine_smart", "deploy", "plasmamine",
                    "gravmine", "energytrap", "darkfield" -> DescentMineFire.Kind.fromBehavior(def.behavior).energy;
            default -> "rocket".equals(def.category) || def.behavior.startsWith("rocket")
                    ? DescentRocketFire.Kind.fromBehavior(def.behavior).energy : 0;
        };
    }

    public static Budget module(ItemStack stack) {
        if (stack.isEmpty()) return Budget.NONE;
        var item = stack.getItem();
        if (item instanceof EngineerTools.MiningLaserItem drill) return Budget.repeating(drill.pulseCost(), MINING_INTERVAL);
        if (item instanceof EngineerTools.TunnelLaserItem) return Budget.repeating(TUNNEL_PULSE, TUNNEL_INTERVAL);
        if (!(item instanceof DescentWeaponItem weapon) || weapon.gravityMode() != null) return Budget.NONE;
        var def = weapon.getDef();
        return switch (def.behavior) {
            case "mega_laser" -> Budget.repeating(MegaBeamFire.TICK_ENERGY, BEAM_INTERVAL);
            case "fusion" -> Budget.repeating(FusionCannonItem.BASE_COST, FusionCannonItem.TAP_COOLDOWN);
            default -> Budget.repeating(tapCost(def, stack), cooldownTicks(def));
        };
    }

    /** Arguments in logical order 1, 2, 3, 4, 1R, 2R. Omit the engine socket. */
    public static Budget loadout(ItemStack... modules) {
        float burst = 0, rate = 0;
        next: for (int i = 0; i < modules.length; i++) {
            var current = modules[i];
            if (current.isEmpty()) continue;
            for (int j = 0; j < i; j++) {
                if (modules[j] == current) continue next; // Two bindings falling back to the same hand.
                if (modules[j].getItem() == current.getItem()
                        && sharesActivation(j, i, continuous(current))) continue next;
            }
            Budget quote = module(current);
            burst += quote.burst;
            rate += quote.perSecond;
        }
        return new Budget(burst, rate);
    }

    private static boolean continuous(ItemStack stack) {
        var item = stack.getItem();
        return item instanceof EngineerTools.MiningLaserItem || item instanceof EngineerTools.TunnelLaserItem
                || item instanceof FusionCannonItem
                || item instanceof DescentWeaponItem w && "mega_laser".equals(w.getDef().behavior);
    }

    static boolean sharesActivation(int first, int second, boolean held) {
        return !held || (first == 0 || first == 1) && second == first + 4;
    }

    /** Reserve before changing the world. A rejected action returns only its own reservation. */
    public static boolean activate(DescentPlayerData data, float cost, BooleanSupplier action) {
        if (!EnergySystem.tryConsume(data, "weapons", cost)) return false;
        if (action.getAsBoolean()) return true;
        if (cost > 0) EnergySystem.add(data, cost);
        return false;
    }
}
