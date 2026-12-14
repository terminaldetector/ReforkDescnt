package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.DescentMod;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.JsonHelper;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.World;

import java.io.IOException;
import java.util.List;
import java.util.WeakHashMap;

/** A reusable survey tool. The existing world ledger is the only reservation and construction authority. */
public final class SubspaceCalibratorItem extends Item {
    private static final int HOLD = 60;
    private static final Identifier PROFILE = Identifier.of("drmd", "subspace/placement.json");
    private final WeakHashMap<ServerPlayerEntity, Survey> pending = new WeakHashMap<>();

    public SubspaceCalibratorItem(Settings settings) { super(settings.maxCount(1)); }

    /** Apertures face north/south. Center the long arena beside the pilot so all corners fit in four chunks. */
    private record Profile(int south, int dx, int dz) {
        static Profile read(ServerWorld world) {
            var source = world.getServer().getResourceManager().getResource(PROFILE);
            if (source.isEmpty()) return null;
            try (var reader = source.get().getReader()) {
                var data = JsonHelper.deserialize(reader);
                if (JsonHelper.getInt(data,"version") != 1 || !JsonHelper.getBoolean(data,"enabled")) return null;
                int south = JsonHelper.getInt(data,"entry_south");
                int dx = JsonHelper.getInt(data,"exit_east");
                int dz = JsonHelper.getInt(data,"exit_south");
                if (south < 4 || south > 10 || Math.abs((long)dx) < 24 || Math.abs((long)dx) > 40
                        || dz < -48 || dz > -5) return null;
                return new Profile(south,dx,dz);
            } catch (IOException | RuntimeException bad) {
                DescentMod.LOGGER.warn("Invalid subspace placement profile {}", PROFILE, bad);
                return null;
            }
        }
    }

    private static final class Survey {
        final Hand hand;
        final Vec3d origin;
        final Profile profile;
        final BlockPos entry, exit, preview;
        final SubspaceGate.Repair repair;
        final boolean returning;
        final int mirrorWall;
        int checked;
        Survey(ServerPlayerEntity p, Hand hand, Profile profile) {
            this.hand = hand;
            this.profile = profile;
            origin = p.getPos();
            entry = BlockPos.ofFloored(p.getEyePos()).south(profile.south);
            exit = entry.add(profile.dx, 0, profile.dz);
            preview=entry;
            repair=null;
            returning=false;
            mirrorWall=0;
        }

        Survey(ServerPlayerEntity p, Hand hand, BlockPos inside) {
            this.hand=hand;
            profile=null;
            origin=p.getPos();
            entry=exit=preview=inside;
            repair=null;
            returning=p.isSneaking();
            mirrorWall=returning?0:SubspaceMirrorSurvey.aimedWall(p,inside);
        }

        boolean navigating() { return repair==null && profile==null; }

        Survey(ServerPlayerEntity p,Hand hand,SubspaceGate.Repair repair) {
            this.hand=hand;
            this.repair=repair;
            this.profile=null;
            returning=false;
            mirrorWall=0;
            origin=p.getPos();
            entry=repair.entry();
            exit=repair.exit();
            preview=origin.squaredDistanceTo(Vec3d.ofCenter(entry))<=origin.squaredDistanceTo(Vec3d.ofCenter(exit))
                    ?entry:exit;
        }

        boolean active(ServerPlayerEntity p) {
            return allowed(p) && p.getActiveHand() == hand && p.squaredDistanceTo(origin) <= 9;
        }

        void preview(ServerPlayerEntity p) {
            var world = p.getServerWorld();
            for (int i=-2;i<2;i++) for (int side : new int[]{-1,1}) {
                for (int axis=0;axis<2;axis++) {
                    double x = preview.getX()+.5+(axis==0 ? side*2 : i*side);
                    double y = preview.getY()+.5+(axis==0 ? -i*side : side*2);
                    world.spawnParticles(p, ParticleTypes.END_ROD, false, x,y,preview.getZ()+.5,1,0,0,0,0);
                }
            }
        }
    }

    private static boolean allowed(ServerPlayerEntity p) {
        return p.getServerWorld().getRegistryKey().equals(World.OVERWORLD)
                && p.getServerWorld().getServer().isOnThread() && p.isAlive() && !p.isRemoved()
                && !p.isSpectator() && p.getAbilities().allowModifyWorld;
    }

    private static boolean editable(ServerPlayerEntity p, BlockPos at) {
        var w = p.getServerWorld();
        return w.canPlayerModifyAt(p,at) && p.canModifyAt(w,at);
    }

    private static boolean canPlaceShortcut(ServerPlayerEntity p,BlockPos origin) {
        int variant=SubspaceSystem.variant(p.getServerWorld(),origin);
        return editable(p,SubspaceSystem.anchor(origin,variant,false))
                && editable(p,SubspaceSystem.anchor(origin,variant,true));
    }

    private static Text label(String key,Object... args) {
        return Text.translatable("message.drmd.calibrator."+key,args);
    }

    @Override public void appendTooltip(ItemStack stack,TooltipContext context,List<Text> tooltip,TooltipType type) {
        tooltip.add(label("use"));
        tooltip.add(label("limits"));
        tooltip.add(label("repair_hint"));
        tooltip.add(label("navigation"));
        tooltip.add(label("mirror_hint"));
    }

    @Override public int getMaxUseTime(ItemStack stack, LivingEntity owner) { return HOLD; }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        var stack = user.getStackInHand(hand);
        if (world.isClient) {
            user.setCurrentHand(hand);
            return TypedActionResult.consume(stack);
        }
        if (!(user instanceof ServerPlayerEntity p) || !allowed(p) || p.getItemCooldownManager().isCoolingDown(this))
            return TypedActionResult.fail(stack);
        var w = p.getServerWorld();
        var damaged=SubspaceSystem.repairNearby(p);
        if (damaged!=null) {
            var repair=damaged.preview(w);
            if(repair==null)return reject(p,stack,label("repair_denied"));
            if(!editable(p,repair.entry()) || !editable(p,repair.exit()))return reject(p,stack,label("protected"));
            var survey=new Survey(p,hand,repair);
            pending.put(p,survey);
            p.sendMessage(label("repair_preview",repair.missing().toShortString()),false);
            survey.preview(p);
            p.setCurrentHand(hand);
            return TypedActionResult.consume(stack);
        }
        var inside = SubspaceSystem.insideOrigin(p);
        if (inside!=null && SubspaceSystem.sparse(w)) {
            pending.put(p,new Survey(p,hand,inside));
            p.setCurrentHand(hand);
            return TypedActionResult.consume(stack);
        }
        var status = SubspaceSystem.placementStatus(w);
        if (status != null) return reject(p,stack,status);
        if (w.getDifficulty()==Difficulty.PEACEFUL) return reject(p,stack,label("peaceful"));
        var profile = Profile.read(w);
        if (profile == null) return reject(p,stack,label("disabled"));
        var survey = new Survey(p,hand,profile);
        if (!SubspaceScene.loaded(w,survey.exit) || !SubspaceGate.ready(w,survey.entry,survey.exit))
            return reject(p,stack,label("blocked"));
        if (!editable(p,survey.entry) || !editable(p,survey.exit) || !canPlaceShortcut(p,survey.exit))
            return reject(p,stack,label("protected"));
        pending.put(p,survey);
        p.sendMessage(label("preview",survey.entry.toShortString(),survey.exit.toShortString()),false);
        survey.preview(p);
        p.setCurrentHand(hand);
        return TypedActionResult.consume(stack);
    }

    private TypedActionResult<ItemStack> reject(ServerPlayerEntity p, ItemStack stack, Text reason) {
        pending.remove(p);
        p.getItemCooldownManager().set(this,20);
        p.sendMessage(reason,true);
        return TypedActionResult.fail(stack);
    }

    @Override public void usageTick(World world, LivingEntity user, ItemStack stack, int left) {
        if (!(user instanceof ServerPlayerEntity p)) return;
        var s = pending.get(p);
        if (s == null) return;
        if (s.navigating()) {
            if (!allowed(p) || p.getActiveHand()!=s.hand || !s.entry.equals(SubspaceSystem.insideOrigin(p))) {
                pending.remove(p);
                p.clearActiveItem();
            } else if(s.mirrorWall!=0) {
                if(SubspaceMirrorSurvey.aimedWall(p,s.entry)!=s.mirrorWall) {
                    reject(p,stack,label("mirror_lost"));
                    p.clearActiveItem();
                    return;
                }
                s.checked++;
                if(left%10==0)p.sendMessage(label("mirror_scan",100*(HOLD-left)/HOLD),true);
            } else if (left%10==0) SubspaceNavigation.pulse(p,s.entry,s.returning);
            return;
        }
        if (!s.active(p)) {
            reject(p,stack,label("cancel"));
            p.clearActiveItem();
            return;
        }
        if(s.repair!=null){
            s.checked++;
        }else{
            // Bound the cost of checking every actual write. SubspaceSystem performs its own
            // loaded-volume sweep, including all air lanes, after the reservation succeeds.
            var cells = SubspaceLayout.cells();
            int until = Math.min(cells.size(), s.checked + Math.ceilDiv(cells.size(), HOLD-1));
            while (s.checked < until) {
                var cell = cells.get(s.checked++);
                if (!editable(p,s.exit.add(cell.x(),cell.y(),cell.z()))) {
                    reject(p,stack,label("protected"));
                    p.clearActiveItem();
                    return;
                }
            }
        }
        if (left % 10 == 0) {
            p.sendMessage(label("progress",100*(HOLD-left)/HOLD),true);
            s.preview(p);
        }
    }

    @Override public void onStoppedUsing(ItemStack stack, World world, LivingEntity user, int left) {
        if (user instanceof ServerPlayerEntity p) {
            var survey=pending.remove(p);
            if (survey==null)return;
            p.getItemCooldownManager().set(this,5);
            if (!survey.navigating()) p.sendMessage(label("cancel"),true);
        }
    }

    @Override public ItemStack finishUsing(ItemStack stack, World world, LivingEntity user) {
        if (!(user instanceof ServerPlayerEntity p)) return stack;
        var s = pending.remove(p);
        if (s == null) return stack;
        if (s.navigating()) {
            if (s.mirrorWall!=0) {
                if (!allowed(p) || s.checked<HOLD-1 || p.getActiveHand()!=s.hand || !stack.isOf(this)
                        || !p.getStackInHand(s.hand).isOf(this) || !SubspaceSystem.surveyWall(p,s.entry,s.mirrorWall))
                    reject(p,stack,label("mirror_lost"));
                else p.getItemCooldownManager().set(this,10);
            }
            return stack;
        }
        var w = p.getServerWorld();
        if(s.repair!=null){
            // The single-use survey has already been removed. Recheck both permissions and, on
            // the server, the same ledger, survivor, site clearance and proximity after the hold.
            if(!s.active(p) || s.checked<HOLD-1 || !stack.isOf(this) || !p.getStackInHand(s.hand).isOf(this)
                    || !editable(p,s.entry) || !editable(p,s.exit) || !SubspaceSystem.restoreGate(p,s.repair)){
                reject(p,stack,label("repair_denied"));
                return stack;
            }
            p.getItemCooldownManager().set(this,100);
            p.sendMessage(label("repair_done"),false);
            return stack;
        }
        if (!s.active(p) || s.checked != SubspaceLayout.cells().size()
                || !p.getStackInHand(s.hand).isOf(this) || !s.profile.equals(Profile.read(w))
                || w.getDifficulty()==Difficulty.PEACEFUL || !editable(p,s.entry) || !editable(p,s.exit)
                || !canPlaceShortcut(p,s.exit) || !SubspaceSystem.start(w,s.entry,s.exit)) {
            reject(p,stack,label("blocked"));
            return stack;
        }
        p.getItemCooldownManager().set(this,100);
        p.sendMessage(label("building",s.entry.toShortString()),false);
        return stack;
    }
}
