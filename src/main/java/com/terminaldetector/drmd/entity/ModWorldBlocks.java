package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.forge.registry.ForgeRegistries;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.reactor.ReactorControlBlock;
import com.terminaldetector.drmd.world.reactor.ReactorCoreBlock;
import com.terminaldetector.drmd.world.reactor.ReactorPartBlock;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.build.BuildToolItem;
import com.terminaldetector.drmd.world.engineer.EngineerTools;
import com.terminaldetector.drmd.world.soil.SixDSoilBlock;
import com.terminaldetector.drmd.world.portal.mirror.MirrorCubeBlock;
import com.terminaldetector.drmd.world.portal.mirror.MirrorPanelBlock;
import com.terminaldetector.drmd.world.trap.DefenseTurrets;
import com.terminaldetector.drmd.world.trap.TrapBlocks;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.MapColor;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

/**
 * World-design blocks & tools — 6D Soil, traps, build tool.
 */
public final class ModWorldBlocks {
	public static final Block SIX_D_SOIL = registerBlock("six_d_soil",
			new SixDSoilBlock(AbstractBlock.Settings.copy(Blocks.GRASS_BLOCK).mapColor(MapColor.GREEN)));

	public static final Block HERMETIC_GATE = registerBlock("hermetic_gate",
			new TrapBlocks.HermeticGateBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).ticksRandomly()));

	public static final Block LASER_BARRIER = registerBlock("laser_barrier",
			new TrapBlocks.LaserBarrierBlock(AbstractBlock.Settings.copy(Blocks.GLASS).ticksRandomly().luminance(s -> 10)));

	public static final Block VOLUME_TURRET = registerBlock("volume_turret",
			new TrapBlocks.VolumeTurretBlock(AbstractBlock.Settings.copy(Blocks.DISPENSER).ticksRandomly().luminance(s -> 6)));

	public static final Block LASER_TURRET = registerBlock("laser_turret",
			new DefenseTurrets.LaserTurretBlock(AbstractBlock.Settings.copy(Blocks.DISPENSER).ticksRandomly().luminance(s -> 8).strength(4f)));

	public static final Block PLASMA_TURRET = registerBlock("plasma_turret",
			new DefenseTurrets.PlasmaTurretBlock(AbstractBlock.Settings.copy(Blocks.DISPENSER).ticksRandomly().luminance(s -> 9).strength(4f)));

	public static final Block POINT_DEFENSE_TURRET = registerBlock("point_defense_turret",
			new DefenseTurrets.PointDefenseTurretBlock(AbstractBlock.Settings.copy(Blocks.DISPENSER).ticksRandomly().luminance(s -> 7).strength(3.5f)));

	public static final Block MAGNETIC_ANOMALY = registerBlock("magnetic_anomaly",
			new TrapBlocks.MagneticAnomalyBlock(AbstractBlock.Settings.copy(Blocks.LODESTONE).ticksRandomly()));

	public static final Block SHIP_LASER = registerBlock("ship_laser",
            new com.terminaldetector.drmd.world.contraption.mechanism.MountedWeaponBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(4.5f).luminance(state -> 5)));
    public static final Block MECHANICAL_BEARING=registerBlock("mechanical_bearing",
            new com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(4.5f)));
    public static final Block ROTARY_DRIVE=registerBlock("rotary_drive",
            new com.terminaldetector.drmd.world.contraption.mechanism.RotaryDriveBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(4.5f)));
    public static final Block SLIDING_BEARING=registerBlock("sliding_bearing",
            new com.terminaldetector.drmd.world.contraption.mechanism.SlidingBearingBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(4.5f)));
    public static final Block LINEAR_DRIVE=registerBlock("linear_drive",
            new com.terminaldetector.drmd.world.contraption.mechanism.LinearDriveBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(4.5f)));
    public static final Block SHIP_ROCKET = registerBlock("ship_rocket",
            new com.terminaldetector.drmd.world.contraption.mechanism.MountedWeaponBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(4.5f)));

    public static final Block SHIP_CAMERA = registerBlock("ship_camera",
            new com.terminaldetector.drmd.world.mega.BridgeCameraBlock(
                    AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(3.5f).luminance(s -> 5)));
    public static final Block SHIP_CONTROL_CORE = registerBlock("ship_control_core",
            new ReactorControlBlock(AbstractBlock.Settings.copy(Blocks.LODESTONE).strength(4.5f).luminance(state -> 4)));
	public static final Block SHIP_THRUSTER = registerBlock("ship_thruster",
			new Block(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(4.5f).luminance(state -> 6)));

	public static final Block UNSTABLE_REACTOR = registerBlock("unstable_reactor",
			new TrapBlocks.UnstableReactorBlock(AbstractBlock.Settings.copy(Blocks.RESPAWN_ANCHOR).nonOpaque().ticksRandomly()));
    public static final Block REACTOR_CORE = registerBlock("reactor_core",
            new ReactorCoreBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).nonOpaque().strength(4.5f)));
    public static final Block REACTOR_COIL = registerBlock("reactor_coil",
            new ReactorPartBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).nonOpaque().luminance(s -> 4)));
    public static final Block REACTOR_STABILIZER = registerBlock("reactor_stabilizer",
            new ReactorPartBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).nonOpaque().luminance(s -> 5)));
    public static final Block REACTOR_EMITTER = registerBlock("reactor_emitter",
            new ReactorPartBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).nonOpaque().luminance(s -> 7)));

	public static final Block GRAVITY_GENERATOR = registerBlock("gravity_generator",
			new com.terminaldetector.drmd.world.gravity.GravityGeneratorBlock(
					AbstractBlock.Settings.copy(Blocks.LODESTONE).luminance(s -> 8).strength(4f)));

	public static final Block DRILL_RIG = registerBlock("drill_rig",
			new com.terminaldetector.drmd.world.engineer.DrillRigBlock(
					AbstractBlock.Settings.copy(Blocks.BLAST_FURNACE).luminance(s -> s.get(com.terminaldetector.drmd.world.engineer.DrillRigBlock.ACTIVE) ? 12 : 5).strength(4.5f).nonOpaque()));

	public static final Block TUNNEL_DRILL_RIG = registerBlock("tunnel_drill_rig",
			new com.terminaldetector.drmd.world.engineer.TunnelDrillRigBlock(
					AbstractBlock.Settings.copy(Blocks.BLAST_FURNACE).luminance(s -> s.get(com.terminaldetector.drmd.world.engineer.TunnelDrillRigBlock.ACTIVE) ? 14 : 6).strength(5f).nonOpaque()));

	public static final Block GRAVITY_TORCH = registerBlock("gravity_torch",
			new com.terminaldetector.drmd.world.gravity.GravityTorchBlock(
					AbstractBlock.Settings.copy(Blocks.TORCH).luminance(s -> 12).ticksRandomly().nonOpaque()));

	public static final Block LOCATOR_CORE = registerBlock("locator_core",
			new com.terminaldetector.drmd.world.locator.LocatorCoreBlock(
					AbstractBlock.Settings.copy(Blocks.LODESTONE).luminance(s -> 14).strength(5f).nonOpaque()));

	public static final Block LOCATOR_RESONATOR = registerBlock("locator_resonator",
			new com.terminaldetector.drmd.world.locator.LocatorResonatorBlock(
					AbstractBlock.Settings.copy(Blocks.SEA_LANTERN).luminance(s -> 12).ticksRandomly().strength(3.5f)));

	public static final Block LOCATOR_PANEL = registerBlock("locator_panel",
			new com.terminaldetector.drmd.world.locator.LocatorPanelBlock(
					AbstractBlock.Settings.copy(Blocks.OXIDIZED_COPPER).luminance(s -> 4).strength(3f)));

	/** Ricochets lasers and reflects through the native joined-surface renderer. */
	public static final Block MIRROR = registerBlock("mirror",
			new com.terminaldetector.drmd.world.portal.mirror.MirrorBlock(
					AbstractBlock.Settings.copy(Blocks.GLASS).nonOpaque().strength(3f)
							.sounds(net.minecraft.sound.BlockSoundGroup.GLASS)));

	public static final Block MIRROR_PANEL = registerBlock("mirror_panel",
			new MirrorPanelBlock(AbstractBlock.Settings.copy(Blocks.GLASS).nonOpaque().strength(1f)));
	public static final Block MIRROR_CUBE = registerBlock("mirror_cube",
			new MirrorCubeBlock(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(3f)
					.sounds(net.minecraft.sound.BlockSoundGroup.GLASS)));
	public static final Block MIRROR_PRISM = registerBlock("mirror_prism",
			new MirrorCubeBlock.Prism(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(3f)
					.luminance(s -> 5).sounds(net.minecraft.sound.BlockSoundGroup.AMETHYST_BLOCK)));
	public static final Block MIRROR_AXIS = registerBlock("mirror_axis",
			new MirrorCubeBlock.Axial(AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(3f)
					.sounds(net.minecraft.sound.BlockSoundGroup.GLASS)));

	public static final Block BLAST_BARREL = registerBlock("blast_barrel",
            new com.terminaldetector.drmd.world.physics.BlastBarrel(
                    AbstractBlock.Settings.copy(Blocks.COPPER_BLOCK).strength(1f, 1f).luminance(s -> 5).nonOpaque()));

	public static final Block PORTAL_ROUTER = registerBlock("portal_router",
			new com.terminaldetector.drmd.world.portal.mirror.PortalRouterBlock(
					AbstractBlock.Settings.copy(Blocks.LODESTONE).strength(3f).luminance(s -> 7)
							.pistonBehavior(net.minecraft.block.piston.PistonBehavior.BLOCK)));

	/** A Fusion impact activates a loaded pair of these reflective portal surfaces. */
	public static final Block CHARGED_MIRROR = registerBlock("charged_mirror",
			new com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlock(
					AbstractBlock.Settings.copy(Blocks.GLASS).nonOpaque().strength(3.5f).luminance(s -> 5)
							.sounds(net.minecraft.sound.BlockSoundGroup.AMETHYST_CLUSTER)));

	public static final Block PORTAL_TILE = registerBlock("portal_tile",
			new com.terminaldetector.drmd.world.portal.mirror.PortalTileBlock(
					AbstractBlock.Settings.copy(Blocks.GLASS).nonOpaque().strength(2f).luminance(s -> 6)
							.sounds(net.minecraft.sound.BlockSoundGroup.AMETHYST_CLUSTER)));

	/** {@link com.terminaldetector.drmd.world.portal.mirror.PortalGunItem}'s payload — see that class's own doc. */
	public static final Block PORTAL_PANEL = registerBlock("portal_panel",
			new com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock(
					AbstractBlock.Settings.copy(Blocks.GLASS).nonOpaque().strength(2f).luminance(s ->
                            s.get(com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock.CHANNEL)==0 ? 6 :
                            s.get(com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock.LINKED) ? 14 : 11)
                            .sounds(net.minecraft.sound.BlockSoundGroup.AMETHYST_CLUSTER)));

	/**
	 * Diggable replacement for world-border bedrock — hard, blast-resistant, but breakable.
	 * Plasma flecks in the granite crust of the mantle / Core seam.
	 */
	public static final Block PLASMA_GRANITE = registerBlock("plasma_granite",
			new Block(AbstractBlock.Settings.create()
					.mapColor(MapColor.GRAY)
					.requiresTool()
					.strength(45.0f, 1200.0f)
					.sounds(net.minecraft.sound.BlockSoundGroup.STONE)));

	/** Procedural dialogue / quest contact for survivor enclaves. */
	public static final Block ENCLAVE_HERALD = registerBlock("enclave_herald",
			new com.terminaldetector.drmd.world.enclave.EnclaveHeraldBlock(
					AbstractBlock.Settings.copy(Blocks.LODESTONE).luminance(s -> 6).strength(3.5f)));

	public static Item BUILD_TOOL;
	/** Legacy id — green tier. */
	public static Item CONSTRUCTION_LASER;
	public static Item CONSTRUCTION_LASER_GREEN;
	public static Item CONSTRUCTION_LASER_YELLOW;
	public static Item CONSTRUCTION_LASER_BLUE;
	public static Item CONSTRUCTION_LASER_PURPLE;
	public static Item REPAIR_LASER;
	public static Item MINING_LASER;
	public static Item PILOT_DRILL_LASER;
	public static Item TUNNEL_LASER;
	public static Item GRAVITY_SCANNER;
	public static Item CYCLIC_LASER_KIT;
	public static Item MIRROR_LINKER_SAME_DIMENSION;
	public static Item MIRROR_LINKER_ROTATED_SCALED;
	public static Item MIRROR_LINKER_CROSS_DIMENSION;
	public static Item PORTAL_GUN;
	public static Item SHAPE_ARCHON_CORE;
	public static Item COMBAT_WARP_MODULE;
	public static Item PORTAL_PROJECTOR;
    public static Item SHIP_TURRET_KIT;
    public static Item MECHANISM_WRENCH;
    public static Item PHYSICS_GRIP;

	private ModWorldBlocks() {}

	/**
	 * What a damaged block turns into. No item form — it is never held or crafted, only left behind
	 * by something hitting a wall, and it drops whatever it used to be rather than itself.
	 */
	public static final Block CARVED = registerBlockNoItem("carved",
			new com.terminaldetector.drmd.world.micro.CarvedBlock(
					AbstractBlock.Settings.copy(Blocks.STONE).strength(0.6f).nonOpaque().dynamicBounds()
							.dropsNothing().pistonBehavior(net.minecraft.block.piston.PistonBehavior.BLOCK)));

	private static Block registerBlockNoItem(String id, Block block) {
		return ForgeRegistries.register(Registries.BLOCK, Identifier.of(DescentMod.MOD_ID, id), block);
	}

	private static Block registerBlock(String id, Block block) {
		Identifier ident = Identifier.of(DescentMod.MOD_ID, id);
		ForgeRegistries.register(Registries.BLOCK, ident, block);
		ForgeRegistries.register(Registries.ITEM, ident, new BlockItem(block, new Item.Settings()));
		return block;
	}

	public static void register() {
		BUILD_TOOL = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "build_tool"),
				new BuildToolItem(new Item.Settings()));
		CONSTRUCTION_LASER_GREEN = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "construction_laser_green"),
				new com.terminaldetector.drmd.world.build.ConstructLaserItem(new Item.Settings(),
						com.terminaldetector.drmd.world.build.ConstructLaserTier.GREEN));
		CONSTRUCTION_LASER_YELLOW = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "construction_laser_yellow"),
				new com.terminaldetector.drmd.world.build.ConstructLaserItem(new Item.Settings(),
						com.terminaldetector.drmd.world.build.ConstructLaserTier.YELLOW));
		CONSTRUCTION_LASER_BLUE = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "construction_laser_blue"),
				new com.terminaldetector.drmd.world.build.ConstructLaserItem(new Item.Settings(),
						com.terminaldetector.drmd.world.build.ConstructLaserTier.BLUE));
		CONSTRUCTION_LASER_PURPLE = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "construction_laser_purple"),
				new com.terminaldetector.drmd.world.build.ConstructLaserItem(new Item.Settings(),
						com.terminaldetector.drmd.world.build.ConstructLaserTier.PURPLE));
		// Back-compat id → green tier
		CONSTRUCTION_LASER = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "construction_laser"),
				new com.terminaldetector.drmd.world.build.ConstructLaserItem(new Item.Settings(),
						com.terminaldetector.drmd.world.build.ConstructLaserTier.GREEN));
		REPAIR_LASER = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "repair_laser"),
				new com.terminaldetector.drmd.world.engineer.EngineerTools.RepairLaserItem(new Item.Settings()));
		MINING_LASER = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "mining_laser"),
				new com.terminaldetector.drmd.world.engineer.EngineerTools.MiningLaserItem(new Item.Settings()));
		PILOT_DRILL_LASER = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "pilot_drill_laser"),
				new EngineerTools.MiningLaserItem(new Item.Settings(), EngineerTools.MiningLaserItem.Profile.PILOT));
		TUNNEL_LASER = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "tunnel_laser"),
				new com.terminaldetector.drmd.world.engineer.EngineerTools.TunnelLaserItem(new Item.Settings()));
		GRAVITY_SCANNER = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "gravity_scanner"),
				new com.terminaldetector.drmd.world.engineer.EngineerTools.GravityScannerItem(new Item.Settings()));
		CYCLIC_LASER_KIT = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "cyclic_laser_kit"),
				new com.terminaldetector.drmd.world.build.CyclicLaserKitItem(new Item.Settings()));
		MIRROR_LINKER_SAME_DIMENSION = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "mirror_linker_same_dimension"),
				new com.terminaldetector.drmd.world.portal.mirror.MirrorLinkerItem(new Item.Settings(),
						com.terminaldetector.drmd.world.portal.mirror.MirrorLinkerTier.SAME_DIMENSION));
		MIRROR_LINKER_ROTATED_SCALED = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "mirror_linker_rotated_scaled"),
				new com.terminaldetector.drmd.world.portal.mirror.MirrorLinkerItem(new Item.Settings(),
						com.terminaldetector.drmd.world.portal.mirror.MirrorLinkerTier.ROTATED_SCALED));
		MIRROR_LINKER_CROSS_DIMENSION = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "mirror_linker_cross_dimension"),
				new com.terminaldetector.drmd.world.portal.mirror.MirrorLinkerItem(new Item.Settings(),
						com.terminaldetector.drmd.world.portal.mirror.MirrorLinkerTier.CROSS_DIMENSION));
		PORTAL_GUN = ForgeRegistries.register(Registries.ITEM,
				Identifier.of(DescentMod.MOD_ID, "portal_gun"),
				new com.terminaldetector.drmd.world.portal.mirror.PortalGunItem(new Item.Settings().maxCount(1)));
		SHAPE_ARCHON_CORE = ForgeRegistries.register(Registries.ITEM, Identifier.of(DescentMod.MOD_ID, "shape_archon_core"),
                new Item(new Item.Settings().rarity(net.minecraft.util.Rarity.RARE)));
        COMBAT_WARP_MODULE = ForgeRegistries.register(Registries.ITEM, Identifier.of(DescentMod.MOD_ID, "combat_warp_module"),
                new com.terminaldetector.drmd.world.warp.CombatWarpModuleItem(new Item.Settings().rarity(net.minecraft.util.Rarity.EPIC)));
		PORTAL_PROJECTOR=ForgeRegistries.register(Registries.ITEM,Identifier.of(DescentMod.MOD_ID,"portal_projector"),
			new com.terminaldetector.drmd.world.portal.gun.PortalProjectorItem(new Item.Settings()));

        SHIP_TURRET_KIT=ForgeRegistries.register(Registries.ITEM,Identifier.of(DescentMod.MOD_ID,"ship_turret_kit"),new Item(new Item.Settings().maxCount(1)){
            @Override public void appendTooltip(net.minecraft.item.ItemStack stack,TooltipContext context,java.util.List<net.minecraft.text.Text> tooltip,net.minecraft.item.tooltip.TooltipType type){tooltip.add(net.minecraft.text.Text.translatable("tooltip.drmd.turret.install"));tooltip.add(net.minecraft.text.Text.translatable("tooltip.drmd.turret.controls"));}
        });

        PHYSICS_GRIP=ForgeRegistries.register(Registries.ITEM,Identifier.of(DescentMod.MOD_ID,"physics_grip"),
                new Item(new Item.Settings().maxCount(1)){
                    @Override public void appendTooltip(net.minecraft.item.ItemStack stack, TooltipContext context,
                            java.util.List<net.minecraft.text.Text> tooltip, net.minecraft.item.tooltip.TooltipType type){
                        tooltip.add(net.minecraft.text.Text.translatable("tooltip.drmd.grip.hold"));
                        tooltip.add(net.minecraft.text.Text.translatable("tooltip.drmd.grip.turn"));
                    }
                });
        MECHANISM_WRENCH=ForgeRegistries.register(Registries.ITEM,Identifier.of(DescentMod.MOD_ID,"mechanism_wrench"),
            new com.terminaldetector.drmd.world.contraption.mechanism.MechanismWrenchItem(new Item.Settings().maxCount(1)));
		ForgeRegistries.contents(ModItems.GROUP_KEY, entries -> {
			entries.add(MECHANICAL_BEARING);entries.add(ROTARY_DRIVE);entries.add(SLIDING_BEARING);entries.add(LINEAR_DRIVE);entries.add(MECHANISM_WRENCH);entries.add(PHYSICS_GRIP);
			entries.add(SIX_D_SOIL);
			entries.add(HERMETIC_GATE);
			entries.add(LASER_BARRIER);
			entries.add(VOLUME_TURRET);
			entries.add(LASER_TURRET);
			entries.add(PLASMA_TURRET);
			entries.add(POINT_DEFENSE_TURRET);
			entries.add(MAGNETIC_ANOMALY);
			entries.add(UNSTABLE_REACTOR);
            entries.add(REACTOR_CORE);
            entries.add(REACTOR_COIL);
            entries.add(REACTOR_STABILIZER);
            entries.add(REACTOR_EMITTER);
			entries.add(SHIP_CONTROL_CORE);entries.add(SHIP_CAMERA);entries.add(SHIP_THRUSTER);
            entries.add(SHIP_LASER);entries.add(SHIP_ROCKET);entries.add(SHIP_TURRET_KIT);
			entries.add(MIRROR);
			entries.add(MIRROR_PANEL);
			entries.add(MIRROR_CUBE);
			entries.add(MIRROR_PRISM);
			entries.add(MIRROR_AXIS);
			entries.add(CHARGED_MIRROR);
			entries.add(BLAST_BARREL);
			entries.add(SHAPE_ARCHON_CORE);
			entries.add(COMBAT_WARP_MODULE);
			entries.add(PORTAL_ROUTER);
			entries.add(PORTAL_PANEL);
			entries.add(PORTAL_TILE);
			entries.add(PORTAL_GUN);
			entries.add(PORTAL_PROJECTOR);
			entries.add(GRAVITY_GENERATOR);
			entries.add(GRAVITY_TORCH);
			entries.add(LOCATOR_CORE);
			entries.add(LOCATOR_RESONATOR);
			entries.add(LOCATOR_PANEL);
			entries.add(PLASMA_GRANITE);
			entries.add(ENCLAVE_HERALD);
			entries.add(DRILL_RIG);
			entries.add(TUNNEL_DRILL_RIG);
			entries.add(BUILD_TOOL);
			entries.add(CONSTRUCTION_LASER_GREEN);
			entries.add(CONSTRUCTION_LASER_YELLOW);
			entries.add(CONSTRUCTION_LASER_BLUE);
			entries.add(CONSTRUCTION_LASER_PURPLE);
			entries.add(CONSTRUCTION_LASER);
			entries.add(REPAIR_LASER);
			entries.add(MINING_LASER);
			entries.add(PILOT_DRILL_LASER);
			entries.add(TUNNEL_LASER);
			entries.add(GRAVITY_SCANNER);
			entries.add(CYCLIC_LASER_KIT);
		});

		DescentMod.LOGGER.info("Registered Phase3 world blocks & engineer tools");
	}
}
