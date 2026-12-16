package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.hud.InfrastructureRoute.Transfer;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.flight.DescentCamera;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.network.BabelSync;
import com.terminaldetector.drmd.network.IntelSync;
import com.terminaldetector.drmd.network.SubspaceSync;
import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Node;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.BabelComplex;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import com.terminaldetector.drmd.client.sky.BeltCatalogueRenderer;
import com.terminaldetector.drmd.client.planet.PlanetClientState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/** Session-local guidance. Share the map shortcut and the cockpit's HUD visibility switch. */
final class InfrastructureNavigation {
    private static final String KEY = "hud.drmd.route.";
    private static PlanetScale scale;
    private static boolean beltOnly;
    private static InfrastructureRoute route;
    private static InfrastructureRoute.Leg leg;
    private static boolean manual, disabled;
    private static Text compact, detailed, shortcut;
    private record Course(Identifier world, Vec3d point, Text name, Text range, boolean arrived, Text destination) {
        Course(Identifier world, Vec3d point, Text name, Text range, boolean arrived) {
            this(world,point,name,range,arrived,null);
        }
    }
    private static Course course;

    private InfrastructureNavigation() {}

    static void reset() {
        scale = null;
        beltOnly = false;
        route = null;
        leg = null;
        course = null;
        manual = disabled = false;
    }

    static boolean openPicker(MinecraftClient mc, boolean controlAtPress) {
        PlanetScale current = EarthHalo.scaleOf(mc.world);
        if (mc.player == null || mc.world == null || mc.currentScreen != null) return false;
        if (current == null && !DescentClientState.enabled) return false;
        long window = mc.getWindow().getHandle();
        if (DescentClientState.enabled && !controlAtPress && !InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_LEFT_CONTROL)
                && !InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_RIGHT_CONTROL)) return false;
        ensureScale(current,current != null && PlanetScale.of(mc.world) == null);
        mc.setScreen(new Picker());
        return true;
    }

    private static void ensureScale(PlanetScale current, boolean column) {
        if (current == scale && column == beltOnly) return;
        reset();
        scale = current;
        beltOnly = column;
        if (scale != null && !column) route = new InfrastructureRoute(scale, Zone.SURFACE, Node.MAIN, Node.MAIN);
    }

    static void tick(MinecraftClient mc) {
        var current = EarthHalo.scaleOf(mc.world);
        ensureScale(current, current != null && PlanetScale.of(mc.world) == null);
        course = null;
        if (disabled || !DescentConfig.hud) {
            leg = null;
            return;
        }
        if (DescentClientState.enabled) {
            leg = null;
            var pos = mc.player.getPos();
            var world = mc.world.getRegistryKey().getValue();
            if (manual && route != null) {
                var step = route.guide(pos);
                Text destination = step.next() == route.destination() ? null :
                        stopName(route.destination()).copy().append("  ").append(distance(step.remaining()));
                course = new Course(world,step.next().point(),stopName(step.next()),
                        step.arrived() ? Text.translatable(KEY+"arrived") : distance(step.distance()),
                        step.arrived(),destination);
            } else {
                course = automaticCourse(world, pos);
            }
            return;
        }
        if (route == null || !manual && mc.player.getY() >= 512) {
            leg = null;
            return;
        }
        var previous = leg;
        leg = route.guide(mc.player.getPos());
        if (previous == null || previous.next() != leg.next() || previous.arrived() != leg.arrived()
                || Math.round(previous.distance()) != Math.round(leg.distance())
                || Math.round(previous.remaining()) != Math.round(leg.remaining())) {
            Text distance = leg.arrived() ? Text.translatable(KEY+"arrived") : distance(leg.distance());
            compact = Text.literal("").append(stopName(leg.next())).append("  ").append(distance);
            detailed = leg.next()==route.destination() ? compact :
                    Text.literal("").append(compact).append("   ›   ").append(stopName(route.destination()))
                            .append("  ").append(distance(leg.remaining()));
        }
        shortcut = Text.literal("Tab+")
                .append(DescentKeybinds.toggle.getBoundKeyLocalizedText());
    }

    /** Server snapshots already contain the objectives. Never probe the target's blocks or request its chunks. */
    private static Course automaticCourse(Identifier world, Vec3d pos) {
        var expedition = SubspaceSync.current(world);
        int stage = expedition.objective();
        if (expedition.available() && expedition.target() != null && stage >= 1 && stage <= 5) {
            Vec3d point = Vec3d.ofCenter(expedition.target());
            // An open entry portal is broadcast to the entire world. Use the local guide's
            // approach radius so a distant gate cannot override a pinned site for every pilot.
            if (stage == 1 ? pos.squaredDistanceTo(point) <= 48 * 48
                    : SubspaceSync.inside(world,pos.x,pos.y,pos.z))
                return new Course(world,point,Text.translatable("drmd.expedition.stage."+stage),
                        distance(pos.distanceTo(point)),false);
        }
        var pin = IntelSync.pin(world);
        if (pin != null) {
            Vec3d point = Vec3d.ofCenter(pin.pos());
            return new Course(world,point,Text.translatable(pin.source() ? "drmd.map.report.source" : "drmd.map.report.target"),
                    distance(pos.distanceTo(point)),false);
        }
        var babel = BabelSync.current(world);
        if (babel.available() && babel.seen() && babel.target() != null && babel.objective() >= 2 && babel.objective() <= 7) {
            Vec3d point = Vec3d.ofCenter(babel.target());
            return new Course(world,point,Text.translatable("drmd.map.babel."+babel.objective()),
                    distance(pos.distanceTo(point)),false);
        }
        return null;
    }

    private static String id(Enum<?> key) { return key.name().toLowerCase(Locale.ROOT); }
    private static Text nodeName(Node value) { return Text.translatable(KEY+"node."+id(value)); }
    private static Text zoneName(Zone value) { return Text.translatable(KEY+"zone."+id(value)); }

    private static Text transferName(Transfer target) {
        if (target.sector > 0) return Text.translatable(KEY+"sector."+target.sector);
        return switch (target) {
            case LAUNCH, CITADEL, BABEL, HALO -> Text.translatable(KEY+id(target));
            case SHAFT -> Text.translatable(KEY+"shaft");
            case FREIGHT -> Text.translatable(KEY+"logistics");
            case FAR, APPROACH, LOWER, UPPER ->
                Text.translatable("screen.drmd.survey.transfer",target.ordinal()-Transfer.FAR.ordinal()+1);
            default -> Text.translatable("screen.drmd.survey.moon."+id(target));
        };
    }

    private static Text stopName(InfrastructureRoute.Stop stop) {
        if (stop.transfer()!=null) return transferName(stop.transfer());
        if (stop.zone()==null) return Text.translatable(KEY+"entry."+id(stop.node()));
        return Text.literal("L"+(stop.zone().ordinal()+1)+" ").append(nodeName(stop.node()));
    }

    private static Text distance(double metres) {
        if (metres<10000) return Text.translatable(KEY+"m",Math.round(metres));
        long tenths = Math.round(metres*.01);
        return Text.translatable(KEY+"km",tenths/10,tenths%10);
    }

    /** The routing pass runs once per tick. Only aim uses the interpolated render frame. */
    static int draw(DrawContext ctx, MinecraftClient mc, int y, float delta) {
        return draw(ctx, mc, y, delta, mc.getWindow().getScaledWidth());
    }

    static int draw(DrawContext ctx, MinecraftClient mc, int y, float delta, int screen) {
        if (disabled || !DescentConfig.hud || TerrainMap3d.isOpen() || mc.player == null || mc.world == null
                || scale != EarthHalo.scaleOf(mc.world)) return y;
        boolean flying = DescentClientState.enabled;
        if (flying) {
            if (course == null || !course.world().equals(mc.world.getRegistryKey().getValue()) || !DescentCamera.ownsView()) return y;
        } else if (leg == null) return y;
        Vec3d forward, up;
        if (flying && DescentClientState.attitudeValid && ShipAttitudeClient.isPrimed()) {
            var ship = ShipAttitudeClient.get();
            forward = ship.forward();
            if (mc.options.getPerspective().isFrontView()) forward = forward.negate();
            up = ship.up();
        } else {
            var camera = mc.gameRenderer.getCamera();
            forward = new Vec3d(camera.getHorizontalPlane());
            up = new Vec3d(camera.getVerticalPlane());
        }
        Vec3d point = flying ? course.point() : leg.next().point();
        var heading = InfrastructureRoute.bearing(point.subtract(mc.player.getLerpedPos(delta)),forward,up);
        if (flying) return drawCourse(ctx,mc,y,screen,heading);
        boolean behind = heading.forward()<0 && !leg.arrived();
        int colour = leg.arrived()?0xff67f4ad:behind?0xffffc265:0xff74e3ff;
        var font = mc.textRenderer;
        int hint = font.getWidth(shortcut)+10;
        Text label = font.getWidth(detailed)+hint+32 <= screen ? detailed : compact;
        int w = font.getWidth(label)+24;
        boolean showKey = w+hint+8<=screen;
        if (showKey) w+=hint;
        int left=(screen-w)/2;
        ctx.fill(left,y,left+w,y+15,0xdd06141c);
        ctx.fill(left,y,left+2,y+15,colour);
        arrow(ctx,left+11,y+7,heading,colour,leg.arrived());
        ctx.drawText(font,label,left+20,y+4,colour,false);
        if (showKey) ctx.drawText(font,shortcut,left+w-hint+6,y+4,0xffb0c2ce,false);
        return y+18;
    }

    private static int drawCourse(DrawContext ctx,MinecraftClient mc,int y,int screen,InfrastructureRoute.Bearing heading) {
        var font = mc.textRenderer;
        int rangeWidth = font.getWidth(course.range());
        int space = Math.min(300,screen-12) - 24 - rangeWidth;
        if (space < 0) return y;
        var colors = FlightPalette.current();
        int accent = !course.arrived() && heading.forward()<0 ? colors.primary() : colors.secondary();
        // Keep the next waypoint and distance together. Only add the destination
        // and full routed distance when the entire second group fits on one line.
        String turn = course.arrived() || space < 70 ? "" : heading.degrees()+"°";
        int turnWidth = turn.isEmpty() ? 0 : font.getWidth(turn)+6;
        space -= turnWidth;
        String name = course.name().getString();
        if (space < 40) name = "";
        else if (font.getWidth(name) + 6 > space)
            name = font.trimToWidth(name,space-6-font.getWidth("…"))+"…";
        int label = name.isEmpty() ? 0 : font.getWidth(name)+6;
        int extra = course.destination() == null ? 0 : 14 + font.getWidth(course.destination());
        if (extra+label > space) extra = 0;
        int w = 24 + turnWidth + rangeWidth + label + extra;
        int x = (screen-w)/2;
        ctx.fill(x,y,x+w,y+14,colors.background());
        ctx.fill(x,y,x+2,y+14,accent);
        arrow(ctx,x+10,y+7,heading,accent,course.arrived());
        if (!turn.isEmpty()) ctx.drawText(font,turn,x+19,y+3,accent,false);
        if (!name.isEmpty()) ctx.drawText(font,name,x+19+turnWidth,y+3,colors.text(),false);
        ctx.drawText(font,course.range(),x+19+turnWidth+label,y+3,accent,false);
        if (extra > 0) {
            ctx.fill(x+w-extra+1,y+3,x+w-extra+2,y+11,colors.muted());
            ctx.drawText(font,course.destination(),x+w-extra+9,y+3,colors.text(),false);
        }
        return y+16;
    }

    private static void arrow(DrawContext ctx,int x,int y,InfrastructureRoute.Bearing direction,int colour,boolean arrived) {
        double side = Math.hypot(direction.right(),direction.up());
        if (arrived || side < .05*Math.abs(direction.forward()) || side<1e-8) {
            if (arrived || direction.forward()>=0) ctx.fill(x-2,y-2,x+3,y+3,colour);
            else for (int d=-4;d<=4;d++) {
                ctx.fill(x+d,y+d,x+d+1,y+d+1,colour);
                ctx.fill(x+d,y-d,x+d+1,y-d+1,colour);
            }
            return;
        }
        double dx=direction.right()/side, dy=-direction.up()/side;
        for (int i=-4;i<=4;i++) {
            int px=x+(int)Math.round(dx*i),py=y+(int)Math.round(dy*i);
            ctx.fill(px,py,px+1,py+1,colour);
            if (i>0) for (int sign=-1;sign<=1;sign+=2) {
                int ax=x+(int)Math.round(dx*i+sign*dy*(4-i)),ay=y+(int)Math.round(dy*i-sign*dx*(4-i));
                ctx.fill(ax,ay,ax+1,ay+1,colour);
            }
        }
    }

    private static final class Picker extends Screen {
        private final PlanetScale menuScale = scale;
        private final boolean column = beltOnly;
        private final InfrastructureRoute previous = route;
        private Zone zone = previous==null || previous.destination().zone()==null ? Zone.SURFACE : previous.destination().zone();
        private Node entry = previous==null || previous.entrance()==null ? Node.MAIN : previous.entrance();
        private enum Page { TUNNELS, ORBIT, RING }
        private final Transfer prior = previous == null ? null : previous.destination().transfer();
        private Page page = column ? Page.RING : prior == null ? Page.TUNNELS : prior.sector >= 0 ? Page.RING : Page.ORBIT;
        private static final int CYAN = 0xff65f0df, GOLD = 0xffffbd67, LABEL = 0xffadccd8;
        private final Control[] sectors = new Control[EarthHalo.SECTORS];
        private final Control[] buttons = new Control[Node.values().length];
        private final Arc[] arcs = new Arc[EarthHalo.SECTORS];
        private Control district, entrance;
        private int left, top, right, bottom, bodyTop, bodyBottom, nodeTop;
        private int viewWidth, ringX, ringY, radius, hover = -1;
        private Text active, caption;

        Picker() { super(Text.translatable(scale==null ? "drmd.expedition.route" : KEY+"title")); }

        @Override protected void init() {
            int panelWidth = Math.min(width-12,474);
            int panelHeight = menuScale==null ? 62 : Math.min(height-12,322);
            top=(height-panelHeight)/2;
            bottom=top+panelHeight;
            left=(width-panelWidth)/2+8;
            right=left+panelWidth-16;
            int w=right-left, tab=(w-8)/3;
            bodyTop=top+49;
            bodyBottom=bottom-36;
            caption = switch (page) {
                case TUNNELS -> title;
                case ORBIT -> Text.translatable(KEY+"orbit");
                case RING -> Text.translatable(KEY+"sectors");
            };
            if (column) {
                tab(Page.RING,"hud.drmd.env.halo",left,w);
                orbital(w);
            } else if (menuScale != null) {
                tab(Page.TUNNELS,KEY+"underground",left,tab);
                tab(Page.ORBIT,KEY+"orbit",left+tab+4,tab);
                tab(Page.RING,"hud.drmd.env.halo",left+2*tab+8,w-2*tab-8);
                if (page==Page.TUNNELS) tunnels(w);
                else orbital(w);
            }
            controls(w);
            refresh();
        }

        private void tab(Page target, String key, int x, int w) {
            var button = control(x,top+24,w,19,Text.translatable(key),b->{
                page=target;
                clearChildren();
                init();
            });
            button.marked=page==target;
            button.active=!button.marked;
        }

        private void controls(int width) {
            boolean automatic = DescentClientState.enabled || menuScale==null;
            int col = automatic ? (width-8)/3 : (width-4)/2;
            int y=bottom-28;
            control(left,y,col,20,Text.translatable(KEY+"off"),b->{
                disabled=true;
                leg=null;
                course=null;
                close();
            }).marked=disabled;
            if (automatic) control(left+col+4,y,col,20,Text.translatable(KEY+"auto"),b->{
                disabled=false;
                manual=false;
                leg=null;
                course=null;
                if (column) route=null;
                else if (menuScale!=null && menuScale==scale)
                    route=new InfrastructureRoute(scale,Zone.SURFACE,Node.MAIN,Node.MAIN);
                close();
            }).marked=!disabled && !manual;
            control(right-col,y,col,20,Text.translatable("gui.cancel"),b->close());
        }

        private void tunnels(int w) {
            int row=(bodyBottom-bodyTop-26)/6;
            district=control(left,bodyTop,w,row-2,Text.empty(),b->cycle(true,hasShiftDown()?-1:1));
            entrance=control(left,bodyTop+row,w,row-2,Text.empty(),b->cycle(false,hasShiftDown()?-1:1));
            entrance.setTooltip(Tooltip.of(Text.translatable(KEY+"entrance_hint")));
            nodeTop=bodyTop+row*2+13;
            int col=(w-4)/2;
            for (Node node:Node.values()) {
                int i=node.ordinal();
                buttons[i]=control(left+(i%2)*(col+4),nodeTop+(i/2)*row,col,row-2,nodeName(node),
                        b->choose(new InfrastructureRoute(menuScale,zone,node,entry)));
            }
        }

        private void cycle(boolean layer,int step) {
            if (layer) {
                var layers=Zone.values();
                zone=layers[Math.floorMod(zone.ordinal()+step,layers.length)];
            } else entry=entry==Node.MAIN ? Node.SERVICE : Node.MAIN;
            refresh();
        }

        @Override public boolean mouseScrolled(double x,double y,double horizontal,double amount) {
            if (page==Page.TUNNELS && menuScale!=null && amount!=0
                    && (district.isMouseOver(x,y) || entrance.isMouseOver(x,y))) {
                cycle(district.isMouseOver(x,y),amount>0?-1:1);
                return true;
            }
            return super.mouseScrolled(x,y,horizontal,amount);
        }

        private void orbital(int w) {
            var salt=column ? java.util.OptionalLong.empty() : PlanetClientState.INSTANCE.coastSalt(menuScale);
            var babel=salt.isPresent()?BabelComplex.site(menuScale,salt.getAsLong()):null;
            int height=bodyBottom-bodyTop;
            if (page==Page.RING) {
                viewWidth=Math.min(height+10,w-156);
                ringX=left+viewWidth/2;
                // Two sector labels now sit on the vertical axis. Reserve the
                // bottom line for the player's altitude, including at 320×240.
                ringY=bodyTop+(height-12)/2;
                radius=Math.min(viewWidth/2-16,height/2-23);
                for (int i=0;i<arcs.length;i++) arcs[i]=Arc.of(menuScale,i,radius);
            }
            int slot=0;
            for (var target:Transfer.values()) {
                if (!target.selectable(babel)) continue;
                if (page==Page.RING) {
                    int i=target.sector;
                    if (i<0) continue;
                    int y=bodyTop+i*(height+2)/sectors.length;
                    int end=bodyTop+(i+1)*(height+2)/sectors.length;
                    sectors[i]=destination(target,babel,Text.translatable(KEY+"sector."+i),
                            left+viewWidth+6,y,w-viewWidth-6,end-y-2);
                    sectors[i].sector=i;
                } else if (target.sector<=0) {
                    int i=slot++, col=(w-4)/2;
                    int y=bodyTop+(i/2)*(height+2)/7;
                    int end=bodyTop+(i/2+1)*(height+2)/7;
                    destination(target,babel,transferName(target),left+(i%2)*(col+4),y,col,end-y-2);
                }
            }
        }

        private void choose(InfrastructureRoute trip) {
            if (scale==menuScale && column==beltOnly) {
                route=trip;
                manual=true;
                disabled=false;
                leg=null;
                course=null;
            }
            close();
        }

        private Control destination(Transfer target, BabelComplex.Site babel, Text name,
                                    int x, int y, int width, int height) {
            var trip = column ? new InfrastructureRoute(target) : new InfrastructureRoute(menuScale,target,babel);
            var button = control(x,y,width,height,name,b->choose(trip));
            button.marked=!disabled && manual && prior==target;
            var pos=trip.destination().point();
            var coords=Text.translatable(KEY+"coordinates",(int)Math.floor(pos.x),(int)Math.floor(pos.y),(int)Math.floor(pos.z));
            if (page==Page.RING && height>=29 && width>=190 && textRenderer.getWidth(coords)<=width-33) button.detail=coords;
            var tip=coords.copy();
            if(target==Transfer.CITADEL && client!=null)
                tip.append("\n").append(BeltCatalogueRenderer.status(client.world).label());
            if (client != null && client.player != null) {
                var step=trip.guide(client.player.getPos());
                tip.append("\n").append(Text.translatable(KEY+"remaining",distance(step.remaining())));
                if (step.next() != trip.destination())
                    tip.append("\n").append(Text.translatable(KEY+"via",stopName(step.next()),distance(step.distance())));
            }
            button.setTooltip(Tooltip.of(tip));
            return button;
        }

        private void refresh() {
            var dest=previous==null ? null : previous.destination();
            active=disabled ? Text.translatable(KEY+"disabled") :
                    dest==null || DescentClientState.enabled && !manual ? Text.translatable(KEY+"auto") :
                    dest.transfer()==null ? Text.translatable(KEY+"active",zoneName(dest.zone()),nodeName(dest.node()))
                            : stopName(dest);
            if (page!=Page.TUNNELS || menuScale==null) return;
            district.setMessage(Text.translatable(KEY+"zone").append("  ‹  L"+(zone.ordinal()+1)+" ")
                    .append(zoneName(zone)).append(" · Y "+PlanetInfrastructure.position(menuScale,zone,Node.MAIN).getY()+"  ›"));
            entrance.setMessage(Text.translatable(KEY+"entrance").append("  ‹  ").append(nodeName(entry)).append("  ›"));
            for (var node:Node.values()) {
                var pos=PlanetInfrastructure.position(menuScale,zone,node);
                var button=buttons[node.ordinal()];
                button.marked=!disabled && dest!=null && dest.zone()==zone && dest.node()==node
                        && (manual || !DescentClientState.enabled);
                button.setTooltip(Tooltip.of(Text.translatable(KEY+"coordinates",pos.getX(),pos.getY(),pos.getZ())));
            }
        }

        private Control control(int x, int y, int w, int h, Text text, ButtonWidget.PressAction action) {
            return addDrawableChild(new Control(x,y,w,h,text,action));
        }

        private final class Control extends ButtonWidget {
            boolean marked;
            int sector=-1;
            Text detail;

            Control(int x,int y,int w,int h,Text text,PressAction action) {
                super(x,y,w,h,text,action,DEFAULT_NARRATION_SUPPLIER);
            }

            @Override protected void renderWidget(DrawContext ctx, int mx, int my, float delta) {
                boolean hot=active && (isSelected() || sector>=0 && hover==sector);
                int color=hot ? GOLD : marked ? CYAN : 0xffd3e7ef;
                int x=getX(), y=getY(), cy=y+getHeight()/2;
                ctx.fill(x,y,getRight(),getBottom(),marked?0xff104547:hot?0xff23485a:0xff183142);
                if (marked) ctx.fill(x,y,x+2,getBottom(),CYAN);
                if (hot) ctx.drawBorder(x,y,getWidth(),getHeight(),GOLD);
                if (sector<0) {
                    drawScrollableText(ctx,textRenderer,getMessage(),x+4,y,getRight()-4,getBottom(),color);
                    return;
                }
                int number=hot ? GOLD : sector==0 ? CYAN : LABEL;
                ctx.drawCenteredTextWithShadow(textRenderer,"0"+(sector+1),x+12,cy-4,number);
                ctx.fill(x+22,y+4,x+23,getBottom()-4,hot?GOLD:0xff396475);
                int start=x+28;
                if (textRenderer.getWidth(getMessage())>getRight()-start-4) {
                    drawScrollableText(ctx,textRenderer,getMessage(),start,y,getRight()-4,getBottom(),color);
                } else {
                    ctx.drawTextWithShadow(textRenderer,getMessage(),start,cy-(detail==null?4:10),color);
                    if (detail!=null) ctx.drawText(textRenderer,detail,start,cy+2,LABEL,false);
                }
            }
        }

        // Top-down XZ projection. Preserve the physical gaps and longitude of
        // each sector, even when none of the corresponding chunks are loaded.
        private record Arc(int[] x, int[] z, int labelX, int labelZ, int portX, int portZ) {
            static Arc of(PlanetScale scale,int sector,int radius) {
                double centre = sector * 2*Math.PI / EarthHalo.SECTORS;
                double half = EarthHalo.halfArc(sector);
                int steps = 2*(int)Math.ceil(half*radius);
                int[] x = new int[steps+1], z = new int[steps+1];
                for (int i=0; i<=steps; i++) {
                    double angle = centre-half+2*half*i/steps;
                    x[i] = (int)Math.round(radius*Math.cos(angle));
                    z[i] = (int)Math.round(radius*Math.sin(angle));
                }
                var port = InfrastructureRoute.ringPort(scale,sector);
                double factor=(double)radius/EarthHalo.radius(scale);
                return new Arc(x,z,(int)Math.round((radius+10)*Math.cos(centre)),
                        (int)Math.round((radius+10)*Math.sin(centre)),
                        (int)Math.round((port.getX()+.5)*factor),(int)Math.round((port.getZ()+.5)*factor));
            }
        }

        private int sectorAt(double x,double y) {
            double dx=x-ringX, dz=y-ringY;
            int i=EarthHalo.sector(Math.atan2(dz,dx));
            var arc=arcs[i];
            if (Math.abs(dx-arc.labelX)<=6 && Math.abs(dz-arc.labelZ)<=6) return i;
            if (Math.abs(Math.hypot(dx,dz)-radius)>6) return -1;
            double angle=Math.atan2(dz,dx)-i*2*Math.PI/arcs.length;
            return Math.cos(angle)>=Math.cos(EarthHalo.halfArc(i)) ? i : -1;
        }

        @Override public boolean mouseClicked(double x,double y,int button) {
            if (page==Page.RING && button==0) {
                int i=sectorAt(x,y);
                if (i>=0) {
                    sectors[i].onPress();
                    return true;
                }
            }
            return super.mouseClicked(x,y,button);
        }

        private void drawRing(DrawContext ctx,int mx,int my) {
            int cx=ringX, cy=ringY, edge=left+viewWidth;
            double factor=(double)radius/EarthHalo.radius(menuScale);
            int r=(int)(factor*menuScale.earthRadius());
            ctx.fillGradient(left,bodyTop,edge,bodyBottom,0xff102939,0xff07121b);
            for (int x=left+(cx-left)%14;x<edge;x+=14)
                ctx.fill(x,bodyTop,x+1,bodyBottom,0x162a96ad);
            for (int y=bodyTop+(cy-bodyTop)%14;y<bodyBottom;y+=14)
                ctx.fill(left,y,edge,y+1,0x162a96ad);
            ctx.drawBorder(left,bodyTop,viewWidth,bodyBottom-bodyTop,0xff24536a);
            for (int y=-r;y<=r;y++) {
                int span=(int)Math.sqrt(r*r-y*y);
                int light=18*(r-y)/(2*r);
                int color=0xff0d2232+light*0x00010202;
                ctx.fill(cx-span,cy+y,cx+span+1,cy+y+1,color);
                if ((y&1)==0) {
                    for (int j=-2;j<=2;j++) {
                        int x=cx+span*j/3;
                        ctx.fill(x,cy+y,x+1,cy+y+1,0xff2a5563);
                    }
                }
                if (y%(r/3)==0) ctx.fill(cx-span,cy+y,cx+span+1,cy+y+1,0xff2a5563);
            }
            hover=sectorAt(mx,my);
            int citadel = switch (BeltCatalogueRenderer.status(client==null?null:client.world)) {
                case OFFLINE -> 0xffdda950;
                case CAPTURED -> 0xff71dda5;
                case DESTROYED -> 0xffe27660;
                default -> CYAN;
            };
            for (int i=0;i<arcs.length;i++) {
                var arc=arcs[i];
                boolean focus=hover==i || sectors[i].isSelected() || sectors[i].isMouseOver(mx,my);
                int color=focus?GOLD:sectors[i].marked?0xffdcfff2:i==0?citadel:LABEL;
                int size=focus || sectors[i].marked ? 2 : 1;
                for (int j=0;j<arc.x.length;j++) {
                    int px=cx+arc.x[j], py=cy+arc.z[j];
                    ctx.fill(px-size,py-size,px+size+1,py+size+1,color);
                }
                int x=cx+arc.portX, y=cy+arc.portZ;
                // Mark the Earth-facing side and the actual berth, including
                // its tangential offset from the station's centre.
                int nx=Integer.signum(cx-x), ny=Integer.signum(cy-y);
                if (Math.abs(x-cx)>Math.abs(y-cy)) ny=0; else nx=0;
                for (int n=0;n<4;n++) {
                    int px=x+nx*(5+n), py=y+ny*(5+n);
                    int dx=Math.abs(ny)*(3-n), dy=Math.abs(nx)*(3-n);
                    ctx.fill(px-dx,py-dy,px+dx+1,py+dy+1,color);
                }
                ctx.fill(x-3,y-3,x+4,y+4,0xff07121b);
                ctx.drawBorder(x-3,y-3,7,7,color);
                if (focus || sectors[i].marked) ctx.fill(x-1,y-1,x+2,y+2,color);
                ctx.drawCenteredTextWithShadow(textRenderer,Integer.toString(i+1),
                        cx+arc.labelX,cy+arc.labelZ-4,color);
            }
            if (client!=null && client.player!=null) {
                var pos=client.player.getPos();
                int x=(int)Math.round(factor*pos.x), z=(int)Math.round(factor*pos.z);
                if ((long)x*x+(long)z*z <= (radius+3)*(radius+3)) {
                    ctx.fill(cx+x-3,cy+z-3,cx+x+4,cy+z+4,0xff07121b);
                    ctx.fill(cx+x-2,cy+z-2,cx+x+3,cy+z+3,GOLD);
                }
                ctx.drawCenteredTextWithShadow(textRenderer,"Y "+(int)Math.floor(pos.y),cx,bodyBottom-12,GOLD);
            }
        }

        @Override public void renderBackground(DrawContext ctx,int mx,int my,float delta) {
            ctx.fill(0,0,width,height,0x98030c14);
            ctx.fill(left-8,top,right+8,bottom,0xff09151f);
            ctx.drawBorder(left-8,top,right-left+16,bottom-top,0xff315363);
            ctx.fill(left-8,top,left+42,top+2,GOLD);
            ctx.fill(left+44,top,left+55,top+2,CYAN);
            ctx.drawTextWithShadow(textRenderer,caption,left+1,top+9,CYAN);
            int space=right-left-textRenderer.getWidth(caption)-12;
            String status=active.getString();
            if (textRenderer.getWidth(status)>space)
                status=textRenderer.trimToWidth(status,space-textRenderer.getWidth("…"))+"…";
            ctx.drawTextWithShadow(textRenderer,status,right-textRenderer.getWidth(status)-1,top+9,GOLD);
            ctx.fill(left,bottom-33,right,bottom-32,0xff264455);
            if (menuScale==null) return;
            if (page==Page.RING) drawRing(ctx,mx,my);
            if (page==Page.TUNNELS) {
                ctx.drawCenteredTextWithShadow(textRenderer,Text.translatable(KEY+"target"),width/2,nodeTop-11,LABEL);
                ctx.drawCenteredTextWithShadow(textRenderer,Text.translatable(KEY+"planned"),width/2,bodyBottom-10,LABEL);
            }
        }
    }
}
