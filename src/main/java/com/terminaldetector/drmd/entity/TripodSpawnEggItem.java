package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodEntity;

public final class TripodSpawnEggItem extends VariantSpawnEggItem<TripodEntity> {
    public TripodSpawnEggItem(TripodClass variant) {
        super(ModEntities.TRIPOD, mob -> mob.setTripodClass(variant));
    }
}
