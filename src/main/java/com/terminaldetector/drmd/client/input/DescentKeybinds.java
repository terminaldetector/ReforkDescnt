package com.terminaldetector.drmd.client.input;

import com.terminaldetector.drmd.client.DescentClient;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.screen.QuickGameModeScreen;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.forge.client.keybinding.v1.KeyBindingHelper;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/**
 * Binds: H toggle, SHIFT dash, R hold afterburner (Descent cruise), Q/E roll, etc.
 */
public final class DescentKeybinds {
	public static KeyBinding toggle;
    private static KeyBinding quickMode;
    private static final GameModeShortcut modePress = new GameModeShortcut();
	public static KeyBinding dash;
	public static KeyBinding flightPrecision;
	public static KeyBinding alwaysRun;
	public static KeyBinding flightAssist;
	public static KeyBinding radar;
	public static KeyBinding rollLeft;
	public static KeyBinding rollRight;
	public static KeyBinding ascend;
	public static KeyBinding descend;
	public static KeyBinding hook;
	public static KeyBinding workshop;
	public static KeyBinding customize;
	public static KeyBinding rocketMode;
	public static KeyBinding resetRoll;
	public static KeyBinding settings;
    public static KeyBinding auxiliary;
    public static KeyBinding solRightWeapon;
    public static KeyBinding mine;
    public static KeyBinding turretLeft,turretRight,bridge;

	private static boolean dashQueued;
	private static boolean hookQueued;
	private static boolean wasEnabled;

	/** Call on disconnect so the next join sees a clean false→true edge. */
	public static void resetSession() {
		DroneCombatInput.reset();
        modePress.reset();
        modeNumber = 0;
        wasEnabled = false;
		dashQueued = false;
		hookQueued = false;
		lastForward = lastStrafe = lastVertical = 0;
		lastInputAge = -1;
	}
	/**
	 * Thrust axes as of the last sample.
	 *
	 * <p>Sampled on demand rather than cached from the end-of-tick send: {@code travel} runs during
	 * the world tick and the input packet goes out after it, so reading a stored value there would
	 * fly the ship on last tick's stick.
	 */
	private static float lastForward, lastStrafe, lastVertical;

	public static float inputForward() { return lastForward; }
	public static float inputStrafe() { return lastStrafe; }
	public static float inputVertical() { return lastVertical; }

	/** Read the thrust axes from the keyboard now. Both the integrator and the packet use this. */
	public static void sampleThrust() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null || client.player == null) return;
		float forward = 0, strafe = 0, vertical = 0;
		if (client.options.forwardKey.isPressed()) forward += 1;
		if (client.options.backKey.isPressed()) forward -= 1;
		if (client.options.leftKey.isPressed()) strafe += 1;
		if (client.options.rightKey.isPressed()) strafe -= 1;
		if (ascend.isPressed()) vertical += 1;
		if (descend.isPressed()) vertical -= 1;
		lastForward = forward;
		lastStrafe = strafe;
		lastVertical = vertical;
	}

	private DescentKeybinds() {}

	public static void register() {
		solRightWeapon=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.sol_right_weapon",InputUtil.Type.MOUSE,GLFW.GLFW_MOUSE_BUTTON_4,"key.category.drmd"));
		auxiliary=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.auxiliary",InputUtil.Type.MOUSE,GLFW.GLFW_MOUSE_BUTTON_MIDDLE,"key.category.drmd"));
        mine=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.flight_mine",InputUtil.Type.KEYSYM,GLFW.GLFW_KEY_C,"key.category.drmd"));
        bridge=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.bridge",InputUtil.Type.KEYSYM,GLFW.GLFW_KEY_K,"key.category.drmd"));
        turretLeft=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.turret_left",InputUtil.Type.KEYSYM,GLFW.GLFW_KEY_LEFT,"key.category.drmd"));
        turretRight=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.turret_right",InputUtil.Type.KEYSYM,GLFW.GLFW_KEY_RIGHT,"key.category.drmd"));
        quickMode = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.quick_mode",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F6, "key.category.drmd"));
        toggle = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, "key.category.drmd"));
		flightPrecision = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.flight_precision", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, "key.category.drmd"));
		dash = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.dash", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_SHIFT, "key.category.drmd"));
		alwaysRun = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.alwaysrun", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.category.drmd"));
		flightAssist = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.flightassist", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F, "key.category.drmd"));
		radar = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.radar", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_T, "key.category.drmd"));
		rollLeft = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.roll_left", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_Q, "key.category.drmd"));
		rollRight = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.roll_right", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_E, "key.category.drmd"));
		ascend = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.ascend", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_SPACE, "key.category.drmd"));
		descend = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.descend", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_CONTROL, "key.category.drmd"));
		hook = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.hook", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_Z, "key.category.drmd"));
		workshop = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.workshop", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_M, "key.category.drmd"));
		customize = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.customize", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_N, "key.category.drmd"));
		rocketMode = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.rocket_mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.category.drmd"));
		resetRoll = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.reset_roll", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_X, "key.category.drmd"));
		settings = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_COMMA, "key.category.drmd"));
	}

    private static int pendingMap, modeNumber;

    /** Reserve 1..4 only while the player is using the game mode shortcut in the world. */
    public static boolean captureModeNumber(InputUtil.Key key) {
        if (quickMode == null || key.getCategory() != InputUtil.Type.KEYSYM
                || key.getCode() < GLFW.GLFW_KEY_1 || key.getCode() > GLFW.GLFW_KEY_4
                || !quickMode.isPressed() || key.equals(KeyBindingHelper.getBoundKeyOf(quickMode))) return false;
        var client = MinecraftClient.getInstance();
        if (client.currentScreen != null || client.player == null || !client.isWindowFocused()) return false;
        modeNumber = key.getCode() - GLFW.GLFW_KEY_0;
        return true;
    }

    // Cache modifiers at the binding edge. A long render frame can otherwise
    // turn a quick Ctrl+Tab+H into a flight-mode change before the next tick.
    public static void rememberMapChord(InputUtil.Key key) {
        if (toggle==null || !key.equals(KeyBindingHelper.getBoundKeyOf(toggle))) return;
        var client=MinecraftClient.getInstance();
        if (client.currentScreen!=null || client.player==null) return;
        long window=client.getWindow().getHandle();
        pendingMap=!InputUtil.isKeyPressed(window,GLFW.GLFW_KEY_TAB) ? 0 :
                InputUtil.isKeyPressed(window,GLFW.GLFW_KEY_LEFT_CONTROL)
                || InputUtil.isKeyPressed(window,GLFW.GLFW_KEY_RIGHT_CONTROL) ? 2 : 1;
    }

	public static void tick(MinecraftClient client) {
		com.terminaldetector.drmd.client.input.DroneCombatInput.tick(client);
        boolean en = DescentClientState.enabled;
		if (en && !wasEnabled && client.player != null) {
			ShipAttitudeClient.resetFromPlayer(client.player);
		}
		if (!en && wasEnabled) {
			lastInputAge = -1;
			ShipAttitudeClient.clear();
			com.terminaldetector.drmd.client.flight.DescentFlightMotion.clear();
			DescentClientState.attitudeValid = false;
		}
		wasEnabled = en;

        int clicks = 0;
        while (quickMode.wasPressed()) clicks++;
        int number = modeNumber;
        modeNumber = 0;
        var mode = modePress.update(clicks, quickMode.isPressed(),
                client.currentScreen == null && client.isWindowFocused() && client.player != null
                        && client.player.isAlive() && client.interactionManager != null, number, System.nanoTime());
        if (mode != GameModeShortcut.Action.NONE) QuickGameModeScreen.activate(client, quickMode, mode, number);

        int map=pendingMap;
        pendingMap=0;
		while (toggle.wasPressed()) {
			boolean tab = map!=0 || InputUtil.isKeyPressed(client.getWindow().getHandle(), GLFW.GLFW_KEY_TAB);
			if (tab && com.terminaldetector.drmd.client.hud.TerrainMap3d.canUse(client.player)) {
				com.terminaldetector.drmd.client.hud.TerrainMap3d.toggle(map==2);
                while (toggle.wasPressed()) {}
                break;
			} else if (!tab) {
				com.terminaldetector.drmd.client.DescentClient.markUserFlightChoice();
				sendAction("toggle");
			}
		}
		while (dash.wasPressed()) {
			dashQueued = en;
			if (en && ShipAttitudeClient.isPrimed()) {
				com.terminaldetector.drmd.client.flight.DescentCamera.pulseDash(ShipAttitudeClient.get().forward());
			}
		}
		// Afterburner is hold-R via InputPayload — no toggle edge here.
		while (flightAssist.wasPressed()) sendAction("flightassist");
		while (radar.wasPressed()) sendAction("radar");
		while (rocketMode.wasPressed()) sendAction("rocket_next");
		while (resetRoll.wasPressed()) {
			if (client.player != null && en) {
				ShipAttitudeClient.level();
			}
			sendAction("reset_roll");
		}
		while (workshop.wasPressed()) DescentClient.openWorkshop();
		while (customize.wasPressed()) DescentClient.openShipCustomize();
		while (settings.wasPressed()) DescentClient.openSettings();
		while (hook.wasPressed()) hookQueued = en;

		if (en && client.player != null) {
			float rollIn = 0;
			if (rollLeft.isPressed()) rollIn -= 1;
			if (rollRight.isPressed()) rollIn += 1;
			// Stick only — basis advances on the render clock so barrel rolls are not 20 Hz stepped.
			ShipAttitudeClient.setRollInput(rollIn);
			float dt = 1f / 20f;
			com.terminaldetector.drmd.client.flight.DescentCamera.tick(client.player, dt);
		} else {
			ShipAttitudeClient.setRollInput(0);
		}
		com.terminaldetector.drmd.client.hud.TerrainMap3d.tick(client);
	}

	private static int lastInputAge = -1, lastInputOwner, lastInputEpoch;
    private static boolean lastSentAttitude;
	private static float lastSentFx, lastSentFy, lastSentFz, lastSentUx, lastSentUy, lastSentUz;
	private static float lastSentFwd, lastSentStrafe, lastSentVert, lastSentRoll;
	private static boolean lastSentAfterburner;

	public static void sendInput(MinecraftClient client) {
		if (client.player == null) return;
		sampleThrust();
		float forward = lastForward, strafe = lastStrafe, vertical = lastVertical;
		float roll = 0;
		if (rollLeft.isPressed()) roll -= 1;
		if (rollRight.isPressed()) roll += 1;

		boolean dash = dashQueued;
		boolean hk = hookQueued;
		boolean afterburner = alwaysRun.isPressed();
		dashQueued = false;
		hookQueued = false;

		boolean att = DescentClientState.enabled && DescentClientState.attitudeValid;
		float fx = att ? DescentClientState.attFx : 0;
		float fy = att ? DescentClientState.attFy : 0;
		float fz = att ? DescentClientState.attFz : 1;
		float ux = att ? DescentClientState.attUx : 0;
		float uy = att ? DescentClientState.attUy : 1;
		float uz = att ? DescentClientState.attUz : 0;

		int age = client.player.age;
        int owner = client.player.getId();
        int epoch = ShipAttitudeClient.portalEpoch;
		boolean stickChanged = Math.abs(forward - lastSentFwd) > 0.01f
				|| Math.abs(strafe - lastSentStrafe) > 0.01f
				|| Math.abs(vertical - lastSentVert) > 0.01f
				|| Math.abs(roll - lastSentRoll) > 0.01f;
		boolean attChanged = Math.abs(fx - lastSentFx) > 0.002f || Math.abs(fy - lastSentFy) > 0.002f
				|| Math.abs(fz - lastSentFz) > 0.002f || Math.abs(ux - lastSentUx) > 0.002f
				|| Math.abs(uy - lastSentUy) > 0.002f || Math.abs(uz - lastSentUz) > 0.002f;
		boolean abChanged = afterburner != lastSentAfterburner;
		// Native prediction sends before travel and the key handler samples again at tick end.
        // Count simulated ticks, not send attempts, without delaying edges or a portal frame.
        if (!dash && !hk && !abChanged && !stickChanged && !attChanged && att == lastSentAttitude
                && owner == lastInputOwner && epoch == lastInputEpoch
                && lastInputAge >= 0 && age >= lastInputAge && age - lastInputAge < 4) return;
        lastInputAge = age;
        lastInputOwner = owner;
        lastInputEpoch = epoch;
        lastSentAttitude = att;
		lastSentFwd = forward;
		lastSentStrafe = strafe;
		lastSentVert = vertical;
		lastSentRoll = roll;
		lastSentAfterburner = afterburner;
		lastSentFx = fx;
		lastSentFy = fy;
		lastSentFz = fz;
		lastSentUx = ux;
		lastSentUy = uy;
		lastSentUz = uz;

		// Local prediction: afterburner state before the sync round-trip.
		DescentClientState.alwaysRun = afterburner && DescentClientState.enabled;

		ClientPlayNetworking.send(new ModNetworking.InputPayload(
				epoch,
				forward, strafe, vertical, roll, dash, hk, afterburner,
				att, fx, fy, fz, ux, uy, uz
		));
	}

	private static void sendAction(String action) {
		ClientPlayNetworking.send(new ModNetworking.ActionPayload(action));
	}
}
