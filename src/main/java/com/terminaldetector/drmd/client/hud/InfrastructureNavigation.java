package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.hud.InfrastructureRoute.Transfer;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Node;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.CyclingButtonWidget;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/** Session-local guidance. Share the map shortcut and the cockpit's HUD visibility switch. */
final class InfrastructureNavigation {
    private static final String KEY = "hud.drmd.route.";
    private static PlanetScale scale;
    private static InfrastructureRoute route;
    private static InfrastructureRoute.Leg leg;
    private static boolean manual, disabled;
    private static Text compact, detailed, shortcut;

    private InfrastructureNavigation() {}

    static void reset() {
        scale = null;
        route = null;
        leg = null;
        manual = disabled = false;
    }

    static boolean openPicker(MinecraftClient mc) {
        PlanetScale current = PlanetScale.of(mc.world);
        if (current == null || mc.player == null || mc.currentScreen != null) return false;
        long window = mc.getWindow().getHandle();
        if (DescentClientState.enabled && !InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_LEFT_CONTROL)
                && !InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_RIGHT_CONTROL)) return false;
        ensureScale(current);
        mc.setScreen(new Picker());
        return true;
    }

    private static void ensureScale(PlanetScale current) {
        if (current == scale) return;
        reset();
        scale = current;
        route = new InfrastructureRoute(scale, Zone.SURFACE, Node.MAIN, Node.MAIN);
    }

    static void tick(MinecraftClient mc) {
        PlanetScale current = PlanetScale.of(mc.world);
        if (current == null) { if (scale != null) reset(); return; }
        ensureScale(current);
        if (disabled || !DescentConfig.hud || !manual && mc.player.getY() >= 512) {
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
        shortcut = Text.literal(DescentClientState.enabled ? "Ctrl+Tab+" : "Tab+")
                .append(DescentKeybinds.toggle.getBoundKeyLocalizedText());
    }

    private static String id(Enum<?> key) { return key.name().toLowerCase(Locale.ROOT); }
    private static Text nodeName(Node value) { return Text.translatable(KEY+"node."+id(value)); }
    private static Text zoneName(Zone value) { return Text.translatable(KEY+"zone."+id(value)); }

    private static Text transferName(Transfer target) {
        return switch (target) {
            case LAUNCH -> Text.translatable(KEY+"launch");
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
        if (leg == null || !DescentConfig.hud || TerrainMap3d.isOpen() || scale != PlanetScale.of(mc.world)) return y;
        Vec3d forward, up;
        if (DescentClientState.enabled && DescentClientState.attitudeValid) {
            var ship = ShipAttitudeClient.get();
            forward = ship.forward();
            if (mc.options.getPerspective().isFrontView()) forward = forward.negate();
            up = ship.up();
        } else {
            var camera = mc.gameRenderer.getCamera();
            forward = new Vec3d(camera.getHorizontalPlane());
            up = new Vec3d(camera.getVerticalPlane());
        }
        var heading = InfrastructureRoute.bearing(leg.next().point().subtract(mc.player.getLerpedPos(delta)),forward,up);
        boolean behind = heading.forward()<0 && !leg.arrived();
        int colour = leg.arrived()?0xff67f4ad:behind?0xffffc265:0xff74e3ff;
        var font = mc.textRenderer;
        int screen = mc.getWindow().getScaledWidth();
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
        private final InfrastructureRoute previous = route;
        private Zone zone = previous.destination().zone()==null ? Zone.SURFACE : previous.destination().zone();
        private Node entry = previous.entrance()==null ? Node.MAIN : previous.entrance();
        private boolean orbital = previous.destination().transfer()!=null;
        private int top;
        private Text active;
        private final ButtonWidget[] buttons = new ButtonWidget[Node.values().length];

        Picker() { super(Text.translatable(KEY+"title")); }

        @Override protected void init() {
            int w=Math.min(width-24,286), left=(width-w)/2, col=(w-6)/2;
            top=(height-220)/2;
            addDrawableChild(ButtonWidget.builder(Text.translatable(KEY+(orbital?"title":"orbit")),button->{
                orbital=!orbital;
                clearChildren();
                init();
            }).dimensions(left,top+166,w,18).build());
            if (orbital) {
                for (var target:Transfer.values()) {
                    if (target.ordinal()>=Transfer.SHAFT.ordinal()) break;
                    int i=target.ordinal();
                    var trip=new InfrastructureRoute(menuScale,target);
                    var pos=trip.destination().point();
                    var button=ButtonWidget.builder(transferName(target),b->{
                        if (scale==menuScale) {
                            route=trip;
                            manual=true;
                            disabled=false;
                            leg=null;
                        }
                        close();
                    }).dimensions(left+(i%2)*(col+6),top+31+(i/2)*22,col,20).build();
                    button.setTooltip(Tooltip.of(Text.translatable(KEY+"coordinates",
                            (int)Math.floor(pos.x),(int)Math.floor(pos.y),(int)Math.floor(pos.z))));
                    addDrawableChild(button);
                }
            } else {
                addDrawableChild(CyclingButtonWidget.builder((Zone value) -> Text.literal("L"+(value.ordinal()+1)+" ")
                        .append(zoneName(value)).append(" · Y "+PlanetInfrastructure.position(menuScale,value,Node.MAIN).getY()))
                        .values(Zone.values()).initially(zone).build(left,top+32,w,20,Text.translatable(KEY+"zone"),
                                (b,v)->{zone=v; refresh();}));
                addDrawableChild(CyclingButtonWidget.builder(InfrastructureNavigation::nodeName)
                        .values(Node.MAIN,Node.SERVICE).initially(entry)
                        .tooltip(n->Tooltip.of(Text.translatable(KEY+"entrance_hint")))
                        .build(left,top+56,w,20,Text.translatable(KEY+"entrance"),(b,v)->entry=v));
                for (Node node:Node.values()) {
                    int i=node.ordinal();
                    buttons[i]=addDrawableChild(ButtonWidget.builder(nodeName(node),button->{
                        if (scale != menuScale) { close(); return; }
                        route=new InfrastructureRoute(menuScale,zone,node,entry);
                        manual=true;
                        disabled=false;
                        leg=null;
                        close();
                    }).dimensions(left+(i%2)*(col+6),top+91+(i/2)*18,col,17).build());
                }
            }
            addDrawableChild(ButtonWidget.builder(Text.translatable(KEY+"off"),b->{
                disabled=true;
                leg=null;
                close();
            }).dimensions(left,top+195,col,20).build());
            addDrawableChild(ButtonWidget.builder(Text.translatable("gui.cancel"),b->close())
                    .dimensions(left+col+6,top+195,col,20).build());
            refresh();
        }

        private void refresh() {
            var dest=previous.destination();
            active=disabled ? Text.translatable(KEY+"disabled") :
                    dest.transfer()==null ? Text.translatable(KEY+"active",zoneName(dest.zone()),nodeName(dest.node()))
                            : stopName(dest);
            if (orbital) return;
            for (var node:Node.values()) {
                var pos=PlanetInfrastructure.position(menuScale,zone,node);
                buttons[node.ordinal()].setTooltip(Tooltip.of(Text.translatable(KEY+"coordinates",pos.getX(),pos.getY(),pos.getZ())));
            }
        }

        @Override public void render(DrawContext ctx,int x,int y,float delta) {
            super.render(ctx,x,y,delta);
            ctx.drawCenteredTextWithShadow(textRenderer,orbital ? Text.translatable(KEY+"orbit") : title,width/2,top+2,0xffffffff);
            ctx.drawCenteredTextWithShadow(textRenderer,active,width/2,top+16,0xff74e3ff);
            if (!orbital) ctx.drawCenteredTextWithShadow(textRenderer,Text.translatable(KEY+"target"),width/2,top+80,0xffffffff);
            ctx.drawCenteredTextWithShadow(textRenderer,Text.translatable(KEY+"planned"),width/2,top+185,0xffb0c2ce);
        }
    }
}
