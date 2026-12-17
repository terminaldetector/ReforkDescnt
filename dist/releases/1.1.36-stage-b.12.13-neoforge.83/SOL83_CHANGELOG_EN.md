# Ungravity Sol 83 · English release notes

**Minecraft Java Edition 1.21.1 · NeoForge 21.1.219 · Java 21**

This changelog covers the first Stage B 12.9 Forge build, `1.1.36-stage-b.12.9-forge.9`, through `1.1.36-stage-b.12.13-neoforge.83`. Several releases shared the 12.9 label. Players coming from a later 12.9 build will already have some of these features.

## Switch languages in Sol 83

Choose **Ungravity Sol…** in the top right of the main menu. In a world, press **Comma** or open **Esc → Ungravity Sol…**. The language button cycles through **Follow Minecraft → English → Русский**. The change takes effect immediately. Minecraft, other mods and other players keep their own languages.

The choice is saved on the client in `config/drmd.properties`. The values are `language=auto`, `language=en_us` and `language=ru_ru`. Existing profiles without that entry follow Minecraft. If Minecraft has no matching translation for Ungravity, its standard English fallback applies.

The English and Russian dictionaries each contain 2,092 Ungravity keys. They cover the settings, HUD, game mode picker, glider equipment, weapons, Workshop, navigation, construction and flight prompts. Server messages for glider parking, the coast station, Babel, the Moon and the Halo now carry translation keys to the receiving client. Vanilla block and biome names use Minecraft’s language. Typed commands, technical identifiers and names you give your own designs stay unchanged.

## Public updates and the mod check

From the title screen choose **Ungravity Sol… → Check GitHub for updates**. In a world use **Comma → GitHub · Updates & mods**. You do not need a GitHub account or API token. Opening the screen does not contact GitHub.

1. Check for newer public releases of this Stage B 12 series. The client ignores drafts, prereleases and builds for other loaders.
2. Choose **Download and verify JAR**. The client verifies the GitHub SHA-256, size, game version, loader and mod identity. It stages the file in `ungravity-updates/` outside the mods folder.
3. Choose **Install after closing Minecraft** and quit normally. A local Java helper waits until Minecraft has exited. It checks both files again, saves the previous JAR in `ungravity-updates/backup-…/` and installs the new one. Wait for it to appear in `mods/` before relaunching. The installation log is in `ungravity-updates/install-…/`. For rollback, close the game and replace the new JAR with the backed-up one. Keep one copy in `mods/`.

Only Ungravity is updated this way. Server operators must update their server separately. Keep the original JAR filenames. If your launcher renames files or manages a read-only directory, use the launcher's manual replacement procedure.

**Check required mods** compares loaded versions and the active coordinate format with the full profile below. Missing or mismatched components trigger an advisory once at the main menu. You can continue with a partial setup. The check leaves worlds and configuration untouched.

## What to install

Install **Java 21**, **Minecraft Java Edition 1.21.1** and **NeoForge 21.1.219** in a separate launcher profile. The complete profile uses these four mods. The public packages include Ungravity and fetch the three companion files directly from their publishers during setup.

| Mod | Version | What it provides |
| --- | --- | --- |
| Ungravity Sol | 1.1.36-stage-b.12.13-neoforge.83 | Flight, physics, HyRender, Voxel Horizons, the integrated Cubism planet view, vehicles and game content |
| Better Cubic Chunks | 0.1.1+mc1.21.1 | Cubic world storage and the HUGE coordinate format used by this profile |
| Distant Horizons | 3.3.4+cubic.1 for 1.21.1 | Long-range terrain with cubic world support. Keep the specified cubic build |
| Create | 6.0.10 for 1.21.1 | Mechanical drives, shafts, hull couplings and the Create variants of mech templates |

The core mod declares Minecraft and NeoForge as required. Use the complete four-mod profile for all the features above. The supplied Create JAR contains Flywheel 1.0.6, Ponder 1.0.82 and Registrate MC1.21-1.3.0+67. A separate Cubism JAR, Fabric API, standalone HyRender, Voxy, Immersive Portals, Iris, Sodium and OptiFine are unnecessary for this profile.

### Pick one download

- **Setup ZIP** for a standard launcher. Extract it to a new folder. With Minecraft closed, run `InstallMods.cmd` on Windows or `java -cp . InstallMods` from that folder on Linux or macOS. The first run needs internet access. It verifies all three publisher downloads by SHA-256. Direct links and checksums are also in `SETUP.txt`.
- **Continuum .mrpack** for a compatible launcher. Import the file as a new instance. If the launcher blocks one of the download hosts, use the Setup ZIP.
- **Ungravity JAR** for players who already have the companion mods and compatible settings. The JAR alone does not install the other mods.

### Installation and upgrades

1. Close the game and back up your saves and settings. A Stage B 12.9 **Forge** player needs a separate **NeoForge** profile for this package. Keep the old profile available for its worlds.
2. After the Setup ZIP installer finishes, copy `mods/` and `config/` into the new instance folder, beside `saves/`. An imported .mrpack does this automatically. The four JARs belong directly in `mods/`. The optional `resourcepacks/` folder contains Aurora, Brass and Workshop. Enable those through Minecraft’s resource pack screen.
3. For a new world, select **Continuum → Realism**. Keep Better Cubic Chunks set to **HUGE**. Existing **TALL** worlds must keep their original format. Changing the setting does not convert a save.
4. If you already have the matching Sol 82 NeoForge HUGE profile, replace just the old Ungravity JAR. Keep one copy. Retain your configuration and any custom key bindings.
5. For multiplayer, update the server and all clients together. Use matching JARs and coordinate formats. For a **new** server, apply `new-server/continuum.properties.example` to `server.properties` before the first launch, including `allow-flight=true`. The Setup ZIP’s `CheckSolServer.cmd` or `java -cp . CheckSolServer` checks the distribution and packing setting. It cannot identify the format of an existing save.

## Changes since Stage B 12.9 Forge

| Builds | What changed for players |
| --- | --- |
| Sol 10–14 | Added the NeoForge and Create integration path, four Continuum scales, industrial districts, regional storms and the six-face Cubism Earth view. Reduced work on empty vertical sections, skylight and cubic block updates. |
| Sol 15–19 | Disconnected structures can fall as moving BlockBodies. Small debris can be handled. Creative gained UFO deployment, tripod drops and five tripod classes including a flying variant. The Supporter, equipment panel, 3D map, journal and Babel lift repairs were connected to play. |
| Sol 20–28 | Expanded the Subspace expedition with translucent surfaces, mirror cubes, prisms, portals, navigation aids and guide signals. Connected reports to map locations and added persistent Workshop supplies. Campaign access still follows progression. |
| Sol 29–42 | Integrated HyRender material masks, persistent XYZ cuts, sculpted masonry and shared geometry for rendering and collision. Cut shapes can travel between terrain and rotating hulls. Expanded boarding, moving deck contact and structural separation. |
| Sol 43–54 | Added Create shaft coupling, local deck motion, linked portal travel and lunar repair areas. Improved drill collection, smoke limits, support searches, drone routing, rubble recovery, tree seams and the visibility of terrain edits from altitude. |
| Sol 55–63 | Rounded tunnels, slopes, stairs and shorelines. Improved deck transitions, loose cargo, mob footing and structural support checks. Added coloured light from beams, jets and lamps, plus emissive equipment details. |
| Sol 64–68 | Added Prime boss encounters, animated armour and a telegraphed dragon visor beam. Expanded lunar flight, the coastal observatory, bridge cameras, glider parking, cargo modules, third-person glider display and the compact HUD with configurable colours. |
| Sol 69–74 | Refined material-based HyRender relief and picking, Voxel Horizons terrain detail and the transition to cubic Distant Horizons. Added volumetric weather, polar ice, Meridian Tech City, mothership services, orbital berths and 3D flight routing. |
| Sol 75–76 | Reoriented the Halo toward Earth. Added Swift, Strider and Atlas in the mech hangar, custom hull slots, native and Create material options, articulated armour panels and weapon salvage. |
| Sol 77 | Extended portal gun shots to 2,048 blocks of total travel through up to four active portal crossings. Added routed stationary gates, mirror panels, modular reactors, gravity throws, cybernetic golems and warp cores. |
| Sol 78 | Added paired left and right weapons with fixed triggers, a shared energy readout, dedicated mine controls, a guided missile view and animated gravity rail discharges. |
| Sol 79–80 | Added multiplayer profile checks, isolated player flight state, restored hull contacts and improved flight section tracking, mine handling and cubic terrain replies. |
| Sol 81 | Unified Citadel progression across its station, route and map. Updated planetary gravity, Moon appearance, measured terrain on all six Earth faces, large HyRender cuts and environmental reactions. Expanded the bestiary to 42 cards and added five summon eggs and three optional resource packs. |
| Sol 82 | Added the F6 game mode switcher with server permission checks. Free flight can resume after leaving Spectator and on rejoining a Continuum world where free flight was active. |
| Sol 83 | Added public GitHub updates, the full-profile warning and an independent per-client language switcher. The localization update removed Russian weapon labels from the English dictionary, filled gaps in the Russian dictionary and localized previously hardcoded UI and gameplay messages. |

### World and flight guide

Earth, the Halo and the Moon share the Continuum world. In **Realism**, Earth has a diameter of 256,000 blocks. The Moon occupies a 70,000-block cube from Y 10,064 through Y 80,063. Its appearance in the sky can be rounded or square independently of its physical volume. External shader packs can replace the sky.

The Halo is a 1,000-block-wide equatorial belt with four inward-facing 78° arcs and four equal 12° gaps. One sector holds the active Citadel and its Earth-facing laser. The other three contain ruined stations. Use `/drmdcoast` for the coastal radar site and `/drmdglider` to locate your parked glider.

| Default control | Action |
| --- | --- |
| Comma | Open Ungravity settings and choose the mod language |
| H | Toggle six-degree-of-freedom flight |
| N | Open glider equipment, cargo, Supporter and map controls |
| M | Open the weapon Workshop |
| Left / right mouse | Fire the first / second weapon row |
| Wheel up / down | Cycle the left primary / missile mount in flight. Hold left Alt for the right mount |
| Middle mouse / mouse button 4 | Use the lower / upper module. Double-tap to cycle available replacements |
| C / V | Deploy a mine / take manual control of a Guided missile. Press V again to release it |
| F6 | Tap for the previous mode. Hold to select, then release to apply. Esc cancels |
| F6 + 1 / 2 / 3 / 4 | Survival / Creative / Adventure / Spectator |

Game mode changes require cheats in single-player or server permission for `/gamemode`. H controls flight independently. With the portal gun held, left and right clicks place blue and orange portals. Shift + right click clears the pair. A mounted lower projector uses middle mouse and Alt + middle mouse.

A paired row fires both compatible modules when cooldowns and energy allow. Heavy and experimental weapons take the whole row. Use the energy readout under the glider to check the cost of a volley. A drill, portal projector or gravity grab fits the lower centre mount. The upper cluster rack appears when equipped.

### Scope of this release

The flight profile still depends on loaded terrain. Voxel Horizons prioritizes a 1,536 × 1,536-block survey area near the pilot’s projection and can estimate more distant terrain until measurements arrive. New terrain can take time to generate. Cubic Distant Horizons can show a gap at the transition to nearby geometry and uses flat terrain at its own level of detail. Large structures, terrain transitions and multiplayer under load remain areas for further testing. The language update does not provide an automatic migration of older Forge worlds.
