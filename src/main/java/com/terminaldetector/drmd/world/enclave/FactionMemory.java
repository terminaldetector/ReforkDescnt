package com.terminaldetector.drmd.world.enclave;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateManager;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Remembers player actions toward castes — engineers help suits; cult opens relics
 * if control systems stay intact.
 */
public class FactionMemory extends PersistentState {
	public static final String ID = "drmd_faction_memory";

	/** player → (origin id → reputation) */
	private final Map<UUID, Map<String, Integer>> rep = new HashMap<>();
	/** cult flag: player destroyed control systems */
	private final Map<UUID, Boolean> brokeControl = new HashMap<>();
	/** The claim receipt and its reputation effect live in this same PersistentState. */
	// Only the latest account per route. Destruction of a messenger cannot erase a player's knowledge.
	private final Map<UUID, EnumMap<EnclaveReport.Topic,EnclaveReport>> reports = new HashMap<>();
	final OrbitalSurvey survey = new OrbitalSurvey();
    final EnclaveArchive archive = new EnclaveArchive();
    WorkshopLog workshop = new WorkshopLog();
	private final EnclaveSupply supply = new EnclaveSupply();
    private int settlers;
    boolean arrived(int index){return (settlers & (1<<index))!=0;}
    void recordArrival(int index){
        settlers|=1<<index;
        markDirty();
    }

	private EnclaveMissionLedger missions = new EnclaveMissionLedger();

	public static FactionMemory get(ServerWorld overworld) {
		PersistentStateManager mgr = overworld.getPersistentStateManager();
		return mgr.getOrCreate(new Type<>(FactionMemory::new, FactionMemory::fromNbt, null), ID);
	}

	public static FactionMemory of(ServerWorld any) {
		ServerWorld ow = any.getServer().getOverworld();
		return get(ow);
	}

	public FactionMemory() {}

	public static FactionMemory fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
		FactionMemory s = new FactionMemory();
		NbtCompound players = nbt.getCompound("players");
		for (String key : players.getKeys()) {
			try {
				UUID id = UUID.fromString(key);
				NbtCompound p = players.getCompound(key);
				Map<String, Integer> map = new HashMap<>();
				NbtCompound r = p.getCompound("rep");
				for (String origin : r.getKeys()) {
					map.put(origin, r.getInt(origin));
				}
				s.rep.put(id, map);
				if (p.contains("broke")) s.brokeControl.put(id, p.getBoolean("broke"));
			} catch (IllegalArgumentException ignored) {
			}
		}
		var reports=nbt.getCompound("reports");
		for(String key:reports.getKeys()){
			UUID id;
			try { id=UUID.fromString(key); } catch(IllegalArgumentException invalid){ continue; }
			var topics=reports.getCompound(key);
			for(var topic:EnclaveReport.Topic.values()) if(topics.contains(topic.name())){
				try {
					var note=EnclaveReport.read(topic,topics.getCompound(topic.name()));
					s.notes(id).put(topic,note);
				} catch(IllegalArgumentException invalid){ /* isolate a malformed note from mission state */ }
			}
		}
		if(nbt.contains("workshop"))s.workshop=WorkshopLog.read(nbt.getCompound("workshop"));
        s.archive.read(nbt.getCompound("archive"));
        s.supply.read(nbt);
        s.settlers=nbt.getInt("districtResidents");
		s.survey.read(nbt);
		s.missions = EnclaveMissionLedger.read(nbt.get("missions"));
		return s;
	}

	@Override
	public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
		NbtCompound players = new NbtCompound();
		for (Map.Entry<UUID, Map<String, Integer>> e : rep.entrySet()) {
			NbtCompound p = new NbtCompound();
			NbtCompound r = new NbtCompound();
			for (Map.Entry<String, Integer> re : e.getValue().entrySet()) {
				r.putInt(re.getKey(), re.getValue());
			}
			p.put("rep", r);
			if (brokeControl.getOrDefault(e.getKey(), false)) {
				p.putBoolean("broke", true);
			}
			players.put(e.getKey().toString(), p);
		}
		for (Map.Entry<UUID, Boolean> e : brokeControl.entrySet()) {
			if (!e.getValue() || players.contains(e.getKey().toString())) continue;
			NbtCompound p = new NbtCompound();
			p.putBoolean("broke", true);
			players.put(e.getKey().toString(), p);
		}
		nbt.put("players", players);
		if(!reports.isEmpty()){
			var accounts=new NbtCompound();
			reports.forEach((owner,notes)->{
				var topics=new NbtCompound();
				notes.forEach((topic,report)->topics.put(topic.name(),report.write()));
				accounts.put(owner.toString(),topics);
			});
			nbt.put("reports",accounts);
		} else nbt.remove("reports");
		nbt.put("workshop",workshop.write());
        nbt.put("archive",archive.write());
        supply.write(nbt);
        if(settlers!=0)nbt.putInt("districtResidents",settlers);
		survey.write(nbt);
		var missionTag = missions.write();
		if (missionTag == null) nbt.remove("missions"); else nbt.put("missions", missionTag);
		return nbt;
	}

	private EnumMap<EnclaveReport.Topic,EnclaveReport> notes(UUID owner) {
		return reports.computeIfAbsent(owner,k->new EnumMap<>(EnclaveReport.Topic.class));
	}
	EnclaveReport report(UUID owner,EnclaveReport.Topic topic) {
		var notes=reports.get(owner);
		return notes==null ? null : notes.get(topic);
	}
	boolean recordReport(UUID owner,EnclaveReport news) {
		var old = report(owner,news.topic());
		if(news.topic() == EnclaveReport.Topic.ORBITAL) {
		    if(news.inspected() || old != null && (!old.inspected() || old.eventId() >= news.eventId()))return false;
		} else if(news.sameSourceAndNews(old))return false;
		notes(owner).put(news.topic(),news);
		markDirty();
		return true;
	}

    // Completion and reputation share a single save and cannot be replayed by another herald.
    boolean completeSurvey(UUID owner) {
        var active=report(owner, EnclaveReport.Topic.ORBITAL);
        if(active==null || active.inspected() || !survey.observed(owner,active.eventId()))return false;
        notes(owner).put(EnclaveReport.Topic.ORBITAL,active.complete());
        addRep(owner,active.origin(),1);
        return true;
    }

    boolean briefStation(UUID owner, com.terminaldetector.drmd.world.orbit.StationSignal signal, long now) {
        var note = report(owner, EnclaveReport.Topic.ORBITAL);
        if (note == null) return false;
        var update = note.briefing(signal, now);
        if (update == note) return false;
        notes(owner).put(note.topic(),update);
        markDirty();
        return true;
    }

    private EnclaveSupply supply(EnclaveSite site) {
        return site.isWorkshop() ? workshop.stock : supply;
    }

    int stock(EnclaveSite site) { return supply(site).stock(site); }

	boolean exchangeKit(EnclaveSite site, UUID owner, int tick, boolean restock) {
		if (!supply(site).exchange(site, owner, tick, restock)) return false;
		markDirty();
		return true;
	}

	EnclaveMissionLedger missions() { return missions; }

	/** Call after a persistent ledger transition; transient contact edges do not dirty the save. */
	void missionChanged(long previousVersion) {
		if (missions.mutationVersion() != previousVersion) markDirty();
	}

	/** Server-thread adapter validates the live owner, herald and context before this atomic mutation. */
	boolean claimMission(UUID owner, UUID siteId, EnclaveMissionLedger.Context actual, String definitionHash) {
		var site = missions.site(siteId).orElse(null);
		if (site == null || !EnclaveOrigin.MINERS.id.equals(site.origin())) return false;
		if (!missions.claim(owner, siteId, actual, definitionHash)) return false;
		// No callback, packet, inventory transaction or save boundary between these mutations.
		addRep(owner, EnclaveOrigin.MINERS, 3);
		return true;
	}

	public int getRep(UUID player, EnclaveOrigin origin) {
		Map<String, Integer> m = rep.get(player);
		if (m == null) return 0;
		return m.getOrDefault(origin.id, 0);
	}

	public void addRep(UUID player, EnclaveOrigin origin, int delta) {
		Map<String, Integer> m = rep.computeIfAbsent(player, u -> new HashMap<>());
		m.put(origin.id, (int) Math.max(-100L, Math.min(100L, (long) m.getOrDefault(origin.id, 0) + delta)));
		markDirty();
	}

	public void markBrokeControl(UUID player) {
		brokeControl.put(player, true);
		addRep(player, EnclaveOrigin.CULTISTS, -25);
		markDirty();
	}

	public boolean brokeControl(UUID player) {
		return brokeControl.getOrDefault(player, false);
	}

	/** Cult opens ancient objects only if systems were not wrecked and rep is positive. */
	public boolean cultGrantsRelics(ServerPlayerEntity player) {
		return !brokeControl(player.getUuid()) && getRep(player.getUuid(), EnclaveOrigin.CULTISTS) >= 10;
	}

	/** Engineers help modernize the suit at modest positive rep. */
	public boolean engineersHelpSuit(ServerPlayerEntity player) {
		return getRep(player.getUuid(), EnclaveOrigin.ENGINEERS) >= 5;
	}
}
