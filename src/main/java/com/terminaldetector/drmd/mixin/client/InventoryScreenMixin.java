package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.client.screen.DroneInventoryPanel;
import com.terminaldetector.drmd.client.screen.WireMapScreen;
import com.terminaldetector.drmd.client.screen.BabelJournalScreen;
import com.terminaldetector.drmd.client.screen.BestiaryScreen;
import com.terminaldetector.drmd.client.screen.SubspaceScreen;
import com.terminaldetector.drmd.network.SubspaceSync;
import net.minecraft.client.gui.widget.ButtonWidget;
import com.terminaldetector.drmd.client.screen.UnifiedInventoryScreen;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.network.ModNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.AbstractInventoryScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.screen.recipebook.RecipeBookWidget;
import net.minecraft.client.gui.widget.TexturedButtonWidget;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Extend the original player screen without replacing its crafting, recipe, armour or input handlers. */
@Mixin(InventoryScreen.class)
public abstract class InventoryScreenMixin extends AbstractInventoryScreen<PlayerScreenHandler> {
    @Shadow @Final private RecipeBookWidget recipeBook;
    @Shadow private boolean narrow;
    @Unique private boolean drmd$announced;
    @Unique private net.minecraft.entity.Entity drmd$menuVehicle;
    @Unique private boolean drmd$openingChild;
    @Unique private ButtonWidget drmd$map,drmd$journal,drmd$expedition,drmd$bestiary;
    @Unique private DroneInventoryPanel drmd$panel;
    @Unique private TexturedButtonWidget drmd$bookToggle;

    protected InventoryScreenMixin(PlayerScreenHandler menu,PlayerInventory bag,Text title){super(menu,bag,title);}

    @WrapOperation(method={"init","handledScreenTick"},at=@At(value="INVOKE",
        target="Lnet/minecraft/client/network/ClientPlayerInteractionManager;hasCreativeInventory()Z"))
    private boolean drmd$useCatalogue(ClientPlayerInteractionManager manager, Operation<Boolean> original){
        return !((Object)this instanceof UnifiedInventoryScreen) && original.call(manager);
    }

    // On smaller screens use vanilla's full-screen recipe mode. On wide screens
    // the book remains at its vanilla position to the left of the crafting grid.
    @ModifyConstant(method="init",constant=@Constant(intValue=379))
    private int drmd$bookThreshold(int original){return 620;}

    @Inject(method="init",at=@At("HEAD"))
    private void drmd$prepare(CallbackInfo ci){
        backgroundWidth=DroneInventoryPanel.WIDTH;
        drmd$panel=null;
        drmd$bookToggle=null;
    }

    @Inject(method="init",at=@At("TAIL"))
    private void drmd$mount(CallbackInfo ci){
        if(client==null || client.currentScreen!=(Object)this)return;
        for(var child:children())if(child instanceof TexturedButtonWidget b && b.getX()==x+104){
            drmd$bookToggle=b;
            break;
        }
        if(!drmd$announced){
            drmd$menuVehicle=client.player.getVehicle();
            ClientPlayNetworking.send(new ModNetworking.ActionPayload("drone_inventory"));
            drmd$announced=true;
        }
        drmd$map=addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.expedition.map"),this::drmd$openChild)
            .dimensions(x,y-23,46,19).build());
        drmd$journal=addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.babel.journal.open"),this::drmd$openChild)
            .dimensions(x+48,y-23,54,19).build());
        drmd$bestiary=addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.bestiary.title"),this::drmd$openChild)
            .dimensions(x+104,y-23,72,19).build());
        drmd$expedition=addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.expedition.open"),this::drmd$openChild)
            .dimensions(x+104,y-23,72,19).build());
        drmd$panel=new DroneInventoryPanel(handler,textRenderer);
        for(var button:drmd$panel.buttons())addDrawableChild(button);
        drmd$layout();
    }

    @Unique private void drmd$openChild(ButtonWidget button){
        if(client.world==null || !handler.getCursorStack().isEmpty())return;
        var parent=(InventoryScreen)(Object)this;
        drmd$openingChild=true;
        try{
            if(button==drmd$journal)client.setScreen(new BabelJournalScreen(parent,client.world));
            else if(button==drmd$expedition)client.setScreen(new SubspaceScreen(parent,client.world));
            else if(button==drmd$bestiary)client.setScreen(new BestiaryScreen(parent,client.world));
            else client.setScreen(new WireMapScreen(parent,client.world));
        }
        finally{drmd$openingChild=false;}
    }

    // The server revokes the original rack on dismount. Close via vanilla so
    // the cursor stack is returned and a stale panel cannot predict new swaps.
    @Inject(method="handledScreenTick",at=@At("HEAD"),cancellable=true)
    private void drmd$checkVehicle(CallbackInfo ci){
        if(drmd$announced && client.player!=null && client.player.getVehicle()!=drmd$menuVehicle){
            close();
            ci.cancel();
        }
    }

    @Override public void removed(){
        // Closing container zero for a child view would clear its 2x2 crafting result.
        if(drmd$openingChild)return;
        if(drmd$announced && client!=null && client.getNetworkHandler()!=null){
            ClientPlayNetworking.send(new ModNetworking.ActionPayload("drone_inventory_close"));
            drmd$announced=false;
        }
        super.removed();
    }

    @Unique private void drmd$layout(){
        if(drmd$panel==null)return;
        boolean open=recipeBook.isOpen();
        x=recipeBook.findLeftEdge(width,open&&!narrow?176:DroneInventoryPanel.WIDTH);
        if(drmd$bookToggle!=null)drmd$bookToggle.setX(x+104);
        boolean expedition=client.world!=null&&SubspaceSync.current(client.world.getRegistryKey().getValue()).available();
        // A second row fits even at GUI height 240. Stay clear of the recipe book and drone pane.
        drmd$map.setDimensionsAndPosition(expedition?87:46,expedition?16:19,x,y-(expedition?36:23));
        drmd$journal.setDimensionsAndPosition(expedition?87:54,expedition?16:19,x+(expedition?89:48),y-(expedition?36:23));
        drmd$expedition.setDimensionsAndPosition(87,16,x,y-18);
        drmd$bestiary.setDimensionsAndPosition(expedition?87:72,expedition?16:19,x+(expedition?89:104),y-(expedition?18:23));
        drmd$expedition.visible=expedition&&(!open||!narrow);
        drmd$expedition.active=expedition&&handler.getCursorStack().isEmpty();
        drmd$bestiary.visible=drmd$journal.visible=drmd$map.visible=!open || !narrow;
        drmd$bestiary.active=drmd$journal.active=drmd$map.active=handler.getCursorStack().isEmpty();
        drmd$panel.layout(x,y,!open||!narrow);
    }

    @Inject(method="render",at=@At("HEAD"))
    private void drmd$align(DrawContext context,int mouseX,int mouseY,float delta,CallbackInfo ci){drmd$layout();}

    @Inject(method="drawBackground",at=@At("HEAD"))
    private void drmd$textureWidth(DrawContext ctx,float delta,int mouseX,int mouseY,CallbackInfo ci){backgroundWidth=176;}

    @Inject(method="drawBackground",at=@At("RETURN"))
    private void drmd$equipment(DrawContext ctx,float delta,int mouseX,int mouseY,CallbackInfo ci){
        backgroundWidth=DroneInventoryPanel.WIDTH;
        if(drmd$panel!=null)drmd$panel.draw(ctx,mouseX,mouseY);
    }

    @Inject(method="render",at=@At("RETURN"))
    private void drmd$hints(DrawContext context,int mouseX,int mouseY,float delta,CallbackInfo ci){
        if(drmd$panel!=null)drmd$panel.hint(context,mouseX,mouseY);
    }

    // Capture a drag only if it began on the hull with an empty cursor. A drag that
    // started at a real slot stays with HandledScreen even when it crosses the hull.
    @Inject(method="mouseClicked",at=@At("HEAD"),cancellable=true)
    private void drmd$startInspection(double mx,double my,int button,CallbackInfoReturnable<Boolean> ci){
        if(drmd$panel!=null && drmd$panel.beginInspection(mx,my,button))ci.setReturnValue(true);
    }

    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy){
        if(drmd$panel!=null && drmd$panel.dragInspection(button,dx,dy))return true;
        return super.mouseDragged(mx,my,button,dx,dy);
    }

    @Inject(method="mouseReleased",at=@At("HEAD"),cancellable=true)
    private void drmd$endInspection(double mx,double my,int button,CallbackInfoReturnable<Boolean> ci){
        if(drmd$panel!=null && drmd$panel.endInspection(button))ci.setReturnValue(true);
    }

    @Inject(method="isClickOutsideBounds",at=@At("HEAD"),cancellable=true)
    private void drmd$insidePanel(double mx,double my,int left,int top,int button,CallbackInfoReturnable<Boolean> ci){
        if(drmd$panel!=null && (drmd$panel.contains(mx,my) || drmd$map.visible && mx>=x && mx<x+176 && my>=drmd$map.getY() && my<y))ci.setReturnValue(false);
    }
}
