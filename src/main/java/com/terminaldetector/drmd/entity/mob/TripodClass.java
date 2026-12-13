package com.terminaldetector.drmd.entity.mob;

import java.util.Locale;

/** Stable save names. Distances in blocks, mass in the same block equivalents as a carrier. */
public enum TripodClass {
    LIGHT   (10, .22,  .48,   32, 300, .26, 1.6,  5, 12, 34, 1.10f, 2.8f),
    MEDIUM  (20, .235, .51,  130, 460, .21, 2.2,  4, 21, 51, 1.35f, 3.2f),
    HEAVY   (35, .26,  .56,  420, 710, .16, 2.9,  3, 32, 72, 1.70f, 3.9f),
    COLOSSUS(50, .27,  .58, 1100, 980, .11, 3.5,  2, 45, 95, 2.05f, 4.8f),
    FLYING  (16, .225, .82,   92, 400, .23, 1.8,  6, 25, 55, 1.3f,  3.2f);

    private static final TripodClass[] TABLE=values();
    private final double height,footRadius,width,mass;
    public final double health,speed,step,turn,standoff,range;
    public final float chargeSeconds,recovery;
    TripodClass(double height,double radius,double width,double mass,double health,double speed,
                double step,double turn,double standoff,double range,float charge,float recovery) {
        this.height=height;this.footRadius=radius*height;this.width=width*height;this.mass=mass;
        this.health=health;this.speed=speed;this.step=step;this.turn=turn;this.standoff=standoff;
        this.range=range;this.chargeSeconds=charge;this.recovery=recovery;
    }
    public double height(){return height;}
    public double footRadius(){return footRadius;}
    public double width(){return width;}
    public double mass(){return mass;}
    public String id(){return name().toLowerCase(Locale.ROOT);}
    public static TripodClass byIndex(int index){return index>=0&&index<TABLE.length?TABLE[index]:LIGHT;}
    public static TripodClass parse(String name){
        for(var type:TABLE)if(type.name().equalsIgnoreCase(name))return type;
        return LIGHT;
    }
}
