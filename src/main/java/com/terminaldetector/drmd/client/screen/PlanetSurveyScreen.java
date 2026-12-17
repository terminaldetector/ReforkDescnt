package com.terminaldetector.drmd.client.screen;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.level.*;
import com.terminaldetector.drmd.world.atmosphere.StormFront;
import net.minecraft.util.math.BlockPos;
import java.util.Locale;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.nio.file.Files;

/** Fixed-size survey of the selected generator. No client level, cube or server is created. */
final class PlanetSurveyScreen extends Screen {
    private static final int W=256, H=128;
    private final Screen parent;
    private final PlanetScale scale;
    private final long seed, coast;
    private final boolean bonus, structures;
    private final BabelComplex.Site babel;
    private Identifier texture;
    private static final PlanetGeology.Zone[] ZONES=PlanetGeology.Zone.values();
    private static final PlanetInfrastructure.Node[] NODES=PlanetInfrastructure.Node.values();
    private static final ArchonMoon.Layer[] LUNAR=ArchonMoon.Layer.values();
    private static final int GLOBAL=0, PORT=1, SUMMER=2, WINTER=3, EARTH=4, MOON=EARTH+ZONES.length;
    private static final int TRANSFER=MOON+LUNAR.length-1;
    private static final int LAYERS=TRANSFER+LunarTransferRoute.STATIONS;
    private int layer;
    private int originX, originZ, sectionY;
    private static final int SPAN=384;
    private int left, top, w, h;
    private Text notice;
    private final Text depths;

    PlanetSurveyScreen(Screen parent, PlanetScale scale, long seed, long coast, boolean bonus, boolean structures) {
        super(label("title", scale.id(), seed));
        this.parent=parent;
        this.scale=scale;
        this.seed=seed;
        this.coast=coast;
        this.bonus=bonus;
        this.structures=structures;
        babel=BabelComplex.site(scale, coast);
        var ys=new StringBuilder();
        for (var zone:PlanetGeology.Zone.values()) {
            if (!ys.isEmpty()) ys.append(" / ");
            ys.append(PlanetGeology.hubY(scale,zone.ordinal()));
        }
        depths=label("depth",ys.toString());
    }

    static Text label(String key,Object... args) {
        return Text.translatable("screen.drmd.survey."+key,args);
    }

    @Override protected void init() {
        w=Math.min(Math.min(512,width-20),Math.max(64,(height-109)*2)) & ~1;
        h=w/2;
        left=(width-w)/2;
        top=Math.max(22,(height-h-65)/2);
        int step=Math.min(138,(width-8)/3);
        int start=(width-3*step)/2;
        addDrawableChild(ButtonWidget.builder(Text.literal("<"), b->turn(-1))
                .dimensions(start,height-26,18,20).build());
        addDrawableChild(ButtonWidget.builder(label("next"), b->turn(1))
                .dimensions(start+19,height-26,step-22,20).build());
        addDrawableChild(ButtonWidget.builder(label("export"), b->export())
                .dimensions(start+step,height-26,step-3,20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.gui.back"),b->close())
                .dimensions(start+2*step,height-26,step-3,20).build());
        if (texture==null) refreshMap();
    }

    private void turn(int step) {
        layer=Math.floorMod(layer+step,LAYERS);
        refreshMap();
    }

    @Override public boolean mouseScrolled(double x,double y,double horizontal,double amount) {
        if (amount!=0 && x>=left && x<left+w && y>=top && y<top+h) {
            turn(amount<0?1:-1);
            return true;
        }
        return super.mouseScrolled(x,y,horizontal,amount);
    }

    private static String id(Enum<?> option) { return option.name().toLowerCase(Locale.ROOT); }
    private Text layerTitle() {
        if (layer==GLOBAL) return label("global");
        if (layer==PORT) return label("port");
        if (layer<EARTH) return label(layer==SUMMER?"summer":"winter");
        if (layer>=TRANSFER) return label("section",label("transfer",layer-TRANSFER+1),sectionY);
        var district=layer<MOON ? Text.translatable("hud.drmd.route.zone."+id(ZONES[layer-EARTH]))
                : label("moon."+id(LUNAR[layer-MOON+1]));
        return label("section",district,sectionY);
    }

    private record Sample(double x,double y,double z,double height,double latitude) {}

    private Sample sample(int i,int j) {
        double u=(i+.5)/W-.5, v=(j+.5)/H-.5, r=scale.earthRadius();
        double x,y,z;
        if (layer==PORT) {
            x=babel.x()+u*4096;
            z=babel.z()+v*2048;
            y=Math.sqrt(r*r-x*x-z*z);
        } else {
            double a=-v*Math.PI, b=u*2*Math.PI;
            x=r*Math.cos(a)*Math.sin(b);
            y=r*Math.sin(a);
            z=r*Math.cos(a)*Math.cos(b);
        }
        if (layer==SUMMER || layer==WINTER) {
            double moisture=StormFront.moistureAt(y/r,layer==SUMMER?24*24000L:72*24000L);
            return new Sample(x,scale.earthCenterY()+y,z,moisture,y/r);
        }
        double ground=PlanetCoast.height(scale,x,y+scale.earthCenterY(),z,0,coast);
        double factor=(r+ground)/r;
        return new Sample(x*factor,scale.earthCenterY()+y*factor,z*factor,ground,y/r);
    }

    private int pixelX(int i) { return originX + (2*i+1)*SPAN/W; }
    private int pixelZ(int j) { return originZ + (2*j+1)*SPAN/(2*H); }

    private int colour(int i,int j) {
        if (layer>=EARTH) {
            int x=pixelX(i), z=pixelZ(j);
            if (layer>=TRANSFER) return PlanetSurvey.transferColour(scale,x,sectionY,z);
            double wall=layer<MOON ? PlanetGeology.passage(scale,x,sectionY,z)
                    : PlanetSurvey.lunarSection(scale,x,sectionY,z);
            if (wall>4) return 0x101b2b;
            if (wall>=0) return 0x8798a4;
            return layer>=MOON ? 0x4989be : 0x2b928b;
        }
        var p=sample(i,j);
        if (layer==SUMMER || layer==WINTER) {
            int wet=(int)Math.round((p.height-.3)*220);
            return ((225-wet)<<16) | (161<<8) | (68+wet);
        }
        if (layer==PORT && PlanetSurvey.port(babel,(int)Math.round(p.x),(int)Math.round(p.z))) return 0xfac354;
        double elevation=p.height;
        int rgb=elevation < -PlanetCoast.SEA_DEPTH ? elevation < -18 ? 0x122f55 : 0x166889
                : elevation<=1.5 ? 0xe0c486 : elevation>27 ? 0x8b8582
                : p.latitude>0 ? 0x478a5b : 0x806342;
        double reference=scale.earthRadius()/(scale.earthRadius()+elevation);
        int polar=PlanetCoast.polarTint(scale,coast,p.x*reference,p.latitude,p.z*reference,elevation,rgb);
        // A frozen sea is lit at the ice surface, independent of the seabed depth.
        if (polar != rgb) elevation = Math.max(-PlanetCoast.SEA_DEPTH, elevation);
        rgb=polar;
        double gain=.83+Math.clamp(elevation/145,-.18,.17);
        int r=(int)((rgb>>16&255)*gain), g=(int)((rgb>>8&255)*gain), b=(int)((rgb&255)*gain);
        return r<<16 | g<<8 | b;
    }

    private void refreshMap() {
        if (layer>=EARTH) {
            var center=layer<MOON ? PlanetInfrastructure.position(scale,ZONES[layer-EARTH],PlanetInfrastructure.Node.HUB)
                    : layer>=TRANSFER ? new BlockPos(ArchonMoon.CENTER_X-128,
                            LunarTransferRoute.of(scale).deck(layer-TRANSFER),ArchonMoon.CENTER_Z)
                    : PlanetSurvey.lunarBay(scale,layer-MOON).add(128,0,-40);
            originX=center.getX()-SPAN;
            originZ=center.getZ()-SPAN/2;
            sectionY=center.getY();
        }
        var image=new NativeImage(W,H,false);
        for (int j=0;j<H;j++) for (int i=0;i<W;i++) {
            int rgb=colour(i,j);
            image.setColor(i,j,0xff000000 | (rgb&255)<<16 | (rgb&0xff00) | rgb>>16);
        }
        release();
        texture=client.getTextureManager().registerDynamicTexture("drmd_planet_survey",new NativeImageBackedTexture(image));
    }

    private void release() {
        if (texture!=null) client.getTextureManager().destroyTexture(texture);
        texture=null;
    }

    private static JsonArray point(int x,int y,int z) {
        var a=new JsonArray();
        a.add(x); a.add(y); a.add(z);
        return a;
    }

    private void export() {
        var profile=new JsonObject();
        profile.addProperty("schema",1);
        profile.addProperty("preset",scale.key().getValue().toString());
        profile.addProperty("dimensionType",scale.dimensionType().getValue().toString());
        profile.addProperty("seed",Long.toString(seed));
        profile.addProperty("coastSalt",Long.toString(coast));
        profile.addProperty("structures",structures);
        profile.addProperty("bonusChest",bonus);
        profile.addProperty("generatorVersion",PlanetScale.GENERATOR_VERSION);
        profile.addProperty("contentVersion",PlanetScale.CONTENT_VERSION);
        profile.addProperty("earthDiameter",scale.earthDiameter());
        profile.add("earthCenter",point(0,scale.earthCenterY(),0));
        profile.add("techCityDeck",point(TechCity.CENTER_X,TechCity.DECK_Y,TechCity.CENTER_Z));
        var north = PlanetCoast.iceView(scale,true);
        var south = PlanetCoast.iceView(scale,false);
        profile.add("northIceView",point(north.getX(),north.getY(),north.getZ()));
        profile.add("southIceView",point(south.getX(),south.getY(),south.getZ()));
        profile.add("moonCenter",point(ArchonMoon.CENTER_X,scale.moonCenterY(),ArchonMoon.CENTER_Z));
        profile.addProperty("moonEdge",scale.moonEdge());
        profile.add("babel",point(babel.x(),babel.y(),babel.z()));
        var sites=new JsonObject();
        for (var zone:PlanetGeology.Zone.values()) {
            var hub=PlanetInfrastructure.position(scale,zone,PlanetInfrastructure.Node.HUB);
            sites.add(zone.name(),point(hub.getX(),hub.getY(),hub.getZ()));
        }
        profile.add("hubs",sites);
        var districts=new JsonObject();
        for (var zone:ZONES) {
            var nodes=new JsonObject();
            for (var node:NODES) {
                var pos=PlanetInfrastructure.position(scale,zone,node);
                nodes.add(id(node),point(pos.getX(),pos.getY(),pos.getZ()));
            }
            districts.add(id(zone),nodes);
        }
        profile.add("infrastructure",districts);
        var lunar=new JsonObject();
        for (int i=1;i<LUNAR.length;i++) {
            var bay=PlanetSurvey.lunarBay(scale,i-1);
            lunar.add(id(LUNAR[i]),point(bay.getX(),bay.getY(),bay.getZ()));
        }
        profile.add("lunarBays",lunar);
        var stations=new JsonArray();
        var route=LunarTransferRoute.of(scale);
        for (int i=0;i<LunarTransferRoute.STATIONS;i++) {
            var deck=route.repairDeck(i);
            stations.add(point(deck.getX(),deck.getY(),deck.getZ()));
        }
        profile.add("transferRepairDecks",stations);
        profile.add("pilotShaft",point(LunarTransferRoute.PILOT_X,ContinuumAltitudeProfile.MOON_BASE_Y,LunarTransferRoute.Z));
        profile.add("cargoShaft",point(LunarTransferRoute.CARGO_X,ContinuumAltitudeProfile.MOON_BASE_Y,LunarTransferRoute.Z));
        try {
            var directory=Files.createDirectories(client.runDirectory.toPath().resolve("ungravity/profiles"));
            var path=Files.createTempFile(directory,scale.id()+"-", ".json");
            Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(profile));
            notice=label("saved",path.getFileName().toString());
        } catch (IOException | SecurityException failure) {
            DescentMod.LOGGER.warn("Could not save planet survey",failure);
            notice=label("error");
        }
    }

    private void line(DrawContext context, Text text,int y,int colour) {
        var lines=textRenderer.wrapLines(text,width-8);
        for(var line:lines) {
            context.drawCenteredTextWithShadow(textRenderer,line,width/2,y,colour);
            y+=textRenderer.fontHeight;
        }
    }

    @Override public void render(DrawContext ctx,int mx,int my,float delta) {
        super.render(ctx,mx,my,delta);
        line(ctx,title,top-16,0xdef8ff);
        ctx.fill(left-1,top-1,left+w+1,top+h+1,0xff71b9cb);
        ctx.drawTexture(texture,left,top,w,h,0f,0f,W,H,W,H);
        int bottom=top+h+4;
        boolean hover=mx>=left && mx<left+w && my>=top && my<top+h;
        line(ctx,layerTitle(),bottom,0xffce6b);
        if (layer>=EARTH) {
            Text focus=null;
            if (layer<MOON) {
                for (var node:NODES) {
                    var p=PlanetInfrastructure.position(scale,ZONES[layer-EARTH],node);
                    if (marker(ctx,p,mx,my)) focus=Text.translatable("hud.drmd.route.node."+id(node));
                }
            } else if (layer>=TRANSFER) {
                var p=LunarTransferRoute.of(scale).repairDeck(layer-TRANSFER);
                focus=marker(ctx,p,mx,my) ? label("xyz",p.getX(),p.getY(),p.getZ()) : label("service");
            } else {
                marker(ctx,PlanetSurvey.lunarBay(scale,layer-MOON),mx,my);
                marker(ctx,new BlockPos(ArchonMoon.CENTER_X,sectionY,ArchonMoon.CENTER_Z),mx,my);
            }
            line(ctx,focus!=null?focus:label("rooms"),bottom+12,0xc2e3ee);
            if (hover) line(ctx,label("xyz",pixelX((mx-left)*W/w),sectionY,pixelZ((my-top)*H/h)),bottom+24,0xf0ffee);
        } else {
            boolean local=layer==PORT;
            if (layer<SUMMER) {
                int x=local?width/2:left+(babel.x()<0?w/4:3*w/4);
                int y=local?top+h/2:top+(int)(Math.asin(Math.abs((double)babel.x())/scale.earthRadius())*h/Math.PI);
                ctx.fill(x-3,y,x+4,y+1,0xffffc548);
                ctx.fill(x,y-3,x+1,y+4,0xffffc548);
                line(ctx,local ? label("babel",babel.x(),babel.y(),babel.z(),babel.topY())
                        : label("bodies",scale.earthDiameter(),ContinuumAltitudeProfile.MOON_BASE_Y,
                                      scale.moonTopY()-1,scale.moonEdge()),bottom+11,0xc2e3ee);
                line(ctx,local?label("legend"):depths,bottom+22,0xc2e3ee);
            } else line(ctx,label("climate"),bottom+12,0xc2e3ee);
            if (hover) {
                var p=sample((mx-left)*W/w,(my-top)*H/h);
                long latitude=Math.round(Math.toDegrees(Math.asin(p.latitude)));
                line(ctx,layer>=SUMMER ? label("humidity",latitude,Math.round(100*p.height))
                    : label("sample",Math.round(p.x),Math.round(p.y),Math.round(p.z),Math.round(p.height),latitude),
                    bottom+34,0xf0ffee);
            }
        }
        if (!hover) line(ctx, notice==null ? label("scroll",layer+1,LAYERS) : notice,bottom+34,0xb8e3cc);
    }

    private boolean marker(DrawContext ctx,BlockPos p,int mx,int my) {
        int x=left+(p.getX()-originX)*w/(SPAN*2);
        int y=top+(p.getZ()-originZ)*h/SPAN;
        boolean focus=Math.abs(x-mx)<=5 && Math.abs(y-my)<=5;
        ctx.fill(x-2,y-2,x+3,y+3,focus?0xffffffff:0xffffc548);
        return focus;
    }

    @Override public void removed() { release(); }
    @Override public void close() { client.setScreen(parent); }
}
