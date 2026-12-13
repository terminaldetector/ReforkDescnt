package com.terminaldetector.drmd.world.geometry;

import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.state.property.Properties;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.PillarBlock;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;

/** Shared ownership rules. No client model or optional mod classes are loaded by the server. */
public final class HybridOwnership {
    private HybridOwnership() {}

    // Create's virtual levels can contain perfectly ordinary vanilla logs and stone.
    // Their neighbours and transforms belong to the contraption, not the live terrain.
    private static final ClassValue<Boolean> CREATE = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            for (Class<?> c=type;c!=null;c=c.getSuperclass()) {
                if (createPackage(c.getName())) return true;
            }
            return false;
        }
    };

    static boolean createPackage(String name) {
        return name.startsWith("com.simibubi.create.") || name.startsWith("net.createmod.ponder.");
    }

    public static boolean virtualAssembly(BlockView view) {
        return view!=null && CREATE.get(view.getClass());
    }

    /** Avoid asking a neighbouring machine for a context-dependent shape on the bake worker. */
    public static boolean dynamic(BlockState state) {
        return state.hasBlockEntity() || state.getBlock().hasDynamicBounds();
    }

    static boolean treeType(Class<?> type) {
        return (PillarBlock.class.isAssignableFrom(type) || LeavesBlock.class.isAssignableFrom(type))
                && !BlockEntityProvider.class.isAssignableFrom(type);
    }

    static boolean ordinaryTree(String namespace, Class<?> type) {
        return !"create".equals(namespace) && treeType(type) && !CREATE.get(type);
    }

    /** Runs before tags are bound at model bake and again for live, tagged material.
     * A wood ingredient tag alone does not make a shaft, saw or copycat a trunk. */
    static boolean treeCandidate(BlockState state) {
        Block block=state.getBlock();
        if (!treeType(block.getClass()) || dynamic(state)
                || state.contains(Properties.POWERED) || state.contains(Properties.TRIGGERED)
                || state.contains(Properties.OPEN)) return false;
        var entry=block.getRegistryEntry();
        if (!entry.hasKeyAndValue() || !ordinaryTree(entry.registryKey().getValue().getNamespace(),block.getClass()))
            return false;
        return state.getRenderType()==BlockRenderType.MODEL
                && state.isFullCube(EmptyBlockView.INSTANCE,BlockPos.ORIGIN);
    }
}
