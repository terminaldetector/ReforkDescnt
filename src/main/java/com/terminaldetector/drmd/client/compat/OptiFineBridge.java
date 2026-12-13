package com.terminaldetector.drmd.client.compat;

import com.terminaldetector.drmd.DescentMod;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * OptiFine installs a transformation service, not a normal Forge mod container.
 * Resolve its public API once, only on the client. The shader choice can change at runtime.
 */
public final class OptiFineBridge {
    private OptiFineBridge() {}

    public enum Mode {
        ABSENT, STANDARD, FAST_RENDER, SHADERS, UNKNOWN;
        public boolean ownsSky() { return this==SHADERS || this==UNKNOWN; }
        public boolean ownsTargets() { return this==FAST_RENDER || ownsSky(); }
    }

    static final class Probe {
        private final MethodHandle shaders,fast,shadow;
        private boolean unavailable;
        private Mode last;

        private Probe(MethodHandle shaders,MethodHandle fast,MethodHandle shadow,boolean unavailable) {
            this.shaders=shaders;
            this.fast=fast;
            this.shadow=shadow;
            this.unavailable=unavailable;
        }

        static Probe resolve(ClassLoader loader,String configClass,String shaderClass) {
            Class<?> config;
            try {
                config=Class.forName(configClass,false,loader);
            } catch(ClassNotFoundException absent) {
                return new Probe(null,null,null,false);
            } catch(LinkageError|SecurityException error) {
                return unsupported(error);
            }
            try {
                var access=MethodHandles.publicLookup();
                var flag=MethodType.methodType(boolean.class);
                Class<?> state=Class.forName(shaderClass,false,loader);
                return new Probe(access.findStatic(config,"isShaders",flag),
                        access.findStatic(config,"isFastRender",flag),
                        access.findStaticGetter(state,"isShadowPass",boolean.class),false);
            } catch(ReflectiveOperationException|LinkageError|SecurityException error) {
                return unsupported(error);
            }
        }

        private static Probe unsupported(Throwable failure) {
            DescentMod.LOGGER.warn("OptiFine API unavailable, leaving render targets to OptiFine",failure);
            return new Probe(null,null,null,true);
        }

        private void failed(Throwable error) {
            if(error instanceof VirtualMachineError fatal) throw fatal;
            if(error instanceof ThreadDeath stop) throw stop;
            unavailable=true;
            DescentMod.LOGGER.warn("OptiFine state unavailable, leaving render targets to OptiFine",error);
        }

        Mode mode() {
            if(unavailable)return Mode.UNKNOWN;
            if(shaders==null)return Mode.ABSENT;
            try {
                Mode mode=(boolean)shaders.invokeExact()?Mode.SHADERS:
                        (boolean)fast.invokeExact()?Mode.FAST_RENDER:Mode.STANDARD;
                if(last!=mode) {
                    last=mode;
                    DescentMod.LOGGER.info("OptiFine presentation mode: {}",mode);
                }
                return mode;
            } catch(Throwable error) {
                failed(error);
                return Mode.UNKNOWN;
            }
        }

        boolean shadowPass() {
            if(shadow==null || unavailable)return false;
            try { return (boolean)shadow.invokeExact(); }
            catch(Throwable error) { failed(error); return false; }
        }
    }

    private static final Probe API=Probe.resolve(OptiFineBridge.class.getClassLoader(),
            "net.optifine.Config","net.optifine.shaders.Shaders");
    public static Mode mode(){return API.mode();}
    public static boolean shadowPass(){return API.shadowPass();}
}
