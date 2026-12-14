package com.terminaldetector.drmd.world.enclave;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** One service line on the selected south street. The caller reads both physical sockets
 * together, never interpreting a missing cube as a cut power supply. */
final class WorkshopLog {
    enum Bus { UNKNOWN, REMOTE, LOCAL, CUT }
    final EnclaveSupply stock = new EnclaveSupply();
    private final Set<UUID> commissioned = new HashSet<>();
    private Bus bus=Bus.UNKNOWN;
    private boolean powered;
    private long revision, observedAt;
    private NbtCompound unsupported;

    Bus bus() { return bus; }
    boolean powered() { return powered; }
    boolean operating() { return powered && (bus==Bus.REMOTE || bus==Bus.LOCAL); }
    boolean local() { return powered && bus==Bus.LOCAL; }
    long revision() { return revision; }

    boolean observe(Bus next,boolean feed,long tick) {
        if (unsupported!=null || next==Bus.UNKNOWN || revision==Long.MAX_VALUE
                || (next==bus && feed==powered)) return false;
        bus=next;
        powered=feed;
        observedAt=tick;
        revision++;
        return true;
    }

    // Reserve a single reputation change for this pilot even if the line is cut and rebuilt.
    boolean commission(UUID pilot) {
        return unsupported==null && local() && commissioned.size()<32768 && commissioned.add(pilot);
    }

    NbtCompound write() {
        if(unsupported!=null) return unsupported.copy();
        var tag=new NbtCompound();
        tag.putInt("version",1);
        tag.putString("bus",bus.name());
        tag.putBoolean("powered",powered);
        tag.putLong("observed",observedAt);
        tag.putLong("revision",revision);
        var receipts = new NbtCompound();
        for(var id:commissioned) receipts.putBoolean(id.toString(),true);
        tag.putInt("count",commissioned.size());
        tag.put("receipts",receipts);
        stock.write(tag);
        return tag;
    }

    static WorkshopLog read(NbtCompound tag) {
        var log=new WorkshopLog();
        try {
            if(tag.getInt("version")!=1 || !tag.contains("receipts",NbtElement.COMPOUND_TYPE)
                    || !tag.contains("count",NbtElement.INT_TYPE)) throw new IllegalArgumentException();
            log.bus=Bus.valueOf(tag.getString("bus"));
            log.powered=tag.getBoolean("powered");
            log.revision=tag.getLong("revision");
            log.observedAt=tag.getLong("observed");
            var receipts=tag.getCompound("receipts");
            if(receipts.getSize()>32768 || receipts.getSize()!=tag.getInt("count")
                    || log.revision<0 || (log.revision==0)!=(log.bus==Bus.UNKNOWN)) throw new IllegalArgumentException();
            for(String key:receipts.getKeys()){
                var id=UUID.fromString(key);
                if(!id.toString().equals(key) || !receipts.getBoolean(key)) throw new IllegalArgumentException();
                log.commissioned.add(id);
            }
            log.stock.read(tag);
            return log;
        } catch(IllegalArgumentException invalid) {
            // A future or truncated receipt list may not re-enable an already paid job.
            var frozen=new WorkshopLog();
            frozen.unsupported=tag.copy();
            return frozen;
        }
    }
}
