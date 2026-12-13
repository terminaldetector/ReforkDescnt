package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.client.screen.DroneInventoryPanel;
import com.terminaldetector.drmd.client.screen.WireMapScreen;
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
    @Unique private boolean drmd$openingMap;
    @Unique private ButtonWidget drmd$map;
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
            ClientPlayNetworking.send(new ModNetworking.ActionPayload("drone_inventory"));
            drmd$announced=true;
        }
        drmd$map=addDrawableChild(ButtonWidget.builder(Text.translatable("drmd.map.title"),b->{
            if(client.world==null || !handler.getCursorStack().isEmpty())return;
            drmd$openingMap=true;
            try{client.setScreen(new WireMapScreen((InventoryScreen)(Object)this,client.world));}
            finally{drmd$openingMap=false;}
        }).dimensions(x,y-23,176,19).build());
        drmd$panel=new DroneInventoryPanel(handler,textRenderer);
        for(var button:drmd$panel.buttons())addDrawableChild(button);
        drmd$layout();
    }

    @Override public void removed(){
        // A map is a child view. Closing container zero here would clear its 2x2 crafting result.
        if(drmd$openingMap)return;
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
        drmd$map.setPosition(x,y-23);
        drmd$map.visible=!open || !narrow;
        drmd$map.active=handler.getCursorStack().isEmpty();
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

    @Inject(method="isClickOutsideBounds",at=@At("HEAD"),cancellable=true)
    private void drmd$insidePanel(double mx,double my,int left,int top,int button,CallbackInfoReturnable<Boolean> ci){
        if(drmd$panel!=null && (drmd$panel.contains(mx,my) || drmd$map.visible && mx>=x && mx<x+176 && my>=y-23 && my<y))ci.setReturnValue(false);
    }
}
