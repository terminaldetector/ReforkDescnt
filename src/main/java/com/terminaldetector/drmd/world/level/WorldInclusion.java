package com.terminaldetector.drmd.world.level;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.structure.StructureTemplate.StructureBlockInfo;
import net.minecraft.util.Identifier;
import net.minecraft.village.TradeOffer;
import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;
import net.minecraft.block.BlockState;
import com.terminaldetector.drmd.world.level.WorldGenerationProfile.Preset;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.ServerWorldAccess;

import java.util.ArrayList;
import java.util.List;

/** Generation and acquisition boundaries only. No registry pruning or changes to
 * already saved chests, offers, entities or player-built templates. Unknown IDs pass. */
public final class WorldInclusion {
    private WorldInclusion() {}

    private enum Area { ANY, SURFACE, DEPTHS, ORBIT, MOON }

    /** Tag keys are stable. Contents come from the active registry at every lookup,
     * so /reload also works for optional provider IDs and entries added by other mods. */
    private record Rules(TagKey<Block> blocks,TagKey<Item> items,TagKey<EntityType<?>> mobs) {
        Rules(Identifier key) {
            this(TagKey.of(RegistryKeys.BLOCK,key),TagKey.of(RegistryKeys.ITEM,key),
                    TagKey.of(RegistryKeys.ENTITY_TYPE,key));
        }
    }

    private static Identifier key(String path) { return Identifier.of("drmd","inclusion/"+path); }
    private static final TagKey<Block> BENCH=TagKey.of(RegistryKeys.BLOCK,key("adapt/workbench"));
    private static final TagKey<Block> SMITH=TagKey.of(RegistryKeys.BLOCK,key("adapt/smithing_table"));
    private static final TagKey<Block> GRATE=TagKey.of(RegistryKeys.BLOCK,key("adapt/grate"));
    private static final TagKey<Block> WALL=TagKey.of(RegistryKeys.BLOCK,key("adapt/masonry"));

    private enum Decision { KEEP, SUPPRESS, ADAPT }

    /** Most specific scope wins. KEEP explicitly preserves the original function
     * including block entity data. An unlisted resource passes through ADAPT unchanged. */
    public static final class Policy {
        private final Policy parent;
        private final Rules keep, suppress;
        private Policy(Policy parent,String path) {
            this.parent=parent;
            keep=new Rules(key(path+"keep"));
            suppress=new Rules(key(path+"suppress"));
        }
        private Decision decision(BlockState block) {
            for (Policy p=this;p!=null;p=p.parent) {
                if (block.isIn(p.keep.blocks)) return Decision.KEEP;
                if (block.isIn(p.suppress.blocks)) return Decision.SUPPRESS;
            }
            return Decision.ADAPT;
        }
        private Decision decision(ItemStack stack) {
            if (stack.isEmpty()) return Decision.KEEP;
            for (Policy p=this;p!=null;p=p.parent) {
                if (stack.isIn(p.keep.items)) return Decision.KEEP;
                if (stack.isIn(p.suppress.items)) return Decision.SUPPRESS;
            }
            return Decision.ADAPT;
        }
        public boolean suppressed(EntityType<?> type) {
            for (Policy p=this;p!=null;p=p.parent) {
                if (type.isIn(p.keep.mobs)) return false;
                if (type.isIn(p.suppress.mobs)) return true;
            }
            return false;
        }
        public boolean suppressed(ItemStack stack) { return decision(stack)==Decision.SUPPRESS; }
        public ItemStack supply(ItemStack source) {
            return switch(decision(source)) {
                case SUPPRESS -> ItemStack.EMPTY;
                case KEEP -> source;
                case ADAPT -> ContainerSupplies.fromRoll(source);
            };
        }
    }

    private static final Policy[][] POLICIES=policies();
    private static Policy[][] policies() {
        var global=new Policy(null,"");
        var byPreset=new Policy[Preset.values().length][Area.values().length];
        for (var preset:Preset.values()) {
            if (preset.mode()!=WorldGenerationProfile.Mode.UNGRAVITY) continue;
            var row=byPreset[preset.ordinal()];
            String prefix=preset.key().getValue().getPath()+"/";
            row[0]=new Policy(global,prefix);
            for (var area:Area.values()) if (area!=Area.ANY)
                row[area.ordinal()]=new Policy(row[0],prefix+area.name().toLowerCase(java.util.Locale.ROOT)+"/");
        }
        return byPreset;
    }

    private static Area area(PlanetScale scale, BlockPos pos) {
        if (pos==null || scale==null) return Area.ANY;
        var m=scale.moonBounds();
        if (pos.getY()>=m.minY() && pos.getY()<m.maxY() && m.containsColumn(pos.getX(),pos.getZ())) return Area.MOON;
        double depth=scale.depth(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5);
        if (depth < -4096) return Area.ORBIT;
        return PlanetGeology.zone(scale,depth)==PlanetGeology.Zone.SURFACE ? Area.SURFACE : Area.DEPTHS;
    }

    /** Positionless recipes use only the preset. Client and server must agree
     * regardless of where the recipe book or a remote crafting screen is opened. */
    public static Policy policy(World world,BlockPos pos) {
        Preset preset=WorldGenerationProfile.presetOf(world);
        if (preset==null || preset.mode()!=WorldGenerationProfile.Mode.UNGRAVITY) return null;
        return POLICIES[preset.ordinal()][area(pos==null?null:PlanetScale.of(world),pos).ordinal()];
    }

    /** Copy lazily after processors have chosen the actual material. A substitute
     * must never inherit a spawner's or enchantment table's block-entity NBT. */
    public static List<StructureBlockInfo> adapt(ServerWorldAccess level,List<StructureBlockInfo> input) {
        if (!(level instanceof ChunkRegion)) return input;
        var world=level.toServerWorld();
        var preset=WorldGenerationProfile.presetOf(world);
        if (preset==null || preset.mode()!=WorldGenerationProfile.Mode.UNGRAVITY) return input;
        var rules=POLICIES[preset.ordinal()];
        var scale=PlanetScale.of(world);
        ArrayList<StructureBlockInfo> out=null;
        for (int i=0;i<input.size();i++) {
            var part=input.get(i);
            var source=part.state();
            Decision decision=rules[area(scale,part.pos()).ordinal()].decision(source);
            Block replacement=null;
            if (decision==Decision.ADAPT) {
                if (source.isIn(SMITH)) replacement=Blocks.SMITHING_TABLE;
                else if (source.isIn(BENCH)) replacement=Blocks.CRAFTING_TABLE;
                else if (source.isIn(GRATE)) replacement=Blocks.COPPER_GRATE;
                else if (source.isIn(WALL)) replacement=Blocks.POLISHED_DEEPSLATE;
            }
            if (replacement==null && decision!=Decision.SUPPRESS) {
                if (out!=null) out.add(part);
                continue;
            }
            if (out==null) {
                out=new ArrayList<>(input.size());
                out.addAll(input.subList(0,i));
            }
            if (replacement!=null) out.add(new StructureBlockInfo(part.pos(),replacement.getDefaultState(),null));
        }
        return out==null ? input : out;
    }

    public static TradeOffer newOffer(Policy rules,TradeOffer original) {
        if (rules==null || original==null) return original;
        var sold=original.getSellItem();
        if (rules.suppressed(original.getOriginalFirstBuyItem())
                || rules.suppressed(original.getDisplayedSecondBuyItem())) return null;
        var goods=rules.supply(sold);
        if (goods==sold) return original;
        if (goods.isEmpty() || goods.getCount()>goods.getMaxCount()) return null;
        var result=new TradeOffer(original.getFirstBuyItem(), original.getSecondBuyItem(), goods,
                original.getUses(), original.getMaxUses(), original.getMerchantExperience(),
                original.getPriceMultiplier(), original.getDemandBonus());
        result.setSpecialPrice(original.getSpecialPrice());
        return result;
    }
}
