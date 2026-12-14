package com.terminaldetector.drmd.client;

/** Mirrored server sync for HUD / camera. */
public final class DescentClientState {
	public static boolean enabled;
    public static com.terminaldetector.drmd.physics.PhysicsProfile physicsProfile;
    public static boolean physicsCanChange;
	public static float energy = 100, energyMax = 100;
	public static float shield = 100, shieldMax = 100;
	public static float roll;
	public static float speed;
	public static int rocketSub;
	public static String preset = "balanced";
	public static float gravy = 100;
	public static float dashCd;
	public static float gravityFactor;
	public static boolean alwaysRun;
	/** Afterburner accelerator grade 1..4 (traffic light). */
	public static int afterburnerTier = 2;
	public static boolean flightAssist = true;
	public static boolean radar = true;
	/** 0..0.85 local smoke density for HUD / tactics. */
	public static float smokeObscurity;
	/** Descent attitude (client-authoritative while flying). */
	public static float pitch;
	public static boolean attitudeValid;
	public static float attFx, attFy, attFz, attUx, attUy, attUz;
	/** Ship velocity in blocks/tick, straight from the server integrator. */
	public static float velX, velY, velZ;
	/** Flight model constants, mirrored so the client can run the same integrator. */
	public static float accel = 4200f, drag = 2.1f, maxSpeed = 2200f, allocEngines = 0.33f;
	/** On-foot local gravity (torch / generator) — camera + travel. */
	public static boolean footGravity;
	public static float localUx = 0f, localUy = 1f, localUz = 0f;
	/** Holding Mega Beam (FP thick column). Cleared when use stops. */
	public static boolean megaBeamActive;
	/** Mirrored {@code WorldFate} — CONTINUING / SILENCE / VOID. */
	public static String worldFate = "CONTINUING";
	public static int fateDecayTicks;

	public static boolean lostEarth() {
        return "CAMPAIGN_DIRECT".equals(worldFate) || "CAMPAIGN_RETURN".equals(worldFate);
    }

    public static boolean isVoidEnding() {
		return "VOID".equals(worldFate);
	}

	public static boolean isSilenceEnding() {
		return "SILENCE".equals(worldFate) || isVoidEnding();
	}

	/** Drop flight mirrors when leaving a world — avoids stale enabled/attitude across joins. */
	public static void resetSession() {
        com.terminaldetector.drmd.client.build.ScaffoldClientState.INSTANCE.clear();
        physicsProfile=null;physicsCanChange=false;
		com.terminaldetector.drmd.client.flight.ShipAttitudeClient.portalEpoch = 0;
		com.terminaldetector.drmd.world.gravity.FootGravitySystem.clearAllClient();
        com.terminaldetector.drmd.DescentPlayerData.clearClient();
        enabled = false;
		attitudeValid = false;
		footGravity = false;
		alwaysRun = false;
		megaBeamActive = false;
		smokeObscurity = 0f;
		worldFate = "CONTINUING";
		fateDecayTicks = 0;
		velX = velY = velZ = 0f;
		com.terminaldetector.drmd.client.flight.ShipAttitudeClient.clear();
		com.terminaldetector.drmd.client.flight.DescentFlightMotion.clear();
		com.terminaldetector.drmd.client.gravity.FootGravityCamera.reset();
		com.terminaldetector.drmd.client.input.DescentKeybinds.resetSession();
	}

	private DescentClientState() {}
}
