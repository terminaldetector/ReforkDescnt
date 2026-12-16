package com.terminaldetector.drmd.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** The BCC handler is synthesized by Mixin, so there is no stable method name
 * to inject into at compile time. Narrow only the loop bound in its exact
 * 0.1.1 pattern after merge. Leave any other implementation completely alone. */
public final class CubicSnapshotPlugin implements IMixinConfigPlugin {
    private static final String COLUMN = "dev/fallingcloud/bettercubicchunks/chunk/CubicColumnState";

    @Override public void postApply(String name, ClassNode target, String mixin, IMixinInfo info) {
        if (!mixin.endsWith(".client.NativeCubicRenderSnapshotMixin")) return;
        for (MethodNode method : target.methods) {
            if (method.name.endsWith("bcc$noteMissingCubes") && narrow(method)) {
                java.util.logging.Logger.getLogger("drmd").info("BCC render snapshots use sparse cube status runs");
            }
        }
    }

    static boolean narrow(MethodNode method) {
        var code = new ArrayList<AbstractInsnNode>();
        for (AbstractInsnNode insn : method.instructions) if (insn.getOpcode() >= 0) code.add(insn);
        // for (i=0; i < state.sectionCount(); ++i) if (!state.hasData(i)) missing.set(i)
        for (int i = 4; i+11 < code.size(); i++) {
            if (!(code.get(i) instanceof MethodInsnNode bound) || !bound.owner.equals(COLUMN)
                    || !bound.name.equals("sectionCount") || !bound.desc.equals("()I")
                    || code.get(i+1).getOpcode() != Opcodes.IF_ICMPGE
                    || !(code.get(i-1) instanceof VarInsnNode state) || state.getOpcode()!=Opcodes.ALOAD
                    || !(code.get(i-2) instanceof VarInsnNode index) || index.getOpcode()!=Opcodes.ILOAD
                    || !variable(code.get(i-3), Opcodes.ISTORE,index.var) || code.get(i-4).getOpcode()!=Opcodes.ICONST_0
                    || !variable(code.get(i+2), Opcodes.ALOAD,state.var) || !variable(code.get(i+3), Opcodes.ILOAD,index.var)
                    || !(code.get(i+4) instanceof MethodInsnNode has) || !has.owner.equals(COLUMN)
                    || !has.name.equals("hasData") || !has.desc.equals("(I)Z") || code.get(i+5).getOpcode()!=Opcodes.IFNE
                    || !(code.get(i+6) instanceof VarInsnNode mask) || mask.getOpcode()!=Opcodes.ALOAD
                    || !variable(code.get(i+7), Opcodes.ILOAD,index.var)
                    || !(code.get(i+8) instanceof MethodInsnNode set) || !set.owner.equals("java/util/BitSet")
                    || !set.name.equals("set") || !set.desc.equals("(I)V")
                    || !(code.get(i+9) instanceof IincInsnNode increment) || increment.var!=index.var
                    || increment.incr!=1 || code.get(i+10).getOpcode()!=Opcodes.GOTO) continue;

            var hook = new InsnList();
            hook.add(new VarInsnNode(Opcodes.ALOAD,state.var));
            hook.add(new VarInsnNode(Opcodes.ALOAD,mask.var));
            hook.add(new VarInsnNode(Opcodes.ILOAD,index.var));
            hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                    "com/terminaldetector/drmd/world/compat/CubicMissingMask","loopBound",
                    "(ILjava/lang/Object;Ljava/util/BitSet;I)I",true));
            method.instructions.insert(bound,hook);
            method.maxStack = Math.max(method.maxStack, 5);
            return true;
        }
        return false;
    }
    private static boolean variable(AbstractInsnNode node,int op,int local) {
        return node instanceof VarInsnNode var && var.getOpcode()==op && var.var==local;
    }

    @Override public void onLoad(String pkg) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) { return true; }
    @Override public void acceptTargets(Set<String> targets, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
