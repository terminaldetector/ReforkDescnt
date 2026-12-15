package com.terminaldetector.drmd.world.contraption.mech;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.contraption.*;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity.Cell;
import com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingSystem;
import com.terminaldetector.drmd.world.mega.SkyUfoBeaconItem;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.List;
import static net.minecraft.server.command.CommandManager.*;

public final class MechCommands {
    private MechCommands() {}
    public static LiteralArgumentBuilder<ServerCommandSource> root() {
        var root=literal("d6mech");
        root.then(literal("save").then(argument("slot", IntegerArgumentType.integer(3,5))
                .executes(c->edit(c.getSource().getPlayerOrThrow(),IntegerArgumentType.getInteger(c,"slot"),false))));
        root.then(literal("follow").then(argument("enabled",BoolArgumentType.bool())
                .executes(c->edit(c.getSource().getPlayerOrThrow(),-1,BoolArgumentType.getBool(c,"enabled")))));
        root.then(literal("launch").then(argument("model",IntegerArgumentType.integer(0,5))
                .then(argument("create",BoolArgumentType.bool()).then(argument("head",IntegerArgumentType.integer(0,2))
                .then(argument("follow",BoolArgumentType.bool()).executes(c->launch(c.getSource().getPlayerOrThrow(),
                        IntegerArgumentType.getInteger(c,"model"),BoolArgumentType.getBool(c,"create"),
                        IntegerArgumentType.getInteger(c,"head"),BoolArgumentType.getBool(c,"follow"))))))));
        return root;
    }
    private static boolean allowed(ServerPlayerEntity p) {
        return p.getServerWorld().getServer().isOnThread() && p.isAlive() && !p.isRemoved()
                && p.interactionManager.getGameMode()==GameMode.CREATIVE
                && p.getMainHandStack().isOf(ModItems.MECH_HANGAR);
    }
    private static int report(ServerPlayerEntity p,int result,String key,Object... args) {
        p.sendMessage(Text.translatable("message.drmd.mech."+key,args),false);
        return result;
    }
    private static int edit(ServerPlayerEntity p,int slot,boolean follow) {
        if (!allowed(p)) return report(p,0,"access");
        var target=BodyBlockInteraction.target(p,p.getEyePos(),BodyBlockInteraction.viewDirection(p),40).orElse(null);
        if (target==null) return report(p,0,"aim");
        var body=target.body();
        var world=p.getServerWorld();
        if (body.controlCore().mech()==null) {
            for (var link:BodyJointRegistry.get(world).forBody(body.getUuid())) {
                if (!link.b().body().equals(body.getUuid())) continue;
                var parent=BodySpatialIndex.find(world,link.a().body()).orElse(null);
                if (parent!=null && parent.controlCore().mech()!=null) { body=parent; break; }
            }
        }
        var control=body.controlCore();
        var pilot=control.mech();
        if (control.bound() || (pilot!=null && !p.getUuid().equals(pilot.owner))) return report(p,0,"busy");
        if (slot<0) {
            if (pilot==null) return report(p,0,"aim");
            pilot.order(follow);
            return report(p,1,follow?"following":"holding");
        }
        try {
            MechPlans.save(p.getMainHandStack(),slot,body.cells());
            p.getInventory().markDirty();
            p.currentScreenHandler.sendContentUpdates();
            return report(p,1,"saved",slot-2);
        } catch (IllegalArgumentException invalid) {
            return report(p,0,"invalid");
        }
    }

    private static int launch(ServerPlayerEntity p,int model,boolean create,int head,boolean follow) {
        if (!allowed(p)) return report(p,0,"access");
        var cooldown=p.getItemCooldownManager();
        if (cooldown.isCoolingDown(ModItems.MECH_HANGAR)) return report(p,0,"cooldown");
        List<Cell> grid;
        try { grid=MechPlans.cells(p.getMainHandStack(),model,create); }
        catch (IllegalStateException | IllegalArgumentException badPlan) {
            return report(p,0,create && model<3 ? "create" : "invalid");
        }
        var rotor=MechPlans.head(grid,head);
        if (head!=0 && rotor.isEmpty()) return report(p,0,"mount");
        var core=grid.stream().filter(c->BodyControlCore.isCore(c.state())).findFirst().orElseThrow().pos();
        var world=p.getServerWorld();
        var aim=BodyBlockInteraction.viewDirection(p);
        var forward=new Vec3d(aim.x,0,aim.z);
        if (forward.lengthSquared()<.001) forward=Vec3d.fromPolar(0,p.getYaw());
        forward=forward.normalize();
        var centre=p.getBlockPos().add((int)Math.round(20*forward.x),1,(int)Math.round(20*forward.z));
        // Rotate around the centre of the grid's origin cell so the bounds stay block aligned.
        double halfAngle=Math.round(Math.atan2(forward.x,forward.z)/(Math.PI*.5))*Math.PI*.25;
        var q=new Quat(0,Math.sin(halfAngle),0,Math.cos(halfAngle));
        var offset=q.rotate(new com.terminaldetector.drmd.client.portal.PortalTransform.Vec3(.5,0,.5));
        var origin=Vec3d.of(centre).add(.5-offset.x(),0,.5-offset.z());
        int radius=0,height=0;
        for (var c:grid) {
            radius=Math.max(radius,Math.max(Math.abs(c.pos().getX()),Math.abs(c.pos().getZ())));
            height=Math.max(height,c.pos().getY());
        }
        if (!rotor.isEmpty()) {
            var pivot=rotor.getFirst().pos();
            radius=Math.max(radius,Math.max(Math.abs(pivot.getX()),Math.abs(pivot.getZ()))+(head==1?3:2));
            height+=head==1?2:4;
        }
        var min=centre.add(-radius,0,-radius);
        var max=centre.add(radius,height,radius);
        if (world.isOutOfHeightLimit(min) || world.isOutOfHeightLimit(max)
                || !world.getWorldBorder().contains(min) || !world.getWorldBorder().contains(max))
            return report(p,0,"unloaded");
        var failure=SkyUfoBeaconItem.checkSpace(world,min,max);
        if (failure!=null) return report(p,0,failure);
        BlockBodyEntity base=null,child=null;
        boolean committed=false;
        try {
            base=BlockBodyEntity.createLocal(world,grid,origin,q,Vec3d.ZERO,Vec3d.ZERO);
            base.setPhysicsGravity(false);
            if (!rotor.isEmpty()) {
                child=BlockBodyEntity.createLocal(world,rotor,origin,q,Vec3d.ZERO,Vec3d.ZERO);
                child.setPhysicsGravity(false);
                var axle=rotor.getFirst().pos();
                if (!MechanicalBearingSystem.connect(world,base,axle.down(),child,axle)) return report(p,0,"mount");
            }
            base.controlCore().attachMech(new MechPilot(p.getUuid(),core,follow));
            committed=true;
        } catch (IllegalStateException | IllegalArgumentException invalid) {
            return report(p,0,"failed");
        } finally {
            if (!committed) {
                if (child!=null) child.discard();
                if (base!=null) base.discard();
            }
        }
        cooldown.set(ModItems.MECH_HANGAR,20);
        var name=model<3 ? Text.translatable("screen.drmd.mech_hangar.model."+model)
                : Text.translatable("screen.drmd.mech_hangar.slot",model-2);
        return report(p,1,"launched",name,grid.size()+rotor.size());
    }
}
