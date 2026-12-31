package net.zerexa.nations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.text.SimpleDateFormat;
import java.util.*;

public final class DiplomacyCommand implements CommandExecutor, TabCompleter {
    private final ZerexaNations plugin;
    public DiplomacyCommand(ZerexaNations plugin) { this.plugin = plugin; }
    private NationsStore store() { return plugin.store; }
    private DiplomacyEngine dip() { return plugin.diplomacy; }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player p) plugin.gui.openDiplomacy(p);
            else relations(sender, null);
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "help" -> help(sender);
            case "gui" -> {
                if (sender instanceof Player p) plugin.gui.openDiplomacy(p);
                else ZerexaNations.err(sender, "仅玩家可用");
            }
            case "relations" -> relations(sender, args.length > 1 ? args[1] : null);
            case "propose" -> propose(sender, args);
            case "treaties" -> treaties(sender);
            case "accept" -> decideTreaty(sender, args, true);
            case "reject" -> decideTreaty(sender, args, false);
            case "break" -> breakTreaty(sender, args);
            case "war" -> warPeace(sender, args, true);
            case "peace" -> warPeace(sender, args, false);
            case "embargo" -> embargo(sender, args, false);
            case "lift" -> embargo(sender, args, true);
            case "message" -> message(sender, args);
            case "inbox" -> inbox(sender);
            case "advise" -> advise(sender, args);
            case "reputation" -> reputation(sender);
            case "mode" -> mode(sender, args);
            case "simulate" -> simulate(sender);
            default -> ZerexaNations.err(sender, "未知子命令, /diplomacy help");
        }
        return true;
    }

    private void help(CommandSender s) {
        String[] lines = {
            "/diplomacy relations [代码] - 双边关系与评分",
            "/diplomacy propose <代码> <条约类型> [天数] - 提议条约 (同盟/互不侵犯/贸易协定/签证互免/自由通行)",
            "/diplomacy treaties - 条约列表 (含待批编号)",
            "/diplomacy accept|reject|break <条约编号>",
            "/diplomacy war|peace <代码> - 宣战/议和",
            "/diplomacy embargo|lift <代码> - 制裁/解除制裁",
            "/diplomacy message <代码> <内容> - 外交电文; /diplomacy inbox 收件箱",
            "/diplomacy advise <代码> - 外交顾问建议 (算法或 AI, 见 config diplomacy.mode)",
            "/diplomacy reputation - 各国信誉榜",
            "管理员: /diplomacy mode <algorithm|ai|off> 切换决策模式; /diplomacy simulate 立即运行一轮 AI 国家外交",
            "AI 国家创建: /nation aicreate <代码> <国名> <peaceful|trade|expansionist|isolationist>",
        };
        s.sendMessage(Component.text("== 外交系统 (模式: " + dip().mode() + ") ==", NamedTextColor.GOLD));
        for (String l : lines) s.sendMessage(Component.text(l, NamedTextColor.GRAY));
    }

    private Model.Nation myNation(CommandSender s, boolean officerOnly) {
        if (!(s instanceof Player p)) { ZerexaNations.err(s, "只能由玩家执行"); return null; }
        Model.Nation n = store().nationOf(p.getUniqueId());
        if (n == null) { ZerexaNations.err(s, "你尚无国籍"); return null; }
        if (officerOnly && !n.isOfficer(p.getUniqueId()) && !plugin.isAdmin(s)) {
            ZerexaNations.err(s, "只有官员/领袖能处理外交事务"); return null;
        }
        return n;
    }

    private Model.Nation targetNation(CommandSender s, String code) {
        Model.Nation n = store().nations.get(code.toUpperCase());
        if (n == null) ZerexaNations.err(s, "国家不存在: " + code);
        return n;
    }

    static String stateZh(Model.RelationState st) {
        return switch (st) {
            case ALLIED -> "同盟"; case FRIENDLY -> "友好"; case NEUTRAL -> "中立";
            case TENSE -> "紧张"; case EMBARGO -> "制裁中"; case WAR -> "战争";
        };
    }

    private void relations(CommandSender s, String code) {
        Model.Nation self = code != null ? targetNation(s, code)
                : (s instanceof Player p ? store().nationOf(p.getUniqueId()) : null);
        if (self == null) {
            if (code == null) ZerexaNations.msg(s, "你尚无国籍, /diplomacy relations <代码> 查看某国关系");
            return;
        }
        ZerexaNations.msg(s, self.name + " 的外交关系 (信誉 "
                + String.format("%.0f", self.reputation) + ", 实力 "
                + String.format("%.0f", dip().power(self)) + "):");
        for (Model.Nation other : store().nations.values()) {
            if (other.code.equals(self.code)) continue;
            Model.Relation r = store().relation(self.code, other.code);
            List<String> treaties = new ArrayList<>();
            for (Model.Treaty tr : store().treaties)
                if (tr.active() && tr.involves(self.code) && tr.involves(other.code))
                    treaties.add(tr.type.zh);
            ZerexaNations.msg(s, "  " + other.name + "(" + other.code + ")"
                    + (other.aiControlled ? " [AI·" + other.personality + "]" : "")
                    + " " + stateZh(r.state) + " " + String.format("%.0f", r.score)
                    + (treaties.isEmpty() ? "" : " · 条约: " + String.join("/", treaties))
                    + (r.state == Model.RelationState.WAR
                        ? " · 战绩 " + r.warKillsA + ":" + r.warKillsB : ""));
        }
    }

    private void propose(CommandSender s, String[] args) {
        Model.Nation self = myNation(s, true); if (self == null) return;
        if (args.length < 3) { ZerexaNations.err(s, "用法: /diplomacy propose <代码> <条约类型> [天数]"); return; }
        Model.Nation other = targetNation(s, args[1]); if (other == null) return;
        if (other.code.equals(self.code)) { ZerexaNations.err(s, "不能与本国签约"); return; }
        Model.TreatyType type = Model.TreatyType.parse(args[2]);
        if (type == null) { ZerexaNations.err(s, "条约类型: 同盟/互不侵犯/贸易协定/签证互免/自由通行"); return; }
        if (store().hasActiveTreaty(self.code, other.code, type)) {
            ZerexaNations.err(s, "已有生效的同类条约"); return;
        }
        int days = plugin.getConfig().getInt("diplomacy.treaty-default-days", 30);
        if (args.length > 3) {
            try { days = Integer.parseInt(args[3]); } catch (Exception e) {
                ZerexaNations.err(s, "天数无效"); return;
            }
        }
        Model.Treaty tr = dip().propose(self.code, other.code, type, days, "");
        ZerexaNations.msg(s, "已向 " + other.name + " 提议《" + type.zh + "》条约 " + tr.id
                + (other.aiControlled ? " (AI 国家将自动评估回复)" : ", 等待对方接受"));
    }

    private void treaties(CommandSender s) {
        Model.Nation self = myNation(s, false); if (self == null) return;
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd");
        boolean any = false;
        for (Model.Treaty tr : store().treaties) {
            if (!tr.involves(self.code)) continue;
            if (!tr.active() && !"PROPOSED".equals(tr.status)) continue;
            any = true;
            ZerexaNations.msg(s, tr.id + " 《" + tr.type.zh + "》 " + tr.from + "↔" + tr.to
                    + " " + ("PROPOSED".equals(tr.status) ? "待批 (提议方 " + tr.from + ")"
                            : "生效至 " + df.format(new Date(tr.expiry))));
        }
        if (!any) ZerexaNations.msg(s, "暂无条约, /diplomacy propose 提议");
    }

    private Model.Treaty findTreaty(String id) {
        for (Model.Treaty tr : store().treaties) if (tr.id.equalsIgnoreCase(id)) return tr;
        return null;
    }

    private void decideTreaty(CommandSender s, String[] args, boolean accept) {
        Model.Nation self = myNation(s, true); if (self == null) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /diplomacy accept|reject <编号>"); return; }
        Model.Treaty tr = findTreaty(args[1]);
        if (tr == null || !"PROPOSED".equals(tr.status) || !tr.to.equals(self.code)) {
            ZerexaNations.err(s, "未找到待你方批准的条约 " + args[1]); return;
        }
        if (accept) { dip().accept(tr); ZerexaNations.msg(s, "条约已生效: 《" + tr.type.zh + "》"); }
        else { dip().reject(tr, ""); ZerexaNations.msg(s, "已拒绝条约提议"); }
    }

    private void breakTreaty(CommandSender s, String[] args) {
        Model.Nation self = myNation(s, true); if (self == null) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /diplomacy break <编号>"); return; }
        Model.Treaty tr = findTreaty(args[1]);
        if (tr == null || !tr.active() || !tr.involves(self.code)) {
            ZerexaNations.err(s, "未找到生效条约 " + args[1]); return;
        }
        dip().breakTreaty(tr, self.code);
        ZerexaNations.msg(s, "已撕毁条约 (信誉 -10, 关系 -30)");
    }

    private void warPeace(CommandSender s, String[] args, boolean war) {
        Model.Nation self = myNation(s, true); if (self == null) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /diplomacy war|peace <代码>"); return; }
        Model.Nation other = targetNation(s, args[1]); if (other == null) return;
        if (other.code.equals(self.code)) { ZerexaNations.err(s, "不能对本国宣战"); return; }
        Model.Relation r = store().relation(self.code, other.code);
        if (war) {
            if (r.state == Model.RelationState.WAR) { ZerexaNations.err(s, "已处于战争状态"); return; }
            if (store().hasActiveTreaty(self.code, other.code, Model.TreatyType.NON_AGGRESSION)
                    || store().hasActiveTreaty(self.code, other.code, Model.TreatyType.ALLIANCE)) {
                ZerexaNations.err(s, "有互不侵犯/同盟条约在身, 先 /diplomacy break 撕毁 (有信誉代价)"); return;
            }
            dip().declareWar(self.code, other.code);
            ZerexaNations.msg(s, "已向 " + other.name + " 宣战: 对方公民将被禁止入境");
        } else {
            if (r.state != Model.RelationState.WAR) { ZerexaNations.err(s, "未处于战争状态"); return; }
            dip().makePeace(self.code, other.code);
            ZerexaNations.msg(s, "已与 " + other.name + " 停战");
        }
    }

    private void embargo(CommandSender s, String[] args, boolean lift) {
        Model.Nation self = myNation(s, true); if (self == null) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /diplomacy embargo|lift <代码>"); return; }
        Model.Nation other = targetNation(s, args[1]); if (other == null) return;
        dip().embargo(self.code, other.code, lift);
        ZerexaNations.msg(s, lift ? "已解除对 " + other.name + " 的制裁"
                : "已对 " + other.name + " 实施制裁 (其公民票价加倍)");
    }

    private void message(CommandSender s, String[] args) {
        Model.Nation self = myNation(s, true); if (self == null) return;
        if (args.length < 3) { ZerexaNations.err(s, "用法: /diplomacy message <代码> <内容>"); return; }
        Model.Nation other = targetNation(s, args[1]); if (other == null) return;
        String text = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        dip().sendMessage(self.code, other.code, text);
        ZerexaNations.msg(s, "外交电文已发往 " + other.name);
        // AI 国家自动回电 (算法模板或 AI 生成)
        if (other.aiControlled && !"off".equals(dip().mode())) {
            plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
                Model.Relation r = store().relation(self.code, other.code);
                String reply = switch (other.personality) {
                    case "expansionist" -> "贵国电文已收悉。我国立场强硬, 望贵国好自为之。";
                    case "isolationist" -> "已收悉。我国不干涉他国内政, 亦望贵国如此。";
                    case "trade" -> "已收悉。贸易合作是两国关系基石, 愿深化往来。";
                    default -> r.score >= 0 ? "已收悉, 愿两国友谊长存。"
                            : "已收悉。两国关系虽有波折, 对话大门始终敞开。";
                };
                dip().sendMessage(other.code, self.code, reply);
            }, 60L);
        }
    }

    private void inbox(CommandSender s) {
        Model.Nation self = myNation(s, false); if (self == null) return;
        SimpleDateFormat df = new SimpleDateFormat("MM-dd HH:mm");
        List<Model.DiplomaticMessage> mine = new ArrayList<>();
        for (Model.DiplomaticMessage d : store().dipMessages)
            if (d.to.equals(self.code)) mine.add(d);
        if (mine.isEmpty()) { ZerexaNations.msg(s, "收件箱为空"); return; }
        for (int i = mine.size() - 1; i >= 0 && i >= mine.size() - 15; i--) {
            Model.DiplomaticMessage d = mine.get(i);
            ZerexaNations.msg(s, df.format(new Date(d.time)) + " [" + d.from + "] " + d.text);
            d.read = true;
        }
        store().saveAsync();
    }

    private void advise(CommandSender s, String[] args) {
        Model.Nation self = myNation(s, false); if (self == null) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /diplomacy advise <代码>"); return; }
        Model.Nation other = targetNation(s, args[1]); if (other == null) return;
        ZerexaNations.msg(s, "外交顾问评估中 (" + dip().mode() + " 模式)...");
        dip().advise(self, other, text -> {
            if (s instanceof Player p)
                p.getScheduler().run(plugin, task -> ZerexaNations.msg(p, text), null);
            else ZerexaNations.msg(s, text);
        });
    }

    private void reputation(CommandSender s) {
        List<Model.Nation> all = new ArrayList<>(store().nations.values());
        all.sort((a, b) -> Double.compare(b.reputation, a.reputation));
        ZerexaNations.msg(s, "各国信誉榜:");
        for (Model.Nation n : all)
            ZerexaNations.msg(s, "  " + n.name + "(" + n.code + ") 信誉 "
                    + String.format("%.0f", n.reputation) + " · 公民 " + n.members.size()
                    + " · 实力 " + String.format("%.0f", dip().power(n))
                    + (n.aiControlled ? " · AI" : ""));
    }

    private void mode(CommandSender s, String[] args) {
        if (!plugin.isAdmin(s)) { ZerexaNations.err(s, "管理员命令"); return; }
        if (args.length < 2) {
            ZerexaNations.msg(s, "当前外交决策模式: " + dip().mode()
                    + " (algorithm=规则算法, ai=AI接口, off=关闭AI国家行动)"
                    + (dip().aiConfigured() ? ", AI key 已配置" : ", AI key 未配置 (config diplomacy.ai)"));
            return;
        }
        String m = args[1].toLowerCase();
        if (!List.of("algorithm", "ai", "off").contains(m)) {
            ZerexaNations.err(s, "模式: algorithm|ai|off"); return;
        }
        plugin.getConfig().set("diplomacy.mode", m);
        plugin.saveConfig();
        ZerexaNations.msg(s, "外交决策模式已切换为 " + m
                + ("ai".equals(m) && !dip().aiConfigured()
                    ? " (注意: 未配置 AI api-key, 将自动回退算法)" : ""));
    }

    private void simulate(CommandSender s) {
        if (!plugin.isAdmin(s)) { ZerexaNations.err(s, "管理员命令"); return; }
        int n = dip().runAiNationsOnce();
        ZerexaNations.msg(s, "已运行一轮 AI 国家外交 (" + dip().mode() + " 模式), "
                + n + " 个 AI 国家行动, 结果见各国收件箱/关系");
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command cmd,
                                      @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) return NationCommand.filter(List.of("relations", "propose",
                "treaties", "accept", "reject", "break", "war", "peace", "embargo", "lift",
                "message", "inbox", "advise", "reputation", "mode", "simulate", "help"), args[0]);
        if (args.length == 2 && List.of("propose", "war", "peace", "embargo", "lift",
                "message", "advise", "relations").contains(args[0].toLowerCase()))
            return NationCommand.filter(new ArrayList<>(store().nations.keySet()), args[1]);
        if (args.length == 3 && args[0].equalsIgnoreCase("propose"))
            return NationCommand.filter(List.of("同盟", "互不侵犯", "贸易协定", "签证互免", "自由通行"), args[2]);
        if (args.length == 2 && args[0].equalsIgnoreCase("mode"))
            return NationCommand.filter(List.of("algorithm", "ai", "off"), args[1]);
        return List.of();
    }
}
