package net.zerexa.nations;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** 数据存储: 单文件 data.yml, 内存为准, 变更后异步落盘。 */
public final class NationsStore {
    private final ZerexaNations plugin;
    private final File file;
    public final Map<String, Model.Nation> nations = new ConcurrentHashMap<>();
    public final List<Model.Application> citizenshipApps = new CopyOnWriteArrayList<>();
    public final List<Model.Application> visaApps = new CopyOnWriteArrayList<>();
    public final List<Model.Visa> visas = new CopyOnWriteArrayList<>();
    public final Map<UUID, Model.PassportRecord> passports = new ConcurrentHashMap<>();
    public final Map<UUID, List<Model.Stamp>> stamps = new ConcurrentHashMap<>();
    public final Map<String, Model.BorderZone> zones = new ConcurrentHashMap<>();
    // v2 外交
    public final Map<String, Model.Relation> relations = new ConcurrentHashMap<>();
    public final List<Model.Treaty> treaties = new CopyOnWriteArrayList<>();
    public final List<Model.DiplomaticMessage> dipMessages = new CopyOnWriteArrayList<>();
    public final List<Model.WantedEntry> wanted = new CopyOnWriteArrayList<>();
    public final Map<String, Model.Election> elections = new ConcurrentHashMap<>();

    public Model.Relation relation(String a, String b) {
        return relations.computeIfAbsent(Model.Relation.key(a, b), k -> {
            Model.Relation r = new Model.Relation();
            String[] parts = k.split("\\|"); r.a = parts[0]; r.b = parts[1];
            return r;
        });
    }

    public boolean hasActiveTreaty(String a, String b, Model.TreatyType type) {
        for (Model.Treaty tr : treaties)
            if (tr.active() && tr.type == type
                    && ((tr.from.equals(a) && tr.to.equals(b)) || (tr.from.equals(b) && tr.to.equals(a))))
                return true;
        return false;
    }

    public NationsStore(ZerexaNations plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    public Model.Nation nationOf(UUID player) {
        for (Model.Nation n : nations.values()) if (n.members.containsKey(player)) return n;
        return null;
    }

    public List<Model.Nation> nationsOf(UUID player) {
        List<Model.Nation> out = new ArrayList<>();
        for (Model.Nation n : nations.values()) if (n.members.containsKey(player)) out.add(n);
        return out;
    }

    public synchronized void load() {
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection ns = y.getConfigurationSection("nations");
        if (ns != null) for (String code : ns.getKeys(false)) {
            ConfigurationSection s = ns.getConfigurationSection(code);
            if (s == null) continue;
            Model.Nation n = new Model.Nation();
            n.code = code; n.name = s.getString("name", code);
            n.leader = UUID.fromString(s.getString("leader"));
            n.color = s.getString("color", "gold");
            n.created = s.getLong("created"); n.treasury = s.getDouble("treasury");
            n.capital = s.getString("capital");
            n.aiControlled = s.getBoolean("ai-controlled", false);
            n.personality = s.getString("personality", "peaceful");
            n.immigrationPolicy = s.getString("immigration-policy", "VISA");
            n.taxRate = s.getDouble("tax-rate", 0);
            n.reputation = s.getDouble("reputation", 50);
            n.contraband.addAll(s.getStringList("contraband"));
            ConfigurationSection ms = s.getConfigurationSection("members");
            if (ms != null) for (String u : ms.getKeys(false)) {
                ConfigurationSection m = ms.getConfigurationSection(u);
                if (m == null) continue;
                UUID uuid = UUID.fromString(u);
                n.members.put(uuid, new Model.Member(uuid, m.getString("name", "?"),
                        Model.Role.valueOf(m.getString("role", "CITIZEN")), m.getLong("joined")));
            }
            nations.put(code, n);
        }
        for (Map<?, ?> m : y.getMapList("citizenship-apps")) citizenshipApps.add(appFrom(m, false));
        for (Map<?, ?> m : y.getMapList("visa-apps")) visaApps.add(appFrom(m, true));
        for (Map<?, ?> m : y.getMapList("visas")) {
            Model.Visa v = new Model.Visa();
            v.id = str(m, "id"); v.player = UUID.fromString(str(m, "player"));
            v.playerName = str(m, "player-name"); v.nation = str(m, "nation");
            v.type = Model.VisaType.valueOf(str(m, "type"));
            v.issued = lng(m, "issued"); v.expiry = lng(m, "expiry");
            v.entries = (int) lng(m, "entries");
            visas.add(v);
        }
        ConfigurationSection ps = y.getConfigurationSection("passports");
        if (ps != null) for (String u : ps.getKeys(false)) {
            ConfigurationSection s = ps.getConfigurationSection(u);
            if (s == null) continue;
            Model.PassportRecord p = new Model.PassportRecord();
            p.holder = UUID.fromString(u); p.id = s.getString("id");
            p.holderName = s.getString("holder-name"); p.nation = s.getString("nation");
            p.issued = s.getLong("issued"); p.expiry = s.getLong("expiry");
            passports.put(p.holder, p);
        }
        ConfigurationSection ss = y.getConfigurationSection("stamps");
        if (ss != null) for (String u : ss.getKeys(false)) {
            List<Model.Stamp> list = new CopyOnWriteArrayList<>();
            for (Map<?, ?> m : ss.getMapList(u))
                list.add(new Model.Stamp(str(m, "nation"), lng(m, "time"), str(m, "kind"), str(m, "zone")));
            stamps.put(UUID.fromString(u), list);
        }
        ConfigurationSection zs = y.getConfigurationSection("border-zones");
        if (zs != null) for (String name : zs.getKeys(false)) {
            ConfigurationSection s = zs.getConfigurationSection(name);
            if (s == null) continue;
            Model.BorderZone z = new Model.BorderZone();
            z.name = name; z.nation = s.getString("nation"); z.world = s.getString("world");
            z.minX = s.getInt("min-x"); z.minY = s.getInt("min-y"); z.minZ = s.getInt("min-z");
            z.maxX = s.getInt("max-x"); z.maxY = s.getInt("max-y"); z.maxZ = s.getInt("max-z");
            z.mode = s.getString("mode", "ENTRY");
            zones.put(name.toLowerCase(Locale.ROOT), z);
        }
        ConfigurationSection rs = y.getConfigurationSection("relations");
        if (rs != null) for (String key : rs.getKeys(false)) {
            ConfigurationSection s = rs.getConfigurationSection(key);
            if (s == null) continue;
            Model.Relation r = new Model.Relation();
            String[] parts = key.split("\\|");
            if (parts.length != 2) continue;
            r.a = parts[0]; r.b = parts[1];
            r.score = s.getDouble("score"); r.since = s.getLong("since");
            try { r.state = Model.RelationState.valueOf(s.getString("state", "NEUTRAL")); }
            catch (Exception ignored) { r.state = Model.RelationState.NEUTRAL; }
            r.warKillsA = s.getInt("war-kills-a"); r.warKillsB = s.getInt("war-kills-b");
            relations.put(key, r);
        }
        for (Map<?, ?> m : y.getMapList("treaties")) {
            Model.Treaty tr = new Model.Treaty();
            tr.id = str(m, "id"); tr.from = str(m, "from"); tr.to = str(m, "to");
            tr.type = Model.TreatyType.valueOf(str(m, "type"));
            tr.status = str(m, "status"); tr.proposed = lng(m, "proposed");
            tr.expiry = lng(m, "expiry"); tr.message = str(m, "message");
            treaties.add(tr);
        }
        for (Map<?, ?> m : y.getMapList("diplomatic-messages")) {
            Model.DiplomaticMessage d = new Model.DiplomaticMessage();
            d.id = str(m, "id"); d.from = str(m, "from"); d.to = str(m, "to");
            d.text = str(m, "text"); d.time = lng(m, "time");
            d.read = Boolean.parseBoolean(str(m, "read"));
            dipMessages.add(d);
        }
        for (Map<?, ?> m : y.getMapList("wanted")) {
            Model.WantedEntry w = new Model.WantedEntry();
            w.player = UUID.fromString(str(m, "player")); w.playerName = str(m, "player-name");
            w.nation = str(m, "nation"); w.reason = str(m, "reason"); w.expiry = lng(m, "expiry");
            wanted.add(w);
        }
        ConfigurationSection es = y.getConfigurationSection("elections");
        if (es != null) for (String code : es.getKeys(false)) {
            ConfigurationSection s = es.getConfigurationSection(code);
            if (s == null) continue;
            Model.Election e = new Model.Election();
            e.nation = code; e.started = s.getLong("started"); e.ends = s.getLong("ends");
            ConfigurationSection cs = s.getConfigurationSection("candidates");
            if (cs != null) for (String u : cs.getKeys(false))
                e.candidates.put(UUID.fromString(u), cs.getString(u));
            ConfigurationSection vs = s.getConfigurationSection("votes");
            if (vs != null) for (String u : vs.getKeys(false))
                e.votes.put(UUID.fromString(u), UUID.fromString(vs.getString(u)));
            elections.put(code, e);
        }
    }

    private static Model.Application appFrom(Map<?, ?> m, boolean visa) {
        Model.Application a = new Model.Application();
        a.player = UUID.fromString(str(m, "player")); a.playerName = str(m, "player-name");
        a.nation = str(m, "nation"); a.time = lng(m, "time");
        if (visa) { a.visaType = Model.VisaType.valueOf(str(m, "type")); a.days = (int) lng(m, "days"); }
        return a;
    }
    private static String str(Map<?, ?> m, String k) { Object v = m.get(k); return v == null ? "" : v.toString(); }
    private static long lng(Map<?, ?> m, String k) { Object v = m.get(k); return v instanceof Number n ? n.longValue() : 0; }

    /** 异步保存 (Folia async scheduler)。 */
    public void saveAsync() {
        plugin.getServer().getAsyncScheduler().runNow(plugin, t -> saveSync());
    }

    public synchronized void saveSync() {
        YamlConfiguration y = new YamlConfiguration();
        for (Model.Nation n : nations.values()) {
            String base = "nations." + n.code;
            y.set(base + ".name", n.name);
            y.set(base + ".leader", n.leader.toString());
            y.set(base + ".color", n.color);
            y.set(base + ".created", n.created);
            y.set(base + ".treasury", n.treasury);
            y.set(base + ".capital", n.capital);
            y.set(base + ".ai-controlled", n.aiControlled);
            y.set(base + ".personality", n.personality);
            y.set(base + ".immigration-policy", n.immigrationPolicy);
            y.set(base + ".tax-rate", n.taxRate);
            y.set(base + ".reputation", n.reputation);
            y.set(base + ".contraband", new ArrayList<>(n.contraband));
            for (Model.Member m : n.members.values()) {
                String mb = base + ".members." + m.uuid;
                y.set(mb + ".name", m.name);
                y.set(mb + ".role", m.role.name());
                y.set(mb + ".joined", m.joined);
            }
        }
        y.set("citizenship-apps", citizenshipApps.stream().map(a -> appMap(a, false)).toList());
        y.set("visa-apps", visaApps.stream().map(a -> appMap(a, true)).toList());
        y.set("visas", visas.stream().map(v -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", v.id); m.put("player", v.player.toString()); m.put("player-name", v.playerName);
            m.put("nation", v.nation); m.put("type", v.type.name());
            m.put("issued", v.issued); m.put("expiry", v.expiry); m.put("entries", v.entries);
            return m;
        }).toList());
        for (Model.PassportRecord p : passports.values()) {
            String base = "passports." + p.holder;
            y.set(base + ".id", p.id); y.set(base + ".holder-name", p.holderName);
            y.set(base + ".nation", p.nation); y.set(base + ".issued", p.issued);
            y.set(base + ".expiry", p.expiry);
        }
        for (var e : stamps.entrySet()) {
            y.set("stamps." + e.getKey(), e.getValue().stream().map(s -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("nation", s.nation); m.put("time", s.time); m.put("kind", s.kind); m.put("zone", s.zone);
                return m;
            }).toList());
        }
        for (Model.BorderZone z : zones.values()) {
            String base = "border-zones." + z.name;
            y.set(base + ".nation", z.nation); y.set(base + ".world", z.world);
            y.set(base + ".min-x", z.minX); y.set(base + ".min-y", z.minY); y.set(base + ".min-z", z.minZ);
            y.set(base + ".max-x", z.maxX); y.set(base + ".max-y", z.maxY); y.set(base + ".max-z", z.maxZ);
            y.set(base + ".mode", z.mode);
        }
        for (Model.Relation r : relations.values()) {
            String base = "relations." + Model.Relation.key(r.a, r.b);
            y.set(base + ".score", r.score);
            y.set(base + ".state", r.state.name());
            y.set(base + ".since", r.since);
            y.set(base + ".war-kills-a", r.warKillsA);
            y.set(base + ".war-kills-b", r.warKillsB);
        }
        y.set("treaties", treaties.stream().map(tr -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", tr.id); m.put("from", tr.from); m.put("to", tr.to);
            m.put("type", tr.type.name()); m.put("status", tr.status);
            m.put("proposed", tr.proposed); m.put("expiry", tr.expiry); m.put("message", tr.message);
            return m;
        }).toList());
        y.set("diplomatic-messages", dipMessages.stream().map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.id); m.put("from", d.from); m.put("to", d.to);
            m.put("text", d.text); m.put("time", d.time); m.put("read", d.read);
            return m;
        }).toList());
        y.set("wanted", wanted.stream().map(w -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("player", w.player.toString()); m.put("player-name", w.playerName);
            m.put("nation", w.nation); m.put("reason", w.reason); m.put("expiry", w.expiry);
            return m;
        }).toList());
        for (Model.Election e : elections.values()) {
            String base = "elections." + e.nation;
            y.set(base + ".started", e.started);
            y.set(base + ".ends", e.ends);
            e.candidates.forEach((u, name) -> y.set(base + ".candidates." + u, name));
            e.votes.forEach((voter, cand) -> y.set(base + ".votes." + voter, cand.toString()));
        }
        try {
            file.getParentFile().mkdirs();
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("保存 data.yml 失败: " + e.getMessage());
        }
    }

    private static Map<String, Object> appMap(Model.Application a, boolean visa) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("player", a.player.toString()); m.put("player-name", a.playerName);
        m.put("nation", a.nation); m.put("time", a.time);
        if (visa) { m.put("type", a.visaType.name()); m.put("days", a.days); }
        return m;
    }
}
