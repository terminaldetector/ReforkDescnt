package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import java.util.Optional;

/** Absence inherits ambient gravity. An explicit zero vector cancels it inside the room. */
public record BodyGravityField(Vec3 localAcceleration,BodyBounds localVolume,boolean enabled) {
    public static final BodyGravityField NONE=new BodyGravityField(new Vec3(0,0,0),
        new BodyBounds(new Vec3(-1,-1,-1),new Vec3(1,1,1)),false);
    public BodyGravityField(Vec3 acceleration,BodyBounds bounds) {this(acceleration,bounds,true);}
    public BodyGravityField {
        BodyBounds.finite(localAcceleration);
        if(localVolume==null||localAcceleration.length()>64||!enabled&&localAcceleration.lengthSquared()!=0)
            throw new IllegalArgumentException("invalid body gravity field");
    }
    public boolean weightless(){return enabled && localAcceleration.lengthSquared()==0;}
    public Optional<Vec3> at(Vec3 world,Vec3 bodyPosition,Vec3 localCom,Quat rotation) {
        if(!enabled())return Optional.empty();
        Vec3 local=localCom.plus(rotation.inverse().rotate(world.minus(bodyPosition)));
        if(local.x()<localVolume.min().x()||local.y()<localVolume.min().y()||local.z()<localVolume.min().z()
            ||local.x()>localVolume.max().x()||local.y()>localVolume.max().y()||local.z()>localVolume.max().z())return Optional.empty();
        return Optional.of(rotation.rotate(localAcceleration));
    }
}
