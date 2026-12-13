package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.SupporterEntity;
import com.terminaldetector.drmd.entity.model.SupporterModel;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.util.Identifier;

/** Paint is supplied by the individual panels and instruments in the model. */
public final class SupporterRenderer extends MobEntityRenderer<SupporterEntity,SupporterModel> {
    public static final EntityModelLayer LAYER=new EntityModelLayer(Identifier.of(DescentMod.MOD_ID,"supporter"),"main");
    private static final Identifier WHITE=Identifier.ofVanilla("textures/misc/white.png");

    public SupporterRenderer(EntityRendererFactory.Context context) {
        super(context,new SupporterModel(context.getPart(LAYER)),.24f);
    }

    @Override public Identifier getTexture(SupporterEntity entity){return WHITE;}
}
