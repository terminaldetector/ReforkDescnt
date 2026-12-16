package com.terminaldetector.drmd.world.access;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.access.VolumetricWorldAccess.CubeState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import java.lang.reflect.Method;
import java.util.BitSet;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;

/** Loaded metadata queries only. A native API failure never falls back to a column or snapshot. */
public final class CubicAvailability {
    public enum Backend { STOCK, NATIVE_CUBIC, UNSUPPORTED }
    private static BooleanSupplier clientThread=()->false;
    private static boolean present;
    private static volatile boolean initialized;
    private static volatile boolean failed;
    private static Method isCubic,column,status,clientLoaded,serverCubic,nativeColumn;
    private static Class<?> dimension,skyExtension;
    private CubicAvailability() {}

    public static void bindClientThread(BooleanSupplier check){clientThread=check;}
    public static boolean onWorldThread(World world) {
        return world instanceof ServerWorld server ? server.getServer().isOnThread() : world.isClient && clientThread.getAsBoolean();
    }
    public static Backend backend(World world) {
        if(!initialized)initialize();
        if(!present)return Backend.STOCK;
        if(failed)return Backend.UNSUPPORTED;
        try{return (Boolean)isCubic.invoke(null,world)?Backend.NATIVE_CUBIC:Backend.STOCK;}
        catch(ReflectiveOperationException | LinkageError failure){fail(failure);return Backend.UNSUPPORTED;}
    }
    public static com.terminaldetector.drmd.world.compat.CubicSaveAccess saveAccess(ServerWorld world) {
        if (!onWorldThread(world) || backend(world) != Backend.NATIVE_CUBIC) return null;
        try {
            return serverCubic.invoke(world) instanceof com.terminaldetector.drmd.world.compat.CubicSaveAccess access
                    ? access : null;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException("Cannot access native cube completions during save", failure);
        }
    }
    public static boolean available(World world,D6ChunkPos cube) {
        return state(world,cube)==CubeState.FULL;
    }
    public static CubeState state(World world,D6ChunkPos cube) {
        return probe(world,cube,(status,chunk)->status);
    }
    /** For immediate owner-thread reads only. A parent column alone never proves cube residency. */
    public static WorldChunk fullColumnAt(World world,D6ChunkPos cube) {
        return probe(world,cube,(status,chunk)->status==CubeState.FULL?chunk:null);
    }

    /** Optional render optimization. BCC updates this bit set with materialize,
     * install and unload. Borrow it synchronously on the owner thread only.
     * Missing render metadata must never disable normal cube availability. */
    public static BitSet borrowClientSectionIndex(WorldChunk chunk) {
        var world=chunk.getWorld();
        if (!world.isClient || !onWorldThread(world) || backend(world)!=Backend.NATIVE_CUBIC
                || RenderIndex.method==null) return null;
        var sky=chunk.getChunkSkyLight();
        if (!skyExtension.isInstance(sky)) return null;
        try {
            var state=column.invoke(sky);
            if (state!=null && RenderIndex.method.invoke(state) instanceof BitSet set
                    && set.length()<=world.countVerticalSections()) return set;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            // The original section-array scan remains valid.
        }
        return null;
    }

    private static final class RenderIndex {
        static final Method method=find();
        private static Method find() {
            try {
                return Class.forName("dev.fallingcloud.bettercubicchunks.chunk.CubicColumnState")
                        .getMethod("materializedSections");
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }
    }

    // Return either metadata or the very column whose status we checked. Stateless projections
    // avoid allocating a result pair for every cube in the flight collision halo.
    private static <T> T probe(World world,D6ChunkPos cube,BiFunction<CubeState,WorldChunk,T> result) {
        if(!onWorldThread(world))return result.apply(CubeState.WRONG_THREAD,null);
        if(!withinHeight(world,cube))return result.apply(CubeState.OUTSIDE_HEIGHT,null);
        long x=(long)cube.x()*16,z=(long)cube.z()*16,y=(long)cube.y()*16;
        if(Math.abs(x)>29_999_984L || Math.abs(z)>29_999_984L)return result.apply(CubeState.UNREPRESENTABLE,null);
        BlockPos min=new BlockPos((int)x,(int)y,(int)z),max=min.add(15,15,15);
        // Includes the backend's actual BlockPos packing, rather than assuming twelve Y bits.
        if(!min.equals(BlockPos.fromLong(min.asLong())) || !max.equals(BlockPos.fromLong(max.asLong())))return result.apply(CubeState.UNREPRESENTABLE,null);
        Backend mode=backend(world);
        if(mode==Backend.UNSUPPORTED)return result.apply(CubeState.UNSUPPORTED_BACKEND,null);
        var full=loadedColumn(world,cube.x(),cube.z(),mode);
        return result.apply(residency(world,mode,full,min),full);
    }
    private static CubeState residency(World world,Backend mode,WorldChunk full,BlockPos min) {
        if(full==null)return failed?CubeState.UNSUPPORTED_BACKEND:CubeState.UNAVAILABLE;
        if(mode==Backend.STOCK)return CubeState.FULL;
        try {
            if(world.isClient) {
                if(clientLoaded==null)clientLoaded=Class.forName("dev.fallingcloud.bettercubicchunks.client.ClientCubes")
                    .getMethod("isCubeLoaded",World.class,BlockPos.class);
                return (Boolean)clientLoaded.invoke(null,world,min)?CubeState.FULL:CubeState.UNAVAILABLE;
            }
            var sky=full.getChunkSkyLight();
            if(!skyExtension.isInstance(sky))return CubeState.UNAVAILABLE;
            Object state=column.invoke(sky);
            return state!=null && "FULL".equals(String.valueOf(status.invoke(state,world.getSectionIndex(min.getY()))))
                ?CubeState.FULL:CubeState.UNAVAILABLE;
        }catch(ReflectiveOperationException | LinkageError failure){fail(failure);return CubeState.UNSUPPORTED_BACKEND;}
    }
    public static boolean withinHeight(World world,D6ChunkPos cube) {
        long min=(long)cube.y()*16;
        return min>=world.getBottomY() && min+15<world.getTopY();
    }
    /** Existing ready data only: vanilla getWorldChunk and native columnAt do not join futures. */
    public static WorldChunk loadedColumn(World world,int x,int z) {
        if(!onWorldThread(world))return null;
        return loadedColumn(world,x,z,backend(world));
    }
    private static WorldChunk loadedColumn(World world,int x,int z,Backend mode) {
        if(mode==Backend.UNSUPPORTED)return null;
        if(world instanceof ServerWorld server) {
            if(mode==Backend.STOCK)return server.getChunkManager().getWorldChunk(x,z);
            try {
                Object cubic=serverCubic.invoke(server);
                Object loaded=cubic==null?null:nativeColumn.invoke(cubic,x,z);
                return loaded instanceof WorldChunk full?full:null;
            }catch(ReflectiveOperationException | LinkageError failure){fail(failure);return null;}
        }
        var loaded=world.getChunkManager().getChunk(x,z,ChunkStatus.FULL,false);
        return loaded instanceof WorldChunk full?full:null;
    }
    private static synchronized void initialize() {
        if(initialized)return;
        present=PlatformLoader.getInstance().isModLoaded("bettercubicchunks");
        if(!present){initialized=true;return;}
        try {
            dimension=Class.forName("dev.fallingcloud.bettercubicchunks.core.CubicDimensions");
            isCubic=dimension.getMethod("isCubic",World.class);
            skyExtension=Class.forName("dev.fallingcloud.bettercubicchunks.chunk.ISkyLightSourcesExt");
            column=skyExtension.getMethod("bcc$columnState");
            status=Class.forName("dev.fallingcloud.bettercubicchunks.chunk.CubicColumnState").getMethod("status",int.class);
            serverCubic=Class.forName("dev.fallingcloud.bettercubicchunks.server.ICubicServerLevel").getMethod("bcc$cubic");
            nativeColumn=Class.forName("dev.fallingcloud.bettercubicchunks.server.CubicServerLevel").getMethod("columnAt",int.class,int.class);
        }catch(ReflectiveOperationException | LinkageError failure){fail(failure);}
        initialized=true; // Publish the completed API binding to both game threads.
    }
    private static void fail(Throwable cause) {
        if(!failed)DescentMod.LOGGER.error("[drmd world access] unsupported native cube API; native queries remain unavailable",cause);
        failed=true;
    }
}
