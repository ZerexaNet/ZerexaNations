package net.zerexa.nations;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Model {
    private Model() {}

    public enum Role { LEADER, OFFICER, CITIZEN }

    public enum VisaType {
        TOURIST("旅游"), WORK("工作"), STUDENT("留学"), RESIDENCE("居留"), DIPLOMATIC("外交");
        public final String zh;
        VisaType(String zh) { this.zh = zh; }
        public static VisaType parse(String s) {
            for (VisaType t : values()) if (t.name().equalsIgnoreCase(s) || t.zh.equals(s)) return t;
            return null;
        }
    }

    public static final class Member {
        public UUID uuid; public String name; public Role role; public long joined;
        public Member(UUID uuid, String name, Role role, long joined) {
            this.uuid = uuid; this.name = name; this.role = role; this.joined = joined;
        }
    }

    public static final class Nation {
        public String code; public String name; public UUID leader; public String color = "gold";
        public long created; public double treasury; public String capital; // world,x,y,z,yaw,pitch
        // v2 外交与治理
        public boolean aiControlled = false;
        public String personality = "peaceful"; // peaceful/trade/expansionist/isolationist (AI国家)
        public String immigrationPolicy = "VISA"; // OPEN/VISA/CLOSED
        public double taxRate = 0; // 票价等收入入国库比例 0..1
        public double reputation = 50; // 0..100, 条约履约/毁约等增减
        public final List<String> contraband = new ArrayList<>(); // 海关违禁品 Material 名
        public final Map<UUID, Member> members = new LinkedHashMap<>();
        public boolean isOfficer(UUID u) {
            Member m = members.get(u);
            return m != null && (m.role == Role.LEADER || m.role == Role.OFFICER);
        }
        public Location capitalLocation() {
            if (capital == null) return null;
            try {
                String[] p = capital.split(",");
                World w = Bukkit.getWorld(p[0]);
                if (w == null) return null;
                return new Location(w, Double.parseDouble(p[1]), Double.parseDouble(p[2]),
                        Double.parseDouble(p[3]), Float.parseFloat(p[4]), Float.parseFloat(p[5]));
            } catch (Exception e) { return null; }
        }
    }

    public static final class Visa {
        public String id; public UUID player; public String playerName; public String nation;
        public VisaType type; public long issued; public long expiry; public int entries; // -1 多次, >0 剩余次数
        public boolean valid() { return System.currentTimeMillis() < expiry && entries != 0; }
    }

    public static final class PassportRecord {
        public String id; public UUID holder; public String holderName; public String nation;
        public long issued; public long expiry;
    }

    public static final class Stamp {
        public String nation; public long time; public String kind; public String zone;
        public Stamp(String nation, long time, String kind, String zone) {
            this.nation = nation; this.time = time; this.kind = kind; this.zone = zone;
        }
    }

    public static final class Application {
        public UUID player; public String playerName; public String nation; public long time;
        public VisaType visaType; public int days; // 仅签证申请
    }

    public enum TreatyType {
        ALLIANCE("同盟"), NON_AGGRESSION("互不侵犯"), TRADE("贸易协定"),
        VISA_FREE("签证互免"), FREE_MOVEMENT("自由通行");
        public final String zh;
        TreatyType(String zh) { this.zh = zh; }
        public static TreatyType parse(String s) {
            for (TreatyType t : values()) if (t.name().equalsIgnoreCase(s) || t.zh.equals(s)) return t;
            return null;
        }
    }

    public enum RelationState { ALLIED, FRIENDLY, NEUTRAL, TENSE, EMBARGO, WAR }

    /** 双边关系: key 为两代码排序后 "AAA|BBB"; score -100..100。 */
    public static final class Relation {
        public String a, b; public double score = 0;
        public RelationState state = RelationState.NEUTRAL;
        public long since = System.currentTimeMillis();
        public int warKillsA = 0, warKillsB = 0;
        public static String key(String x, String y) {
            return x.compareTo(y) <= 0 ? x + "|" + y : y + "|" + x;
        }
    }

    public static final class Treaty {
        public String id; public String from, to; public TreatyType type;
        public String status = "PROPOSED"; // PROPOSED/ACTIVE/REJECTED/BROKEN/EXPIRED
        public long proposed, expiry; public String message = "";
        public boolean active() { return "ACTIVE".equals(status) && System.currentTimeMillis() < expiry; }
        public boolean involves(String code) { return from.equals(code) || to.equals(code); }
        public String other(String code) { return from.equals(code) ? to : from; }
    }

    public static final class DiplomaticMessage {
        public String id; public String from, to; public String text; public long time;
        public boolean read = false;
    }

    /** 通缉/禁止入境名单。 */
    public static final class WantedEntry {
        public UUID player; public String playerName; public String nation;
        public String reason; public long expiry; // 0 = 永久
        public boolean active() { return expiry == 0 || System.currentTimeMillis() < expiry; }
    }

    public static final class Election {
        public String nation; public long started; public long ends;
        public final Map<UUID, String> candidates = new LinkedHashMap<>(); // uuid->name
        public final Map<UUID, UUID> votes = new LinkedHashMap<>(); // voter->candidate
    }

    public static final class BorderZone {
        public String name; public String nation; public String world;
        public int minX, minY, minZ, maxX, maxY, maxZ;
        public String mode = "ENTRY"; // ENTRY / EXIT / BOTH
        public boolean contains(Location loc) {
            return loc.getWorld() != null && loc.getWorld().getName().equals(world)
                    && loc.getBlockX() >= minX && loc.getBlockX() <= maxX
                    && loc.getBlockY() >= minY && loc.getBlockY() <= maxY
                    && loc.getBlockZ() >= minZ && loc.getBlockZ() <= maxZ;
        }
    }
}
