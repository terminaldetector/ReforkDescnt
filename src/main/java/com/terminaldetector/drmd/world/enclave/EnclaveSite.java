package com.terminaldetector.drmd.world.enclave;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;

/**
 * Procedural survivor enclave — not a Minecraft village.
 * Origin × machine attitude × tech × resources drive dialogue and quests.
 */
public final class EnclaveSite {
	public static final int CELL = 384;

	public final long seed;
	public final BlockPos anchor;
	public final EnclaveOrigin origin;
	public final MachineAttitude attitude;
	/** Generated camps use 0..3. Deep industrial settlements reach 4. */
	public final int techLevel;
	/** 0..3 scarce→stocked */
	public final int resourcePressure;
	/** 0..3 toward outsiders */
	public final int hostility;
	public final String nameKey;
	public final int districtSlot;

	private EnclaveSite(
			long seed,
			BlockPos anchor,
			EnclaveOrigin origin,
			MachineAttitude attitude,
			int techLevel,
			int resourcePressure,
			int hostility,
			String nameKey
	) {
        this(seed,anchor,origin,attitude,techLevel,resourcePressure,hostility,nameKey,-1);
    }

    private EnclaveSite(long seed,BlockPos anchor,EnclaveOrigin origin,MachineAttitude attitude,
                        int techLevel,int resourcePressure,int hostility,String nameKey,int districtSlot) {
        this.districtSlot=districtSlot;
		this.seed = seed;
		this.anchor = anchor.toImmutable();
		this.origin = origin;
		this.attitude = attitude;
		this.techLevel = techLevel;
		this.resourcePressure = resourcePressure;
		this.hostility = hostility;
		this.nameKey = nameKey;
	}

	/** Deterministic site for the 384-block cell covering {@code near}. */
	public static EnclaveSite generate(long worldSeed, BlockPos near) {
		int cellX = Math.floorDiv(near.getX(), CELL);
		int cellZ = Math.floorDiv(near.getZ(), CELL);
		long seed = hash(worldSeed, cellX, cellZ);
		Random rng = Random.create(seed);

		EnclaveOrigin origin = EnclaveOrigin.fromSalt(seed);
		MachineAttitude attitude = MachineAttitude.fromSalt(seed ^ 0xA77L, origin);
		int tech = switch (origin) {
			case ENGINEERS -> 2 + rng.nextInt(2);
			case MILITARY, MINERS -> 1 + rng.nextInt(2);
			case CULTISTS, SCAVENGERS -> rng.nextInt(2);
		};
		tech = MathHelper.clamp(tech, 0, 3);
		int resources = rng.nextInt(4);
		int hostility = switch (attitude) {
			case HATE -> 2 + rng.nextInt(2);
			case USE -> 1;
			case WORSHIP -> rng.nextInt(2);
		};

		int ax = cellX * CELL + 64 + rng.nextInt(256);
		int az = cellZ * CELL + 64 + rng.nextInt(256);
		BlockPos anchor = new BlockPos(ax, 72, az);
		String nameKey = "enclave.drmd." + origin.id + "." + rng.nextInt(4);
		return new EnclaveSite(seed, anchor, origin, attitude, tech, resources, hostility, nameKey);
	}

	/** Force origin bias (e.g. engineer camp on an iron-guild plate). */
	public static EnclaveSite generateBiased(long worldSeed, BlockPos near, EnclaveOrigin prefer) {
		EnclaveSite base = generate(worldSeed, near);
		if (prefer == null || base.origin == prefer) return base;
		long seed = base.seed ^ prefer.ordinal() * 97L;
		Random rng = Random.create(seed);
		MachineAttitude attitude = MachineAttitude.fromSalt(seed ^ 0xB11L, prefer);
		int tech = prefer == EnclaveOrigin.ENGINEERS ? 2 + rng.nextInt(2) : base.techLevel;
		return new EnclaveSite(seed, base.anchor, prefer, attitude,
				MathHelper.clamp(tech, 0, 3), base.resourcePressure,
				base.hostility, "enclave.drmd." + prefer.id + "." + rng.nextInt(4));
	}

	private static final String WORKSHOP = "enclave.drmd.babel.workshop";

    /** All three linked contacts use the market cell, including hand-built replica maps. */
    static EnclaveSite workshop(long seed,BlockPos market) {
        var district=generate(seed,market);
        return new EnclaveSite(district.seed,market,EnclaveOrigin.ENGINEERS,MachineAttitude.USE,
                3,3,1,WORKSHOP);
    }

    static EnclaveSite settlement(long seed,BlockPos desk,int slot) {
        var origin=switch(slot){
            case 0,3,5 -> EnclaveOrigin.ENGINEERS;
            case 2,6 -> EnclaveOrigin.MINERS;
            case 4 -> EnclaveOrigin.MILITARY;
            default -> EnclaveOrigin.SCAVENGERS;
        };
        int grade=switch(slot){case 1->0; case 2->1; case 0,4->2; case 3,5->3; default->4;};
        long local=hash(seed,slot,desk.getY());
        return new EnclaveSite(local,desk,origin,MachineAttitude.USE,grade,slot==1?1:2,
                slot==4?2:1,"enclave.drmd."+origin.id+"."+Math.floorMod(local,4),slot);
    }

    boolean isWorkshop(){return WORKSHOP.equals(nameKey);}

    public NbtCompound save() {
		NbtCompound tag = new NbtCompound();
		tag.putLong("seed", seed);
        if(districtSlot>=0)tag.putInt("district",districtSlot);
		tag.putInt("x", anchor.getX());
		tag.putInt("y", anchor.getY());
		tag.putInt("z", anchor.getZ());
		tag.putString("origin", origin.id);
		tag.putString("attitude", attitude.id);
		tag.putInt("tech", techLevel);
		tag.putInt("res", resourcePressure);
		tag.putInt("host", hostility);
		tag.putString("name", nameKey);
		return tag;
	}

	public static EnclaveSite load(NbtCompound tag) {
		return new EnclaveSite(
				tag.getLong("seed"),
				new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z")),
				EnclaveOrigin.byId(tag.getString("origin")),
				MachineAttitude.byId(tag.getString("attitude")),
				tag.getInt("tech"),
				tag.getInt("res"),
				tag.getInt("host"),
				tag.getString("name"),
                tag.contains("district") && tag.getInt("district")>=0 && tag.getInt("district")<=6 ? tag.getInt("district"):-1
		);
	}

	public Text shortLabel() {
		return Text.translatable("drmd.command.enclave.site", Text.translatable("dialogue.drmd.contact.origin." + origin.id),
				Text.translatable("drmd.command.enclave.attitude." + attitude.id), techLevel);
	}

	private static long hash(long seed, int cx, int cz) {
		long x = seed ^ 0xE4C1A7EL ^ ((long) cx * 341873128712L) ^ ((long) cz * 132897987541L);
		x ^= x >>> 33;
		x *= 0xff51afd7ed558ccdL;
		x ^= x >>> 33;
		x *= 0xc4ceb9fe1a85ec53L;
		x ^= x >>> 33;
		return x;
	}
}
