package net.zerexa.nations;

import java.util.Optional;
import java.util.UUID;

/** 对外 API, 供 ZerexaMetro 等插件调用。插件未启用时 instance() 返回 null。 */
public final class NationsAPI {
    private static NationsAPI instance;
    private final ZerexaNations plugin;

    NationsAPI(ZerexaNations plugin) { this.plugin = plugin; instance = this; }
    static void shutdown() { instance = null; }
    public static NationsAPI instance() { return instance; }

    public enum EntryResult { CITIZEN, VISA, TREATY, OPEN, DENIED, BANNED, WAR, UNKNOWN_NATION }

    public Optional<Model.Nation> nation(String code) {
        return Optional.ofNullable(plugin.store.nations.get(code.toUpperCase()));
    }

    public Optional<Model.Nation> citizenship(UUID player) {
        return Optional.ofNullable(plugin.store.nationOf(player));
    }

    public boolean isCitizen(UUID player, String nationCode) {
        Model.Nation n = plugin.store.nations.get(nationCode.toUpperCase());
        return n != null && n.members.containsKey(player);
    }

    public boolean hasValidVisa(UUID player, String nationCode) {
        return plugin.findValidVisa(player, nationCode.toUpperCase()) != null;
    }

    public boolean hasValidPassport(UUID player) {
        Model.PassportRecord p = plugin.store.passports.get(player);
        return p != null && System.currentTimeMillis() < p.expiry && isCitizen(player, p.nation);
    }

    /** 是否可入境 (不消耗签证)。综合: 通缉/战争/移民政策/条约/签证。 */
    public EntryResult canEnter(UUID player, String nationCode) {
        String code = nationCode.toUpperCase();
        Model.Nation n = plugin.store.nations.get(code);
        if (n == null) return EntryResult.UNKNOWN_NATION;
        if (n.members.containsKey(player)) return EntryResult.CITIZEN;
        for (Model.WantedEntry w : plugin.store.wanted)
            if (w.active() && w.player.equals(player) && w.nation.equals(code))
                return EntryResult.BANNED;
        Model.Nation home = plugin.store.nationOf(player);
        if (home != null) {
            Model.Relation r = plugin.store.relation(home.code, code);
            if (r.state == Model.RelationState.WAR) return EntryResult.WAR;
            if (plugin.store.hasActiveTreaty(home.code, code, Model.TreatyType.FREE_MOVEMENT)
                    || plugin.store.hasActiveTreaty(home.code, code, Model.TreatyType.VISA_FREE)
                    || plugin.store.hasActiveTreaty(home.code, code, Model.TreatyType.ALLIANCE))
                return EntryResult.TREATY;
        }
        if ("OPEN".equals(n.immigrationPolicy)) return EntryResult.OPEN;
        if ("CLOSED".equals(n.immigrationPolicy)) return EntryResult.DENIED;
        if (plugin.findValidVisa(player, code) != null) return EntryResult.VISA;
        return EntryResult.DENIED;
    }

    public boolean isWanted(UUID player, String nationCode) {
        for (Model.WantedEntry w : plugin.store.wanted)
            if (w.active() && w.player.equals(player) && w.nation.equals(nationCode.toUpperCase()))
                return true;
        return false;
    }

    /** 票价系数: 制裁国公民加倍, 贸易协定国公民八折。 */
    public double fareModifier(UUID player, String nationCode) {
        Model.Nation home = plugin.store.nationOf(player);
        if (home == null || home.code.equals(nationCode.toUpperCase())) return 1.0;
        Model.Relation r = plugin.store.relation(home.code, nationCode.toUpperCase());
        if (r.state == Model.RelationState.EMBARGO) return 2.0;
        if (plugin.store.hasActiveTreaty(home.code, nationCode.toUpperCase(), Model.TreatyType.TRADE))
            return 0.8;
        return 1.0;
    }

    /** 向国库缴款 (如票价税收), 返回实际入账。 */
    public double depositTreasury(String nationCode, double amount) {
        Model.Nation n = plugin.store.nations.get(nationCode.toUpperCase());
        if (n == null || amount <= 0) return 0;
        n.treasury += amount;
        plugin.store.saveAsync();
        return amount;
    }

    public double taxRate(String nationCode) {
        Model.Nation n = plugin.store.nations.get(nationCode.toUpperCase());
        return n != null ? n.taxRate : 0;
    }

    /** 记录一次入境: 签证入境时消耗次数 (单次签), 并盖入境章。返回入境依据。 */
    public EntryResult recordEntry(UUID player, String nationCode, String source) {
        EntryResult r = canEnter(player, nationCode);
        if (r == EntryResult.VISA) {
            Model.Visa v = plugin.findValidVisa(player, nationCode.toUpperCase());
            if (v != null && v.entries > 0) v.entries--;
        }
        if (r == EntryResult.CITIZEN || r == EntryResult.VISA
                || r == EntryResult.TREATY || r == EntryResult.OPEN)
            plugin.addStamp(player, nationCode.toUpperCase(), "ENTRY", source);
        return r;
    }

    public void recordExit(UUID player, String nationCode, String source) {
        plugin.addStamp(player, nationCode.toUpperCase(), "EXIT", source);
    }
}
