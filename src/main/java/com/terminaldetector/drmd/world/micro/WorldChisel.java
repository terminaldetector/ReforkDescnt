package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import com.terminaldetector.drmd.world.contraption.HullChisel;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.geometry.*;
import com.terminaldetector.drmd.world.level.WorldModeAuthority;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Quarter-cell hand edits. The network handler supplies the server's first unobstructed hit. */
public final class WorldChisel {
    private WorldChisel() {}

    private record Target(BlockState state, BlockState source, CarvedBlockEntity owner, boolean rigid) {
        long mask() { return owner == null ? MicroGrid.FULL : owner.mask(); }

        // A replacement may share the revision of the previous occupant. Include material,
        // ownership mode and surviving matter, not a packed world position (12-bit Y).
        long stamp() {
            long revision = owner == null ? 0 : owner.geometry().revision();
            long stateKey = ((long) Block.getRawIdFromState(source) << 2) | (rigid ? 2 : 0) | (owner != null ? 1 : 0);
            return (stateKey * 0x9e3779b97f4a7c15L ^ Long.rotateLeft(mask(),17)
                    ^ revision * 0xd6e8feb86659fd93L) & Long.MAX_VALUE;
        }
    }

    private static Target target(World world, BlockPos pos) {
        if (WorldModeAuthority.isVanilla(world) || world.isOutOfHeightLimit(pos)
                || !world.getWorldBorder().contains(pos)) return null;
        var state = WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        if (state == null || !state.getFluidState().isEmpty()) return null;
        CarvedBlockEntity owner = null;
        BlockState source = OrganicMaterials.materialSource(state);
        boolean rigid = state.getBlock() instanceof RigidTerrainBlock || CarvedBlock.constructionMaterial(state);
        if (state.getBlock() instanceof CarvedBlock) {
            if (!(world.getBlockEntity(pos) instanceof CarvedBlockEntity existing) || existing.isRemoved()
                    || existing.thermalReadOnly() || existing.thermal() != null || existing.mask() == 0) return null;
            owner = existing;
            source = existing.source();
            rigid = existing.authoredRigid();
        }
        // Only inert full materials with a known adapter. Never wrap containers, ores or mechanisms.
        if (!CarvedBlock.constructionMaterial(source) && OrganicMaterials.rigid(source) == null) return null;
        return new Target(state, source, owner, rigid);
    }

    public static long revision(World world, BlockPos pos) {
        var target = target(world,pos);
        return target == null ? -1 : target.stamp();
    }

    public static boolean toolMatches(PlayerEntity player, BlockPos pos) {
        var target = target(player.getWorld(),pos);
        return target != null && BodyBlockInteraction.precisionTool(player.getMainHandStack(),target.source());
    }

    public static boolean cut(ServerPlayerEntity player, BlockHitResult hit, Vec3d direction, long expected) {
        ServerWorld world = player.getServerWorld();
        var pos = hit.getBlockPos();
        if (!world.getServer().isOnThread() || hit.getType() != HitResult.Type.BLOCK || hit.isInsideBlock()
                || !PhysicsProfileState.expanded(world) || !WorldEditSafety.mayChange(world,pos,player)) return false;
        var target = target(world,pos);
        if (target == null || target.stamp() != expected
                || !BodyBlockInteraction.precisionTool(player.getMainHandStack(),target.source())
                || !player.isCreative() && !player.canHarvest(target.source())) return false;
        var p = hit.getPos().subtract(Vec3d.of(pos));
        var side = hit.getSide();
        var n = new Vec3(side.getOffsetX(),side.getOffsetY(),side.getOffsetZ());
        var ray = new Vec3(direction.x,direction.y,direction.z);
        // The dominant Minecraft axis of a sloping polygon can be orthogonal
        // to an incoming ray. A local polygon hit already passed its true
        // front-face test and identifies the exact surviving quarter.
        long bit = BoundedHybridShape.pickedCell(hit);
        if (!Double.isFinite(ray.lengthSquared()) || (bit==0 && !(n.dot(ray)<0))) return false;
        if (bit!=0) {
            if ((bit & target.mask())==0 || target.rigid()) return false;
        } else if (target.rigid()) {
            bit = HullChisel.select(new Vec3(p.x,p.y,p.z),n,ray,target.mask());
        } else {
            var data = target.owner() == null ? new HybridTerrain.Data(target.source(),MicroGrid.FULL,true)
                    : target.owner().getRenderData();
            var mesh = new HybridMesh(HybridTerrain.snapshot(world,pos,data));
            // Sample just inside the touched collider. The ray also resolves ties along a tangent.
            var sample = p.add(direction.normalize().multiply(1e-7)).add(-n.x()*1e-7,-n.y()*1e-7,-n.z()*1e-7);
            bit = HybridCellRaster.ownerAt(mesh,target.mask(),sample.x,sample.y,sample.z);
        }
        if (bit == 0) return false;
        if (target.owner() == null) {
            if (CarvedBlock.replace(world,pos,target.state(),~bit) == null) return false;
        } else if (target.mask() == bit) {
            if (!world.breakBlock(pos,false,player)) return false;
        } else {
            var owner = target.owner();
            var before = owner.geometry();
            if (!owner.submit(owner.address(),before,new EditRequest(before.nextOperation(),before.revision(),bit,0)))
                return false;
        }
        world.playSound(null,pos,target.source().getSoundGroup().getHitSound(), SoundCategory.BLOCKS,.45f,1.15f);
        return true;
    }
}
