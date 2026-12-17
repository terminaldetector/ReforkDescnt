package com.terminaldetector.drmd.world.enclave;

/** Caste / origin of a surviving human enclave. */
public enum EnclaveOrigin {
	MILITARY("military"),
	ENGINEERS("engineers"),
	MINERS("miners"),
	CULTISTS("cultists"),
	SCAVENGERS("scavengers");

	public final String id;

	EnclaveOrigin(String id) {
		this.id = id;
	}

	public static EnclaveOrigin fromSalt(long salt) {
		EnclaveOrigin[] v = values();
		return v[(int) Math.floorMod(salt, v.length)];
	}

	public static EnclaveOrigin byId(String id) {
		if (id == null || id.isEmpty()) return SCAVENGERS;
		for (EnclaveOrigin o : values()) {
			if (o.id.equalsIgnoreCase(id) || o.name().equalsIgnoreCase(id)) return o;
		}
		return SCAVENGERS;
	}
}
