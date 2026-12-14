package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.entity.FlightEnemyKind;
import java.util.*;

/** Original low-poly hulls in metres: +Z nose,+Y up. Immutable and shared by every instance. */
public final class FlightEnemyMesh {
    public record Vertex(float x,float y,float z){}
    /** Two banks of 32 px trim tiles. The second bank carries chipped and exposed material. */
    public enum Panel {
        BARE, SHELL, LOUVRE, MANEUVER, RIM, LEFT, RIGHT, JUNCTION,
        LOWER, BROW, NECK, TRAILING, SPINE, EYE, OPTIC, DRIVE;
        public float u(int corner, boolean chipped) {
            return ((ordinal()%4 + (chipped ? 4 : 0))*32 + (corner==1||corner==2 ? 31.5f : .5f))/256;
        }
        public float v(int corner) {
            return (ordinal()/4*32 + (corner>=2 ? .5f : 31.5f))/128;
        }
    }

    public record Face(List<Vertex> vertices,Vertex normal,int rgb,boolean emissive,boolean closedHull,Panel panel){
        public Face(List<Vertex> vertices,Vertex normal,int rgb,boolean emissive,boolean closedHull){
            this(vertices,normal,rgb,emissive,closedHull,Panel.BARE);
        }
        public Face{vertices=List.copyOf(vertices);}
        /** External/custom faces stay two-sided unless their closed hull was explicitly authored. */
        public Face(List<Vertex> vertices,Vertex normal,int rgb,boolean emissive){this(vertices,normal,rgb,emissive,false);}
    }
    private static final Map<FlightEnemyKind,List<Face>> MESHES=new EnumMap<>(FlightEnemyKind.class);
    private static final Map<FlightEnemyKind,List<Face>> DISTANT_MESHES = new EnumMap<>(FlightEnemyKind.class);
    static {
        for (var kind : FlightEnemyKind.values()) {
            List<Face> faces = build(kind);
            MESHES.put(kind, faces);
            DISTANT_MESHES.put(kind, kind == FlightEnemyKind.TELEPORT_FLYER ? faces
                : faces.stream().filter(face -> !face.emissive()).toList());
        }
    }
    private FlightEnemyMesh(){}
    public static List<Face> faces(FlightEnemyKind kind){return MESHES.get(Objects.requireNonNull(kind));}
    public static List<Face> faces(FlightEnemyKind kind, boolean detail) {
        return detail ? faces(kind) : DISTANT_MESHES.get(Objects.requireNonNull(kind));
    }
    /** Distant vertex-submission LOD only: reject the hidden side of an authored closed hull.
     * Open fins, phase vanes and custom faces remain two-sided. The camera is in the same
     * local, unscaled hull frame as these vertices; near/inside/unknown views fail open.
     * No per-entity mesh/filter allocations and no changes to the actual actor or collider. */
    public static boolean emitFace(FlightEnemyKind kind,Face face,boolean detail,double cameraX,double cameraY,double cameraZ){
        if(detail||!face.closedHull())return true;
        double distanceSquared=cameraX*cameraX+cameraY*cameraY+cameraZ*cameraZ;
        if(!Double.isFinite(distanceSquared)||distanceSquared<=kind.diameter*kind.diameter*.25)return true;
        var p=face.vertices().getFirst();var n=face.normal();
        double side=(cameraX-p.x())*n.x()+(cameraY-p.y())*n.y()+(cameraZ-p.z())*n.z();
        // Keep nearly edge-on faces despite float hull/quaternion round-off. This guard grows
        // with local camera distance, rather than assuming exact double-precision transforms.
        double tolerance=1e-5*(1+Math.abs(cameraX)+Math.abs(cameraY)+Math.abs(cameraZ));
        return !Double.isFinite(side)||side>=-tolerance;
    }
    private static Vertex v(double x,double y,double z){return new Vertex((float)x,(float)y,(float)z);}
    private static Face face(int rgb,boolean emissive,Vertex... vertices) {
        if(vertices.length<3||vertices.length>4)throw new IllegalArgumentException("triangle or quad required");
        var a=vertices[0];var b=vertices[1];var c=vertices[2];
        double ax=b.x-a.x,ay=b.y-a.y,az=b.z-a.z,bx=c.x-a.x,by=c.y-a.y,bz=c.z-a.z;
        double nx=ay*bz-az*by,ny=az*bx-ax*bz,nz=ax*by-ay*bx,len=Math.sqrt(nx*nx+ny*ny+nz*nz);
        if(len<1e-10)throw new IllegalArgumentException("degenerate hull face");
        return new Face(List.of(vertices),v(nx/len,ny/len,nz/len),rgb,emissive,!emissive);
    }
    private static Face twoSidedFace(int rgb,boolean emissive,Vertex... vertices){
        var f=face(rgb,emissive,vertices);return new Face(f.vertices(),f.normal(),f.rgb(),f.emissive(),false);
    }
    static Face plated(Panel panel, int rgb, Vertex... vertices) {
        boolean luminous = panel==Panel.EYE || panel==Panel.OPTIC || panel==Panel.DRIVE;
        var f=face(rgb,luminous,vertices);
        return new Face(f.vertices(),f.normal(),rgb,luminous,!luminous,panel);
    }

    // Local +Z points forward. Model units are blocks, the origin is the physical centre.
    private static Vertex[] ring(double radius,double z) {
        var row=new Vertex[6];
        for(int i=0;i<row.length;i++){
            double angle=Math.PI*(i+.5)/3;
            row[i]=v(Math.cos(angle)*radius,Math.sin(angle)*radius,z);
        }
        return row;
    }
    private static Vertex[] frame(double w,double h,double z) {
        return new Vertex[]{v(-w,-h,z),v(w,-h,z),v(w,h,z),v(-w,h,z)};
    }

    private static void orb(List<Face> out,int body,int dark) {
        // Three armoured bands over a hexagonal meridian. The shoulder ports lie on
        // opposing faces. Caps remain closed in the distance without the moving optic.
        var rows=new Vertex[][]{ring(.192,-.37),ring(.392,-.148),ring(.392,.148),ring(.192,.37)};
        for(int band=0;band<3;band++)for(int i=0;i<6;i++) {
            var a=rows[band];var b=rows[band+1];int next=(i+1)%6;
            boolean lateral=i==2||i==5;
            Panel panel=switch(band) {
                case 0 -> Panel.LOUVRE;
                case 1 -> lateral ? Panel.MANEUVER : Panel.SHELL;
                default -> Panel.BROW;
            };
            int tint=band==0 ? 0x458481 : lateral&&band==1 ? 0xb9c9cb : body;
            out.add(plated(panel,tint,a[i],a[next],b[next],b[i]));
        }
        var a=rows[0];var b=rows[3];
        for(int i:new int[]{0,3}){
            out.add(plated(Panel.RIM,dark,a[(i+3)%6],a[i+2],a[i+1],a[i]));
            out.add(plated(Panel.RIM,dark,b[i],b[i+1],b[i+2],b[(i+3)%6]));
        }
        out.add(plated(Panel.EYE,0xbdffed,frame(.116,.116,.374)));
        out.add(plated(Panel.DRIVE,0x68f7ff,frame(-.154,.091,-.374)));
    }

    public static final float JET_HINGE=.17f;
    /** Radians. A bank response limited to four degrees keeps the tips within the wreck cages. */
    public static float jetFlex(float bankDegrees){
        return Float.isFinite(bankDegrees)?(float)Math.toRadians(Math.clamp(bankDegrees*.09f,-4f,4f)):0;
    }
    private static void jet(List<Face> out,int body,int dark) {
        // Wreck binding is fixed by FlightWreckRig. First four faces are the port
        // wing, next four starboard, all others stay with the two-stage fuselage.
        for(int side:new int[]{-1,1}){
            var nose=v(side*.111,.102,.374);var keel=v(side*.111,-.117,.374);
            var upper=v(side*.111,.102,-.673);var lower=v(side*.111,-.117,-.673);
            var tip=v(side*.935,-.059,-.42);var end=v(side*.935,-.059,-.697);
            if(side<0){
                out.add(plated(Panel.LEFT,body,tip,nose,upper,end));
                out.add(plated(Panel.LOWER,dark,end,lower,keel,tip));
                out.add(plated(Panel.JUNCTION,0xb7d2df,keel,nose,tip));
                out.add(plated(Panel.TRAILING,0x71879f,upper,lower,end));
            }else{
                out.add(plated(Panel.RIGHT,body,nose,tip,end,upper));
                out.add(plated(Panel.LOWER,dark,lower,end,tip,keel));
                out.add(plated(Panel.JUNCTION,0xb7d2df,nose,keel,tip));
                out.add(plated(Panel.TRAILING,0x71879f,lower,upper,end));
            }
        }
        var rows=new Vertex[][]{frame(.195,.206,-.739),frame(.149,.155,.23),
            frame(.195,.205,.59),frame(.13,.13,.967)};
        for(int band=0;band<3;band++)for(int i=0;i<4;i++){
            var a=rows[band];var b=rows[band+1];int next=(i+1)%4;
            Panel panel=band==1 ? Panel.NECK : band==2 ? Panel.BROW : i==2 ? Panel.SPINE : Panel.LOUVRE;
            out.add(plated(panel,i==0?dark:body,a[i],a[next],b[next],b[i]));
        }
        out.add(plated(Panel.RIM,dark,rows[3]));
        out.add(plated(Panel.RIM,dark,frame(-.195,.206,-.739)));
        out.add(plated(Panel.OPTIC,0xff6742,frame(.115,.115,.971)));
        out.add(plated(Panel.DRIVE,0xffb76d,frame(-.178,.131,-.743)));
    }
    private static List<Face> build(FlightEnemyKind kind) {
        var f=new ArrayList<Face>();int body=kind.primaryColour,dark=kind.secondaryColour;
        if(kind==FlightEnemyKind.ORB) {
            orb(f,body,dark);
        }else if(kind==FlightEnemyKind.ROCKET) {
            // Two bays flank a sensor strip. Keep 9..12 as the four articulated
            // fins, matching every existing saved rocket rig. The doors cover
            // actual recessed tips, their guides are bounded by the core cage.
            var rear=frame(.166,.156,-.70);
            var waist=frame(.21,.211,.22);
            var muzzle=frame(.19,.162,.691);
            for(int i=0;i<4;i++){
                int next=(i+1)&3;
                f.add(plated(i==2?Panel.SPINE:Panel.LOUVRE,i==0?dark:body,
                    rear[i],rear[next],waist[next],waist[i]));
            }
            for(int i=0;i<4;i++){
                int next=(i+1)&3;
                f.add(plated(i==2?Panel.BROW:Panel.MANEUVER,i==0?dark:body,
                    waist[i],waist[next],muzzle[next],muzzle[i]));
            }
            f.add(plated(Panel.RIM,dark,frame(-.166,.156,-.70)));
            for(int sign:new int[]{-1,1}){
                var lateral=twoSidedFace(body,false,v(sign*.18,0,-.55),v(sign*.75,0,-.4),
                    v(sign*.55,0,-.168),v(sign*.18,0,.10));
                var dorsal=twoSidedFace(body,false,v(0,sign*.18,-.55),v(0,sign*.70,-.40),
                    v(0,sign*.401,-.091),v(0,sign*.18,.10));
                f.add(new Face(lateral.vertices,lateral.normal,body,false,false,sign<0?Panel.LEFT:Panel.RIGHT));
                f.add(new Face(dorsal.vertices,dorsal.normal,body,false,false,Panel.TRAILING));
            }
            f.add(plated(Panel.RIM,0x4c3935,muzzle));
            f.add(plated(Panel.DRIVE,0xffc78e,frame(-.129,.122,-.701)));
            f.add(plated(Panel.OPTIC,0xff6350,frame(.024,.098,.7)));
            for(int sign:new int[]{-1,1}){
                double x=sign*.105;
                for(int row:new int[]{-1,1}){
                    double y=row*.065;
                    f.add(plated(Panel.RIM,0xf4debc,
                        v(x-.045,y-.045,.702),v(x+.045,y-.045,.702),
                        v(x+.045,y+.045,.702),v(x-.045,y+.045,.702)));
                }
                f.add(plated(sign<0?Panel.LEFT:Panel.RIGHT,0xcc8944,
                    v(x-.061,-.121,.716),v(x+.061,-.121,.716),
                    v(x+.061,.121,.716),v(x-.061,.121,.716)));
            }
        }else if(kind==FlightEnemyKind.JET) {
            jet(f,body,dark);
        }
        if(kind==FlightEnemyKind.TELEPORT_FLYER){
            // Prototype v0: an authored compact core and four phase vanes, not another species' mesh.
            var top=v(0,.34,0);var bottom=v(0,-.34,0);
            var ring=new Vertex[]{v(.34,0,0),v(0,0,.34),v(-.34,0,0),v(0,0,-.34)};
            for(int i=0;i<4;i++){f.add(face(i%2==0?body:dark,false,top,ring[(i+1)%4],ring[i]));f.add(face(dark,false,bottom,ring[i],ring[(i+1)%4]));}
            for(int sign:new int[]{-1,1}){
                f.add(face(0xcbbdff,true,v(sign*.42,-.12,0),v(sign*.70,-.12,0),v(sign*.70,.12,0),v(sign*.42,.12,0)));
                f.add(face(0xcbbdff,true,v(0,-.12,sign*.42),v(0,-.12,sign*.70),v(0,.12,sign*.70),v(0,.12,sign*.42)));
            }
        }
        if(f.isEmpty())throw new IllegalArgumentException("unknown flight hull: "+kind);
        return List.copyOf(f);
    }
}
