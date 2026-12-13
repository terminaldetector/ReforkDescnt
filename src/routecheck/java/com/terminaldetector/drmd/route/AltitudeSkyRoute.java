package com.terminaldetector.drmd.route;
import net.minecraft.world.GameRules;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;


import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.DescentClient;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.flight.FlightBodyClient;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.client.sky.SkyContinuum;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.flight.FlightSystem;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.compat.DistantHorizonsCompat;
import com.terminaldetector.drmd.world.contraption.boarding.FlightBodySystem;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;

import java.nio.file.*;
import java.util.*;

/** A single start on an existing natal surface. No world writes, cube tickets, intermediate teleports or fast travel. */
public final class AltitudeSkyRoute {
    record View(String name,float yaw,float pitch,int bank,int fov) {}
    record Leg(String name,int y,View[] views) {}
    final static View down=new View("earth-down",90,75,0,95), side=new View("horizon",-90,0,0,95),
        end=new View("end",180,-18,0,92), above=new View("moon",-90,-70,0,92),
        two=new View("orbits",-90,-3,0,110),bank=new View("bank",-90,-3,29,110);
    final static Leg[] itinerary={
        new Leg("surface",82,new View[]{side}),new Leg("up-1000",1100,new View[]{down}),
        new Leg("up-end",2115,new View[]{end}),new Leg("up-5000",5100,new View[]{above,two,bank,down}),
        new Leg("lunar-shaft",10120,new View[]{side,above}),new Leg("return-5000",5100,new View[]{down}),
        new Leg("return-end",2115,new View[]{end}),new Leg("return-1000",1100,new View[]{down}),
        new Leg("surface-return",84,new View[]{side})};
    final Path pictures=Path.of("route-frames");
    volatile boolean active,ready,done,full,lunarWall;
    volatile double sy,sx,sz; volatile int leg,startFloor=Integer.MIN_VALUE,returnFloor=Integer.MIN_VALUE;volatile BlockPos wallWitness;volatile String wallId="unknown",endIsland="unknown",fatal;
    World origin;boolean capturing,oriented,bankPressed,bankObserved;int view,frames,serverSamples,serverMissing,clientMissing,placements,seq0;
    double lastY=Double.NaN,lastX=Double.NaN,maxStep,min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY,lastClientX=Double.NaN;
    long start,captureSince,progressAt; double progress=Double.NaN;
    final List<String> captures=new ArrayList<>();
    static boolean resident(World w,Vec3d p){return WorldAccess.of(w).isVolumeAvailable(D6ChunkPos.ofBlock((int)Math.floor(p.x),(int)Math.floor(p.y),(int)Math.floor(p.z)));}
    private long lastTick;
    private int missingTicks;
    private boolean dropped;

    // Optional fault injection in the separate test mod. Simulate a lost client section using
    // BCC's unload handler, without touching the server, forcing generation or issuing tickets.
    private void loseLocalCube(MinecraftClient client) throws ReflectiveOperationException {
        var pos = client.player.getBlockPos();
        var cube = Class.forName("dev.fallingcloud.bettercubicchunks.core.CubePos");
        var key = cube.getMethod("ofBlock", int.class, int.class, int.class)
                .invoke(null, pos.getX(), pos.getY(), pos.getZ());
        var packet = Class.forName("dev.fallingcloud.bettercubicchunks.net.CubeUnloadPayload");
        var unload = packet.getConstructor(net.minecraft.registry.RegistryKey.class, long.class)
                .newInstance(client.world.getRegistryKey(), key);
        Class.forName("dev.fallingcloud.bettercubicchunks.client.ClientCubeHandler")
                .getMethod("handleCubeUnload", packet).invoke(null, unload);
        dropped = true;
        if (resident(client.world,client.player.getPos())) throw new IllegalStateException("Cube still present");
        System.out.println("SKY_ROUTE_LOSS|injected|pos="+pos+"|seq="+FlightBodyClient.sequence());
    }
    private final long[] tickIntervals = new long[100];
    public void onInitializeClient(){
        ServerTickEvents.END_SERVER_TICK.register(s->{
            if(!active||done)return;
            var players=s.getPlayerManager().getPlayerList();if(players.isEmpty())return;
            var p=players.getFirst();var w=p.getServerWorld();var d=DescentPlayerData.get(p);
            if(!ready){
                if(!ContinuumAltitudeProfile.hasCubicMoon(w)){fatal="wrong-preset";return;}
                p.changeGameMode(GameMode.CREATIVE);if(!d.isEnabled())FlightSystem.enableWithoutMount(p,d);
                // The two upper values exposed by the real Creative tuning sliders. Fixed once, before takeoff.
                d.setAccel(8000);d.setMaxSpeed(4000);ModNetworking.syncPlayer(p,d);
                FlightBodySystem.discontinuity(p);d.setFlightVelocity(Vec3d.ZERO);
                p.teleport(w,8.5,82,8.5,Set.of(),-90,0);placements++;
                w.setTimeOfDay(6000); w.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false,s);
                ready=true;System.out.println("SKY_ROUTE_PLACEMENT|"+placements+"|8.5|82|8.5");return;
            }
            var pos=p.getPos();sx=pos.x;sy=pos.y;sz=pos.z;full=resident(w,pos);
            if(!FlightBodySystem.nativeAuthority(p))return;
            if(full&&Double.isFinite(lastY)){maxStep=Math.max(maxStep,Math.hypot(sy-lastY,sx-lastX));}
            long now = System.nanoTime();
            if (lastTick != 0) {
                tickIntervals[serverSamples % tickIntervals.length] = now - lastTick;
                if (serverSamples % tickIntervals.length == 0) {
                    Arrays.sort(tickIntervals);
                    System.out.printf(Locale.ROOT, "SKY_ROUTE_PACING|n=100|p50ms=%.2f|p95ms=%.2f|maxMs=%.2f%n",
                            tickIntervals[49] * 1e-6, tickIntervals[94] * 1e-6, tickIntervals[99] * 1e-6);
                }
            }
            lastTick = now;
            if(!full)serverMissing++; lastY=sy;lastX=sx;min=Math.min(sy,min);max=Math.max(sy,max);serverSamples++;
            var access=WorldAccess.of(w);
            if((leg==0&&startFloor==Integer.MIN_VALUE||leg==8&&returnFloor==Integer.MIN_VALUE)&&sy<116&&Math.abs(sx-8.5)<16){
                for(int y=(int)Math.floor(sy)-1;y>=sy-52;y--){
                    var at=access.readIfLoaded(new BlockPos((int)Math.floor(sx),y,(int)Math.floor(sz))).orElse(null);
                    if(at==null)break;
                    if(!at.isAir()){if(leg==0)startFloor=y;else returnFloor=y;break;}
                }
            }
            if((leg==2||leg==6)&&sy>=2045&&sy<2200&&endIsland.equals("unknown")){
                var rock=access.readIfLoaded(new BlockPos(8,ContinuumAltitudeProfile.END_START_Y+25,-28)).orElse(null);
                if(rock!=null&&!rock.isAir())endIsland=rock.toString();
            }
            if(leg==4&&sy>10094 && Math.abs(sx-2048.5)<16 && Math.abs(sz)<16){
                var witness=new BlockPos(2078,(int)Math.floor(sy),8);
                var wall=access.readIfLoaded(witness).orElse(null);
                var hollow=WorldAccess.of(w).readIfLoaded(new BlockPos((int)Math.floor(sx),(int)Math.floor(sy),(int)Math.floor(sz))).orElse(null);
                if(wall!=null&&hollow!=null&&!wall.isAir()&&hollow.isAir()){wallId=wall.toString();wallWitness=witness;lunarWall=true;}
            }
            if(serverSamples%100==0)System.out.printf("SKY_ROUTE_SERVER|%s|x=%.3f|y=%.3f|z=%.3f|full=%s|ack=%d|wall=%s%n",itinerary[leg].name,sx,sy,sz,full,FlightBodySystem.acknowledgment(p),wallId);
        });
        ClientTickEvents.START_CLIENT_TICK.register(this::update);WorldRenderEvents.END.register(this::rendered);
    }
    void stopKeys(MinecraftClient c){DescentKeybinds.rollRight.setPressed(false);DescentKeybinds.ascend.setPressed(false);DescentKeybinds.descend.setPressed(false);c.options.forwardKey.setPressed(false);c.options.backKey.setPressed(false);}
    void orient(MinecraftClient c,View v){var p=c.player;p.setYaw(v.yaw);p.setPitch(v.pitch);ShipAttitudeClient.resetFromPlayer(p);c.options.getFov().setValue(v.fov);}
    void update(MinecraftClient c){
        if(done||c.player==null||c.world==null)return;
        if(!active){if(c.isIntegratedServerRunning() && c.currentScreen == null)original(c);return;}
        long now=System.nanoTime();if(c.world!=origin||fatal!=null){finish(c,"world-or-server-"+fatal);return;}
        if(now-start>1_080_000_000_000L){finish(c,"deadline");return;}
        if(!ready||!FlightBodyClient.active())return;
        if(c.currentScreen!=null)c.setScreen(null);
        var pos=c.player.getPos(); boolean onClient=resident(c.world,pos);if(!onClient)clientMissing++;
        if (leg == 1 && !dropped && onClient && Boolean.getBoolean("drmd.test.loseCube")) {
            try { loseLocalCube(c); }
            catch (ReflectiveOperationException | RuntimeException error) {
                error.printStackTrace();
                finish(c,"injection-failed");
            }
            return;
        }
        if (!onClient) {
            if (++missingTicks == 1 || missingTicks % 100 == 0)
                System.out.println("SKY_ROUTE_LOSS|missing|ticks="+missingTicks+"|pos="+pos+"|seq="+FlightBodyClient.sequence()+"|pending="+FlightBodyClient.pending());
        } else if (missingTicks != 0) {
            System.out.println("SKY_ROUTE_LOSS|restored|ticks="+missingTicks+"|pos="+pos+"|seq="+FlightBodyClient.sequence());
            missingTicks = 0;
        }
        if(capturing){
            if(bankPressed&&Math.abs(ShipAttitudeClient.get().bankDegrees())>=18){
                DescentKeybinds.rollRight.setPressed(false);bankPressed=false;bankObserved=true;
            }
            if(bankPressed&&now-captureSince>8_000_000_000L){finish(c,"roll-input-unanswered");}
            return;
        }
        var target=itinerary[leg];boolean descending=leg>=5;boolean arrived=leg==0?Math.abs(sy-82)<6:
            descending? Math.max(pos.y,sy)<=target.y+.2: Math.min(pos.y,sy)>=target.y-.2;
        // Steering toward the polar mouth starts only above the End/bodies. On departure clear the rock before turning west.
        double targetX=leg==4||leg==5&&sy>9950?2048.5:8.5;
        double vx=Double.isFinite(lastClientX)?pos.x-lastClientX:0;lastClientX=pos.x;
        double dx=targetX-pos.x;
        if(!arrived||Math.abs(dx)>9||!onClient||!full||leg==4&&!lunarWall||leg==0&&startFloor==Integer.MIN_VALUE||leg==2&&endIsland.equals("unknown")||leg==8&&returnFloor==Integer.MIN_VALUE){
            if(!oriented){orient(c,side);oriented=true;}
            double control=dx-6*vx;
            c.options.forwardKey.setPressed(control>4);c.options.backKey.setPressed(control< -4);
            DescentKeybinds.ascend.setPressed(!arrived&&!descending&&leg>0);
            DescentKeybinds.descend.setPressed(!arrived&&descending);
            double remaining=Math.abs(sy-target.y)+Math.abs(sx-targetX);
            if(!Double.isFinite(progress)||Math.abs(remaining-progress)>2){progress=remaining;progressAt=now;}
            if(now-progressAt>85_000_000_000L){finish(c,"stopped-"+target.name);}
            return;
        }
        stopKeys(c);capturing=true;oriented=false;view=0;lastGeometry=null;beginView(c);
    }
    void original(MinecraftClient c){origin=c.world;start=System.nanoTime();seq0=FlightBodyClient.sequence();DescentClient.markUserFlightChoice();DescentConfig.hud=false;DescentConfig.cockpit=false;DescentConfig.weaponView=false;active=true;System.out.println("SKY_ROUTE_START|continuous|0 world edits|0 forced cubes|creative accel=8000 speed=4000");}
    void beginView(MinecraftClient c){var selected=itinerary[leg].views[view];orient(c,selected);frames=0;readyFrames=0;captureSince=System.nanoTime();if(selected.bank>0){bankPressed=true;DescentKeybinds.rollRight.setPressed(true);}}
    private int readyFrames;
    private boolean geometryTimedOut, capturedPending;
    private String lastGeometry;
    private String geometry(MinecraftClient c) {
        // The air cube containing the eye may arrive well before the blocks in the picture.
        // Track a real solid on both sides, without requesting a chunk or forcing a render build.
        BlockPos witness = switch (leg) {
            case 0 -> new BlockPos(8,startFloor,8);
            case 2,6 -> new BlockPos(8,ContinuumAltitudeProfile.END_START_Y+25,-28);
            case 4 -> wallWitness;
            case 8 -> new BlockPos((int)Math.floor(sx),returnFloor,(int)Math.floor(sz));
            default -> null;
        };
        if(witness==null)return "sky";
        var state = WorldAccess.of(c.world).readIfLoaded(witness).orElse(null);
        if(state==null)return "pending-data";
        if(state.isAir() || (leg==4 && !state.toString().equals(wallId)))return "pending-solid";
        return c.worldRenderer.isRenderingReady(witness) ? "ready" : "pending-mesh";
    }
    void rendered(WorldRenderContext ctx){
        if(OffscreenWorldView.busy())return;
        var earth=EarthDrawWitness.finishFrame();int moon=EarthDrawWitness.finishMoon();
        if(!capturing||bankPressed||done||System.nanoTime()-captureSince<1_000_000_000L||++frames<3)return;
        var c=MinecraftClient.getInstance();var eye=ctx.camera().getPos();var v=itinerary[leg].views[view];
        String label=itinerary[leg].name+"-"+v.name;
        var geometry=geometry(c);
        long waited=(System.nanoTime()-captureSince)/1_000_000;
        if(!geometry.equals(lastGeometry)){
            System.out.println("SKY_ROUTE_GEOMETRY|"+label+"|"+geometry+"|ms="+waited);
            lastGeometry=geometry;
        }
        if (leg == 4 && geometry.startsWith("pending") && waited >= 2000 && !capturedPending) {
            // Capture what a pilot sees while native terrain is still missing. Never advance
            // the itinerary or declare readiness on the strength of this early image.
            try (var image = ScreenshotRecorder.takeScreenshot(c.getFramebuffer())) {
                Files.createDirectories(pictures);
                image.writeTo(pictures.resolve("lunar-shaft-waiting.png"));
                capturedPending = true;
                System.out.println("SKY_ROUTE_WAITING|"+geometry+"|ms="+waited);
            } catch (Exception error) {
                finish(c, "screenshot-"+error);
                return;
            }
        }
        if(geometry.startsWith("pending"))readyFrames=0;else readyFrames++;
        if(!geometry.equals("sky")&&readyFrames<3){
            if(waited<45_000)return;
            geometryTimedOut=true;
        }
        try(var im=ScreenshotRecorder.takeScreenshot(c.getFramebuffer())){Files.createDirectories(pictures);im.writeTo(pictures.resolve(label+".png"));}catch(Exception e){finish(c,"screenshot-"+e);return;}
        String line=String.format(Locale.ROOT,"%s|x=%.3f y=%.3f z=%.3f|server=%.3f/%.3f/%.3f|world=%s|earthIndices=%d|moonCalls=%d|DH=%s|clientCube=%s|serverCube=%s|wall=%s|bank=%.2f",label,eye.x,eye.y,eye.z,sx,sy,sz,c.world.getRegistryKey().getValue(),earth.indices(),moon,DistantHorizonsCompat.coverage(c.world),resident(c.world,eye),full,wallId,ShipAttitudeClient.get().bankDegrees())+"|geometry="+geometry+"|waitMs="+waited+"|end="+endIsland+"|startFloor="+startFloor+"|returnFloor="+returnFloor;
        captures.add(line);System.out.println("SKY_ROUTE_FRAME|"+line);
        if(++view<itinerary[leg].views.length){beginView(c);return;}
        if(leg==itinerary.length-1){finish(c,bankObserved&&lunarWall&&placements==1&&max>10064&&min<100&&FlightBodyClient.sequence()>seq0?(geometryTimedOut?"geometry-timeout":"complete"):"unproven");return;}
        leg++;capturing=false;progress=Double.NaN;lastClientX=Double.NaN;
    }
    void finish(MinecraftClient c,String outcome){if(done)return;done=true;stopKeys(c);String summary=String.format(Locale.ROOT,"SKY_ROUTE_DONE|%s|placements=%d|samples=%d|serverUnavailable=%d|clientUnavailable=%d|maxStep=%.2f|minY=%.2f|maxY=%.2f|wall=%s|leg=%s",outcome,placements,serverSamples,serverMissing,clientMissing,maxStep,min,max,wallId,itinerary[leg].name);System.out.println(summary);try{Files.createDirectories(pictures);Files.write(pictures.resolve("result.txt"),captures);Files.writeString(pictures.resolve("summary.txt"),summary);}catch(Exception e){System.out.println(e);}c.scheduleStop();}
}
