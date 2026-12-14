package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.hyrender.core.RigidMaterial;
import net.minecraft.block.BlockState;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;

import java.util.WeakHashMap;

/** Cosmetic load shedding only. Cell edits, loot, and support updates never depend on this budget. */
final class FractureEffects {
    private FractureEffects() {}
    private static final WeakHashMap<ServerWorld, Budget> WORLDS=new WeakHashMap<>();

    static final class Budget {
        private long last=Long.MIN_VALUE;
        private int particles, packets, sounds;

        void begin(long tick) {
            if (tick==last) return;
            last=tick;
            particles=96;
            packets=16;
            sounds=6;
        }

        int claim(int requested) {
            if (requested<=0 || particles<=0 || packets<=0) return 0;
            int count=Math.min(requested,particles);
            particles-=count;
            packets--;
            return count;
        }

        boolean sound() {
            if (sounds==0) return false;
            sounds--;
            return true;
        }
    }

    static void destroyed(ServerWorld world, BlockPos pos, BlockState state) {
        var budget=WORLDS.computeIfAbsent(world,ignored->new Budget());
        budget.begin(world.getTime());
        var kind=CarvedBlock.materialProfile(state).fracture();
        int count=budget.claim(switch(kind) {
            case DENT -> 4;
            case CRUMBLE, SPLINTER -> 8;
            default -> 12;
        });
        if (count>0) {
            world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK,state),
                    pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,count,.28,.28,.28,.045);
            if (kind==RigidMaterial.Fracture.CRUMBLE || kind==RigidMaterial.Fracture.AGGREGATE
                    || kind==RigidMaterial.Fracture.STONE) {
                int dust=budget.claim(3);
                if (dust>0) world.spawnParticles(ParticleTypes.ASH,
                        pos.getX()+.5,pos.getY()+.55,pos.getZ()+.5,dust,.26,.26,.26,.014);
            }
        }
        if (budget.sound()) world.playSound(null,pos,state.getSoundGroup().getBreakSound(),
                SoundCategory.BLOCKS,.7f,.9f);
    }
}
