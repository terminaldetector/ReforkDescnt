package com.terminaldetector.drmd.client.flight;

import com.terminaldetector.drmd.client.hud.WireMapRenderer;
import com.terminaldetector.drmd.client.hud.WireMapSurvey;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.mixin.client.CameraAccessor;
import com.terminaldetector.drmd.network.ModNetworking.CameraMount;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** A single main view on loaded geometry. No extra render passes, camera entity or control lease. */
public final class BridgeView extends Screen {
    private final ClientWorld world;
    private final ClientPlayerEntity player;
    private final BlockBodyEntity body;
    private final boolean captain;
    private final List<CameraMount> mounts;
    private final WireMapSurvey survey;
    private final WireMapRenderer renderer;
    private ButtonWidget map, previous, next;
    private int selected;
    private float yaw=35, pitch=30, zoom=1;

    private BridgeView(MinecraftClient mc, BlockBodyEntity body, int selected, List<CameraMount> mounts) {
        super(label("map"));
        world=mc.world;
        player=mc.player;
        this.body=body;
        this.selected=selected;
        captain=selected==-1;
        this.mounts=List.copyOf(mounts);
        survey=captain ? new WireMapSurvey() : null;
        renderer=captain ? new WireMapRenderer() : null;
    }

    private static Text label(String key,Object... args) {
        return Text.translatable("drmd.bridge."+key,args);
    }

    public static void open(int bodyId, int selected, List<CameraMount> cameras) {
        var mc=MinecraftClient.getInstance();
        if(mc.currentScreen!=null || mc.world==null || mc.player==null || mc.getCameraEntity()!=mc.player
                || mc.player.currentScreenHandler!=mc.player.playerScreenHandler
                || !mc.player.playerScreenHandler.getCursorStack().isEmpty()
                || selected < -1 || selected>=cameras.size())return;
        var body=bodyId==-1 ? null : BodySpatialIndex.find(mc.world,bodyId).orElse(null);
        if(body==null && bodyId!=-1)return;
        var view=new BridgeView(mc,body,selected,cameras);
        if(view.connected(mc) && (selected==-1 || view.online(cameras.get(selected))))mc.setScreen(view);
        else mc.player.sendMessage(label("signal"),true);
    }

    private boolean connected(MinecraftClient mc) {
        if(mc.world!=world || mc.player!=player || !player.isAlive() || player.isSpectator()
                || mc.getCameraEntity()!=player || player.currentScreenHandler!=player.playerScreenHandler
                || body!=null && (body.isRemoved() || body.getWorld()!=world))return false;
        if(captain)return body!=null && UfoControlClient.controls(body.getUuid());
        // Direct inspection never grants access to another mount, even if the ship moves.
        Vec3d position=Vec3d.ofCenter(mounts.get(selected).pos());
        double reach=Math.min(7,player.getBlockInteractionRange()+1);
        return player.getEyePos().squaredDistanceTo(body==null ? position : body.localToWorld(position))<=reach*reach;
    }

    private boolean online(CameraMount mount) {
        BlockState state=body!=null ? body.getLocalBlock(mount.pos())
                : WorldAccess.of(world).readIfLoaded(mount.pos()).orElse(null);
        if(state==null || !state.isOf(ModWorldBlocks.SHIP_CAMERA) || !state.contains(Properties.FACING)
                || state.get(Properties.FACING)!=mount.facing())return false;
        BlockPos lens=mount.pos().offset(mount.facing());
        BlockState front=body!=null ? body.getLocalBlock(lens) : WorldAccess.of(world).readIfLoaded(lens).orElse(null);
        return front!=null && !front.isOpaque();
    }

    public static boolean watching() {
        return MinecraftClient.getInstance().currentScreen instanceof BridgeView view
                && view.selected>=0 && !OffscreenWorldView.busy();
    }

    /** Called at the end of the normal Minecraft camera update. Returning to any other screen
     * automatically gives the next render back to the player, even on death or disconnection. */
    public static boolean apply(Camera camera, CameraAccessor access, float delta) {
        var mc=MinecraftClient.getInstance();
        if(!(mc.currentScreen instanceof BridgeView view) || view.selected<0 || !view.connected(mc))return false;
        CameraMount mount=view.mounts.get(view.selected);
        if(!view.online(mount))return false;
        Direction dir=mount.facing();
        Vec3 forward=new Vec3(dir.getOffsetX(),dir.getOffsetY(),dir.getOffsetZ());
        Vec3 up=dir.getOffsetY()==0 ? new Vec3(0,1,0) : new Vec3(0,0,-dir.getOffsetY());
        Vec3d eye=mount.eye();
        if(view.body!=null) {
            var body=view.body;
            var predicted=BoardingClient.bodyView(body,delta);
            var rotation=predicted==null ? body.renderRotation(delta) : predicted.rotation();
            var centre=predicted==null ? body.renderMassPosition(delta) : predicted.position();
            eye=BoardingSystem.mc(centre.plus(rotation.rotate(BoardingSystem.pure(eye).minus(body.localCentre()))));
            forward=rotation.rotate(forward);
            up=rotation.rotate(up);
        }
        BoardingCamera.orient(camera,access,forward,up);
        access.drmd$invokeSetPos(eye);
        return true;
    }

    @Override public boolean shouldPause(){return false;}
    @Override public void renderBackground(DrawContext context,int mx,int my,float delta){}

    @Override protected void init() {
        addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"),button->close())
                .dimensions(width-73,5,68,18).build());
        if(!captain)return;
        map=addDrawableChild(ButtonWidget.builder(title,b->map()).dimensions(6,5,98,18).build());
        previous=addDrawableChild(ButtonWidget.builder(Text.literal("◀"),b->cycle(-1))
                .dimensions(108,5,24,18).build());
        next=addDrawableChild(ButtonWidget.builder(label("cameras"),b->cycle(1))
                .dimensions(134,5,94,18).build());
        updateButtons();
    }

    private void updateButtons() {
        map.active=selected>=0;
        previous.active=next.active=mounts.size()>(selected>=0 ? 1 : 0);
        next.setMessage(selected<0 ? label("cameras") : label("camera",selected+1,mounts.size()));
    }

    private void map() {
        if(!captain)return;
        selected=-1;
        updateButtons();
    }

    private void cycle(int step) {
        if(!captain || mounts.isEmpty())return;
        int i=selected<0 && step<0 ? 0 : selected;
        for(int n=0;n<mounts.size();n++) {
            i=Math.floorMod(i+step,mounts.size());
            if(!online(mounts.get(i)))continue;
            selected=i;
            updateButtons();
            return;
        }
        player.sendMessage(label("signal"),true);
        map();
    }

    @Override public void tick() {
        if(!connected(client)){close();return;}
        if(selected<0) {
            survey.tick(client,BlockPos.ofFloored(centre(1)));
        } else if(!online(mounts.get(selected))) {
            if(captain)cycle(1);
            else close();
        }
    }

    private Vec3d centre(float delta) {
        var predicted=BoardingClient.bodyView(body,delta);
        return BoardingSystem.mc(predicted==null ? body.renderMassPosition(delta) : predicted.position());
    }

    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if(DescentKeybinds.bridge.matchesKey(key,scan) || client.options.inventoryKey.matchesKey(key,scan)){
            close();return true;
        }
        if(captain)switch(key) {
            case GLFW.GLFW_KEY_LEFT -> {cycle(-1);return true;}
            case GLFW.GLFW_KEY_RIGHT -> {cycle(1);return true;}
            case GLFW.GLFW_KEY_M -> {map();return true;}
        }
        return super.keyPressed(key,scan,modifiers);
    }

    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(selected>=0 || button!=0 || y<28 || y>=height-23)return super.mouseDragged(x,y,button,dx,dy);
        yaw=MathHelper.wrapDegrees(yaw+(float)dx*.7f);
        pitch=MathHelper.clamp(pitch-(float)dy*.7f,-89f,90f);
        return true;
    }

    @Override public boolean mouseScrolled(double x,double y,double horizontal,double amount){
        if(selected>=0)return super.mouseScrolled(x,y,horizontal,amount);
        zoom=MathHelper.clamp((float)(zoom*Math.pow(1.16,amount)),.35f,5f);
        return true;
    }

    @Override public void render(DrawContext ctx,int mx,int my,float delta) {
        if(!connected(client))return;
        if(selected<0) {
            ctx.fill(0,0,width,height,0xff061019);
            var predicted=BoardingClient.bodyView(body,delta);
            var rotation=predicted==null ? body.renderRotation(delta) : predicted.rotation();
            Vec3d forward=BoardingSystem.mc(rotation.rotate(new Vec3(0,0,1)));
            Vec3d origin=BoardingSystem.mc(predicted==null ? body.renderMassPosition(delta) : predicted.position());
            renderer.draw(ctx,client,survey,6,30,width-12,height-55,yaw,pitch,zoom,Integer.MAX_VALUE,2,
                    null,null,null,delta,origin,forward);
            var p=BlockPos.ofFloored(origin);
            ctx.drawTextWithShadow(textRenderer,"X "+p.getX()+"   Y "+p.getY()+"   Z "+p.getZ(),10,32,0xff8cd3dc);
            ctx.drawCenteredTextWithShadow(textRenderer,label("pan"),width/2,height-35,0xff92afbd);
            var actor=renderer.hoveredContact(mx,my);
            if(actor!=null)ctx.drawTooltip(textRenderer,actor.getDisplayName(),mx,my);
        }
        ctx.fill(0,0,width,27,0xee0b1e2c);
        ctx.fill(0,26,width,27,0xff60dbe1);
        ctx.fill(0,height-21,width,height,0xee0b1e2c);
        if(!captain)ctx.drawTextWithShadow(textRenderer,label("camera",1,1),10,10,0xff61f1eb);
        if(selected>=0){
            var lens=mounts.get(selected);
            // The signs are ship-local on a moving hull and world axes on stationary cameras.
            String axis=switch(lens.facing()){
                case NORTH -> "−Z";
                case SOUTH -> "+Z";
                case WEST -> "−X";
                case EAST -> "+X";
                case UP -> "+Y";
                case DOWN -> "−Y";
            };
            String bearing=axis+"   [ "+lens.x()+", "+lens.y()+", "+lens.z()+" ]";
            ctx.fill(5,30,15+textRenderer.getWidth(bearing),46,0xb40b1e2c);
            ctx.drawTextWithShadow(textRenderer,bearing,10,34,0xff61f1eb);
        }
        ctx.drawCenteredTextWithShadow(textRenderer,captain ? label("controls") : label("exit"),
                width/2,height-15,0xffc0e6eb);
        super.render(ctx,mx,my,delta);
    }
}
