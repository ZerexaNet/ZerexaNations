package net.zerexa.nations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.*;

public final class NationCommand implements CommandExecutor, TabCompleter {
    private final ZerexaNations plugin;
    public NationCommand(ZerexaNations plugin) { this.plugin = plugin; }
    private NationsStore store() { return plugin.store; }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player p) plugin.gui.openMain(p); else help(sender);
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "help" -> help(sender);
            case "gui" -> {
                if (sender instanceof Player p) plugin.gui.openMain(p);
                else ZerexaNations.err(sender, "仅玩家可用");
            }
            case "list" -> list(sender);
            case "create" -> create(sender, args);
            case "info" -> info(sender, args);
            case "apply" -> apply(sender, args);
            case "applications", "apps" -> applications(sender);
            case "approve" -> decide(sender, args, true);
            case "reject" -> decide(sender, args, false);
            case "leave" -> leave(sender);
            case "kick" -> kick(sender, args);
            case "promote" -> setRole(sender, args, Model.Role.OFFICER);
            case "demote" -> setRole(sender, args, Model.Role.CITIZEN);
            case "setcapital" -> setCapital(sender);
            case "capital" -> capital(sender, args);
            case "bank" -> bank(sender, args);
            case "members" -> members(sender, args);
            case "disband" -> disband(sender, args);
            case "add" -> adminAdd(sender, args);
            case "policy" -> policy(sender, args);
            case "tax" -> tax(sender, args);
            case "contraband" -> contraband(sender, args);
            case "stats" -> stats(sender, args);
            case "election" -> election(sender, args);
            case "aicreate" -> aiCreate(sender, args);
            case "reload" -> {
                if (!plugin.isAdmin(sender)) { ZerexaNations.err(sender, "管理员命令"); return true; }
                plugin.reloadConfig();
                store().load();
                ZerexaNations.msg(sender, "已重载国家数据: " + store().nations.size() + " 个国家");
            }
            default -> ZerexaNations.err(sender, "未知子命令, 输入 /nation help");
        }
        return true;
    }

    private void help(CommandSender s) {
        String[] lines = {
            "/nation gui - 图形化界面 (无参数直接打开)",
            "/nation list - 国家列表",
            "/nation create <代码3位> <国名> - 创建国家 (你成为领袖)",
            "/nation info [代码] - 国家信息",
            "/nation apply <代码> - 申请入籍",
            "/nation applications - 查看入籍申请 (官员)",
            "/nation approve|reject <玩家> - 审批入籍 (官员)",
            "/nation leave - 退出国籍",
            "/nation kick|promote|demote <玩家> - 成员管理 (领袖/官员)",
            "/nation setcapital - 设置首都传送点 (领袖)",
            "/nation capital [代码] - 前往首都",
            "/nation bank balance|deposit <金额>|withdraw <金额> - 国库",
            "/nation members [代码] - 成员列表",
            "/nation disband confirm - 解散国家 (领袖)",
            "/nation policy <OPEN|VISA|CLOSED> - 移民政策 (领袖)",
            "/nation tax <0-50> - 税率% (票价等收入入国库, 领袖)",
            "/nation contraband add|remove|list [物品] - 海关违禁品 (官员)",
            "/nation stats [代码] - 国家统计",
            "/nation election start|nominate|vote <玩家>|status|end - 选举领袖",
            "外交: /diplomacy help (条约/战争/制裁/顾问, 算法或AI模式)",
        };
        s.sendMessage(Component.text("== 国家系统 ==", NamedTextColor.GOLD));
        for (String l : lines) s.sendMessage(Component.text(l, NamedTextColor.GRAY));
    }

    private void list(CommandSender s) {
        if (store().nations.isEmpty()) { ZerexaNations.msg(s, "尚无国家, 用 /nation create 创建第一个"); return; }
        for (Model.Nation n : store().nations.values()) {
            Model.Member leader = n.members.get(n.leader);
            s.sendMessage(Component.text("[" + n.code + "] ", ZerexaNations.colorOf(n))
                    .append(Component.text(n.name, NamedTextColor.WHITE))
                    .append(Component.text("  公民 " + n.members.size() + " 人 · 领袖 "
                            + (leader != null ? leader.name : "?"), NamedTextColor.GRAY)));
        }
    }

    private Player requirePlayer(CommandSender s) {
        if (s instanceof Player p) return p;
        ZerexaNations.err(s, "该命令只能由玩家执行");
        return null;
    }

    private void create(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        if (!p.hasPermission("zerexa.nations.create")) { ZerexaNations.err(s, "无创建国家权限"); return; }
        if (args.length < 3) { ZerexaNations.err(s, "用法: /nation create <代码3位> <国名>"); return; }
        String code = args[1].toUpperCase();
        if (!code.matches("[A-Z0-9]{3}")) { ZerexaNations.err(s, "国家代码须为 3 位大写字母/数字, 如 ZER"); return; }
        if (store().nations.containsKey(code)) { ZerexaNations.err(s, "代码 " + code + " 已被使用"); return; }
        if (!plugin.getConfig().getBoolean("allow-dual-citizenship", false)
                && store().nationOf(p.getUniqueId()) != null) {
            ZerexaNations.err(s, "你已有国籍, 先 /nation leave 退出"); return;
        }
        String name = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        double fee = plugin.getConfig().getDouble("nation-create-fee", 0);
        if (!plugin.charge(p, fee, "创建国家")) return;
        Model.Nation n = new Model.Nation();
        n.code = code; n.name = name; n.leader = p.getUniqueId();
        n.created = System.currentTimeMillis();
        n.members.put(p.getUniqueId(), new Model.Member(p.getUniqueId(), p.getName(),
                Model.Role.LEADER, System.currentTimeMillis()));
        store().nations.put(code, n);
        store().saveAsync();
        ZerexaNations.msg(s, "国家 [" + code + "] " + name + " 已建立, 你是领袖。下一步: /nation setcapital 设置首都, /passport issue 领取护照");
    }

    private Model.Nation resolveNation(CommandSender s, String[] args, int idx) {
        if (args.length > idx) {
            Model.Nation n = store().nations.get(args[idx].toUpperCase());
            if (n == null) ZerexaNations.err(s, "国家不存在: " + args[idx]);
            return n;
        }
        if (s instanceof Player p) {
            Model.Nation n = store().nationOf(p.getUniqueId());
            if (n == null) ZerexaNations.err(s, "你尚无国籍, 请指定国家代码");
            return n;
        }
        ZerexaNations.err(s, "请指定国家代码");
        return null;
    }

    private void info(CommandSender s, String[] args) {
        Model.Nation n = resolveNation(s, args, 1); if (n == null) return;
        Model.Member leader = n.members.get(n.leader);
        s.sendMessage(Component.text("== [" + n.code + "] " + n.name + " ==", ZerexaNations.colorOf(n)));
        ZerexaNations.msg(s, "领袖: " + (leader != null ? leader.name : "?")
                + " · 公民: " + n.members.size() + " 人 · 国库: " + String.format("%.2f", n.treasury));
        ZerexaNations.msg(s, "首都: " + (n.capital != null ? "已设置 (/nation capital " + n.code + ")" : "未设置"));
        if (s instanceof Player p) {
            Model.Member me = n.members.get(p.getUniqueId());
            ZerexaNations.msg(s, me != null ? "你的身份: " + roleZh(me.role) : "你不是该国公民, /nation apply " + n.code + " 申请入籍");
        }
    }

    static String roleZh(Model.Role r) {
        return switch (r) { case LEADER -> "领袖"; case OFFICER -> "官员"; case CITIZEN -> "公民"; };
    }

    private void apply(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /nation apply <代码>"); return; }
        Model.Nation n = store().nations.get(args[1].toUpperCase());
        if (n == null) { ZerexaNations.err(s, "国家不存在: " + args[1]); return; }
        if (n.members.containsKey(p.getUniqueId())) { ZerexaNations.err(s, "你已是该国公民"); return; }
        if (!plugin.getConfig().getBoolean("allow-dual-citizenship", false)
                && store().nationOf(p.getUniqueId()) != null) {
            ZerexaNations.err(s, "你已有国籍, 先 /nation leave"); return;
        }
        for (Model.Application a : store().citizenshipApps)
            if (a.player.equals(p.getUniqueId()) && a.nation.equals(n.code)) {
                ZerexaNations.err(s, "你已提交过申请, 等待审批"); return;
            }
        Model.Application a = new Model.Application();
        a.player = p.getUniqueId(); a.playerName = p.getName(); a.nation = n.code;
        a.time = System.currentTimeMillis();
        store().citizenshipApps.add(a);
        store().saveAsync();
        ZerexaNations.msg(s, "已向 " + n.name + " 提交入籍申请, 等待官员审批");
        notifyOfficers(n, p.getName() + " 申请加入 " + n.name + ", /nation approve " + p.getName() + " 批准");
    }

    private void notifyOfficers(Model.Nation n, String text) {
        for (Model.Member m : n.members.values()) {
            if (m.role == Model.Role.CITIZEN) continue;
            Player online = plugin.getServer().getPlayer(m.uuid);
            if (online != null) ZerexaNations.msg(online, text);
        }
    }

    private void applications(CommandSender s) {
        Player p = requirePlayer(s); if (p == null) return;
        boolean any = false;
        for (Model.Application a : store().citizenshipApps) {
            Model.Nation n = store().nations.get(a.nation);
            if (n == null || !(n.isOfficer(p.getUniqueId()) || plugin.isAdmin(s))) continue;
            any = true;
            ZerexaNations.msg(s, a.playerName + " 申请加入 [" + n.code + "] " + n.name
                    + "  (/nation approve " + a.playerName + ")");
        }
        if (!any) ZerexaNations.msg(s, "暂无待审批的入籍申请");
    }

    private void decide(CommandSender s, String[] args, boolean approve) {
        Player p = requirePlayer(s); if (p == null) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /nation " + (approve ? "approve" : "reject") + " <玩家>"); return; }
        Model.Application target = null;
        for (Model.Application a : store().citizenshipApps) {
            if (!a.playerName.equalsIgnoreCase(args[1])) continue;
            Model.Nation n = store().nations.get(a.nation);
            if (n != null && (n.isOfficer(p.getUniqueId()) || plugin.isAdmin(s))) { target = a; break; }
        }
        if (target == null) { ZerexaNations.err(s, "未找到该玩家的入籍申请 (或你无审批权限)"); return; }
        Model.Nation n = store().nations.get(target.nation);
        store().citizenshipApps.remove(target);
        if (approve) {
            n.members.put(target.player, new Model.Member(target.player, target.playerName,
                    Model.Role.CITIZEN, System.currentTimeMillis()));
            ZerexaNations.msg(s, "已批准 " + target.playerName + " 加入 " + n.name);
            Player online = plugin.getServer().getPlayer(target.player);
            if (online != null) ZerexaNations.msg(online, "你已成为 " + n.name + " 公民! /passport issue 领取护照");
        } else {
            ZerexaNations.msg(s, "已拒绝 " + target.playerName + " 的入籍申请");
        }
        store().saveAsync();
    }

    private void leave(CommandSender s) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = store().nationOf(p.getUniqueId());
        if (n == null) { ZerexaNations.err(s, "你尚无国籍"); return; }
        if (n.leader.equals(p.getUniqueId())) { ZerexaNations.err(s, "领袖不能退出, 请先转让或 /nation disband confirm 解散"); return; }
        n.members.remove(p.getUniqueId());
        store().saveAsync();
        ZerexaNations.msg(s, "已退出 " + n.name + " 国籍, 护照随之失效");
    }

    private Model.Nation officerNation(CommandSender s, Player p) {
        Model.Nation n = store().nationOf(p.getUniqueId());
        if (n == null || !(n.isOfficer(p.getUniqueId()) || plugin.isAdmin(s))) {
            ZerexaNations.err(s, "你不是任何国家的官员");
            return null;
        }
        return n;
    }

    private Model.Member findMember(Model.Nation n, String name) {
        for (Model.Member m : n.members.values()) if (m.name.equalsIgnoreCase(name)) return m;
        return null;
    }

    private void kick(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = officerNation(s, p); if (n == null) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /nation kick <玩家>"); return; }
        Model.Member m = findMember(n, args[1]);
        if (m == null) { ZerexaNations.err(s, "该玩家不是本国公民"); return; }
        if (m.role == Model.Role.LEADER) { ZerexaNations.err(s, "不能驱逐领袖"); return; }
        if (m.role == Model.Role.OFFICER && !n.leader.equals(p.getUniqueId()) && !plugin.isAdmin(s)) {
            ZerexaNations.err(s, "只有领袖能驱逐官员"); return;
        }
        n.members.remove(m.uuid);
        store().saveAsync();
        ZerexaNations.msg(s, "已将 " + m.name + " 逐出 " + n.name);
    }

    private void setRole(CommandSender s, String[] args, Model.Role role) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = store().nationOf(p.getUniqueId());
        if (n == null || (!n.leader.equals(p.getUniqueId()) && !plugin.isAdmin(s))) {
            ZerexaNations.err(s, "只有领袖能任免官员"); return;
        }
        if (args.length < 2) { ZerexaNations.err(s, "用法: /nation promote|demote <玩家>"); return; }
        Model.Member m = findMember(n, args[1]);
        if (m == null) { ZerexaNations.err(s, "该玩家不是本国公民"); return; }
        if (m.role == Model.Role.LEADER) { ZerexaNations.err(s, "不能更改领袖身份"); return; }
        m.role = role;
        store().saveAsync();
        ZerexaNations.msg(s, m.name + " 现为 " + roleZh(role));
    }

    private void setCapital(CommandSender s) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = store().nationOf(p.getUniqueId());
        if (n == null || (!n.leader.equals(p.getUniqueId()) && !plugin.isAdmin(s))) {
            ZerexaNations.err(s, "只有领袖能设置首都"); return;
        }
        Location l = p.getLocation();
        n.capital = l.getWorld().getName() + "," + l.getX() + "," + l.getY() + "," + l.getZ()
                + "," + l.getYaw() + "," + l.getPitch();
        store().saveAsync();
        ZerexaNations.msg(s, n.name + " 首都已设置在当前位置");
    }

    private void capital(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = resolveNation(s, args, 1); if (n == null) return;
        Location loc = n.capitalLocation();
        if (loc == null) { ZerexaNations.err(s, n.name + " 尚未设置首都"); return; }
        p.teleportAsync(loc).thenAccept(ok -> {
            if (ok) ZerexaNations.msg(p, "已抵达 " + n.name + " 首都");
        });
    }

    private void bank(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = store().nationOf(p.getUniqueId());
        if (n == null) { ZerexaNations.err(s, "你尚无国籍"); return; }
        if (args.length < 2 || args[1].equalsIgnoreCase("balance")) {
            ZerexaNations.msg(s, n.name + " 国库余额: " + String.format("%.2f", n.treasury));
            return;
        }
        double amount;
        try { amount = Double.parseDouble(args[2]); } catch (Exception e) {
            ZerexaNations.err(s, "金额无效"); return;
        }
        if (amount <= 0) { ZerexaNations.err(s, "金额须为正数"); return; }
        if (args[1].equalsIgnoreCase("deposit")) {
            if (!plugin.charge(p, amount, "存入国库")) return;
            n.treasury += amount;
            ZerexaNations.msg(s, "已存入 " + amount + ", 国库余额 " + String.format("%.2f", n.treasury));
        } else if (args[1].equalsIgnoreCase("withdraw")) {
            if (!n.leader.equals(p.getUniqueId()) && !plugin.isAdmin(s)) {
                ZerexaNations.err(s, "只有领袖能从国库取款"); return;
            }
            if (n.treasury < amount) { ZerexaNations.err(s, "国库余额不足"); return; }
            if (plugin.economy() == null) { ZerexaNations.err(s, "无经济系统"); return; }
            n.treasury -= amount;
            plugin.economy().depositPlayer(p, amount);
            ZerexaNations.msg(s, "已取出 " + amount + ", 国库余额 " + String.format("%.2f", n.treasury));
        } else {
            ZerexaNations.err(s, "用法: /nation bank balance|deposit <金额>|withdraw <金额>");
            return;
        }
        store().saveAsync();
    }

    private void members(CommandSender s, String[] args) {
        Model.Nation n = resolveNation(s, args, 1); if (n == null) return;
        ZerexaNations.msg(s, n.name + " 公民 (" + n.members.size() + "):");
        for (Model.Member m : n.members.values())
            s.sendMessage(Component.text("  " + m.name + " - " + roleZh(m.role), NamedTextColor.GRAY));
    }

    private void disband(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = store().nationOf(p.getUniqueId());
        if (n == null || (!n.leader.equals(p.getUniqueId()) && !plugin.isAdmin(s))) {
            ZerexaNations.err(s, "只有领袖能解散国家"); return;
        }
        if (args.length < 2 || !args[1].equalsIgnoreCase("confirm")) {
            ZerexaNations.err(s, "解散不可恢复! 确认请输入 /nation disband confirm"); return;
        }
        store().nations.remove(n.code);
        store().saveAsync();
        ZerexaNations.msg(s, "国家 " + n.name + " 已解散");
    }

    private void adminAdd(CommandSender s, String[] args) {
        if (!plugin.isAdmin(s)) { ZerexaNations.err(s, "管理员命令"); return; }
        if (args.length < 3) { ZerexaNations.err(s, "用法: /nation add <玩家> <代码>"); return; }
        Player target = plugin.onlinePlayer(args[1]);
        Model.Nation n = store().nations.get(args[2].toUpperCase());
        if (target == null || n == null) { ZerexaNations.err(s, "玩家不在线或国家不存在"); return; }
        n.members.put(target.getUniqueId(), new Model.Member(target.getUniqueId(), target.getName(),
                Model.Role.CITIZEN, System.currentTimeMillis()));
        store().saveAsync();
        ZerexaNations.msg(s, "已将 " + target.getName() + " 加入 " + n.name);
    }

    private Model.Nation leaderNation(CommandSender s, Player p) {
        Model.Nation n = store().nationOf(p.getUniqueId());
        if (n == null || (!n.leader.equals(p.getUniqueId()) && !plugin.isAdmin(s))) {
            ZerexaNations.err(s, "只有领袖能执行"); return null;
        }
        return n;
    }

    private void policy(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = leaderNation(s, p); if (n == null) return;
        if (args.length < 2) {
            ZerexaNations.msg(s, n.name + " 当前移民政策: " + n.immigrationPolicy
                    + " (OPEN 免签入境 / VISA 需签证 / CLOSED 仅公民与条约国)");
            return;
        }
        String pol = args[1].toUpperCase();
        if (!List.of("OPEN", "VISA", "CLOSED").contains(pol)) {
            ZerexaNations.err(s, "政策: OPEN|VISA|CLOSED"); return;
        }
        n.immigrationPolicy = pol;
        store().saveAsync();
        ZerexaNations.msg(s, n.name + " 移民政策已设为 " + pol);
    }

    private void tax(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = leaderNation(s, p); if (n == null) return;
        if (args.length < 2) {
            ZerexaNations.msg(s, n.name + " 当前税率: " + String.format("%.0f%%", n.taxRate * 100));
            return;
        }
        try {
            double pct = Double.parseDouble(args[1]);
            if (pct < 0 || pct > 50) { ZerexaNations.err(s, "税率 0-50 (%)"); return; }
            n.taxRate = pct / 100.0;
        } catch (Exception e) { ZerexaNations.err(s, "数值无效"); return; }
        store().saveAsync();
        ZerexaNations.msg(s, n.name + " 税率已设为 " + args[1] + "% (地铁票价等收入按此入国库)");
    }

    private void contraband(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = officerNation(s, p); if (n == null) return;
        if (args.length < 2 || args[1].equalsIgnoreCase("list")) {
            ZerexaNations.msg(s, n.name + " 海关违禁品: "
                    + (n.contraband.isEmpty() ? "无" : String.join(", ", n.contraband)));
            return;
        }
        if (args.length < 3) { ZerexaNations.err(s, "用法: /nation contraband add|remove <物品英文名>"); return; }
        String item = args[2].toUpperCase();
        if (org.bukkit.Material.matchMaterial(item) == null) {
            ZerexaNations.err(s, "物品不存在: " + item); return;
        }
        if (args[1].equalsIgnoreCase("add")) {
            if (!n.contraband.contains(item)) n.contraband.add(item);
            ZerexaNations.msg(s, "已将 " + item + " 列入违禁品, 入境携带将被海关拦截");
        } else if (args[1].equalsIgnoreCase("remove")) {
            n.contraband.remove(item);
            ZerexaNations.msg(s, "已移除违禁品 " + item);
        } else { ZerexaNations.err(s, "add|remove|list"); return; }
        store().saveAsync();
    }

    private void stats(CommandSender s, String[] args) {
        Model.Nation n = resolveNation(s, args, 1); if (n == null) return;
        long visasIssued = store().visas.stream().filter(v -> v.nation.equals(n.code)).count();
        long treaties = store().treaties.stream().filter(tr -> tr.active() && tr.involves(n.code)).count();
        ZerexaNations.msg(s, "== " + n.name + " 统计 ==");
        ZerexaNations.msg(s, "公民 " + n.members.size() + " · 国库 " + String.format("%.2f", n.treasury)
                + " · 信誉 " + String.format("%.0f", n.reputation)
                + " · 实力 " + String.format("%.0f", plugin.diplomacy.power(n)));
        ZerexaNations.msg(s, "移民政策 " + n.immigrationPolicy + " · 税率 "
                + String.format("%.0f%%", n.taxRate * 100)
                + " · 生效条约 " + treaties + " · 累计发签 " + visasIssued
                + (n.aiControlled ? " · AI国家(" + n.personality + ")" : ""));
    }

    private void aiCreate(CommandSender s, String[] args) {
        if (!plugin.isAdmin(s)) { ZerexaNations.err(s, "管理员命令"); return; }
        if (args.length < 4) {
            ZerexaNations.err(s, "用法: /nation aicreate <代码3位> <国名> <peaceful|trade|expansionist|isolationist>");
            return;
        }
        String code = args[1].toUpperCase();
        if (!code.matches("[A-Z0-9]{3}") || store().nations.containsKey(code)) {
            ZerexaNations.err(s, "代码无效或已被使用"); return;
        }
        String personality = args[3].toLowerCase();
        if (!List.of("peaceful", "trade", "expansionist", "isolationist").contains(personality)) {
            ZerexaNations.err(s, "性格: peaceful|trade|expansionist|isolationist"); return;
        }
        Model.Nation n = new Model.Nation();
        n.code = code; n.name = args[2];
        n.leader = UUID.nameUUIDFromBytes(("AI:" + code).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        n.created = System.currentTimeMillis();
        n.aiControlled = true; n.personality = personality;
        n.treasury = 1000;
        n.members.put(n.leader, new Model.Member(n.leader, "AI领袖·" + args[2],
                Model.Role.LEADER, System.currentTimeMillis()));
        store().nations.put(code, n);
        store().saveAsync();
        ZerexaNations.msg(s, "AI 国家 [" + code + "] " + n.name + " (" + personality
                + ") 已建立, 将按 " + plugin.diplomacy.mode() + " 模式自动外交");
        plugin.diplomacy.broadcast("[外交] AI 国家 " + n.name + "(" + code + ") 宣告成立。");
    }

    private void election(CommandSender s, String[] args) {
        Player p = requirePlayer(s); if (p == null) return;
        Model.Nation n = store().nationOf(p.getUniqueId());
        if (n == null) { ZerexaNations.err(s, "你尚无国籍"); return; }
        if (args.length < 2) { ZerexaNations.err(s, "/nation election start|nominate|vote|status|end"); return; }
        Model.Election e = store().elections.get(n.code);
        switch (args[1].toLowerCase()) {
            case "start" -> {
                if (!n.leader.equals(p.getUniqueId()) && !plugin.isAdmin(s)) {
                    ZerexaNations.err(s, "只有领袖能发起选举"); return;
                }
                if (e != null) { ZerexaNations.err(s, "已有进行中的选举"); return; }
                e = new Model.Election();
                e.nation = n.code; e.started = System.currentTimeMillis();
                e.ends = e.started + plugin.getConfig().getLong("election-hours", 24) * 3_600_000L;
                store().elections.put(n.code, e);
                store().saveAsync();
                plugin.diplomacy.broadcast("[选举] " + n.name + " 领袖选举开始, 公民 /nation election nominate 参选");
            }
            case "nominate" -> {
                if (e == null) { ZerexaNations.err(s, "暂无进行中的选举"); return; }
                e.candidates.put(p.getUniqueId(), p.getName());
                store().saveAsync();
                ZerexaNations.msg(s, "已参选 " + n.name + " 领袖");
            }
            case "vote" -> {
                if (e == null) { ZerexaNations.err(s, "暂无进行中的选举"); return; }
                if (args.length < 3) { ZerexaNations.err(s, "用法: /nation election vote <候选人>"); return; }
                UUID cand = null;
                for (var entry : e.candidates.entrySet())
                    if (entry.getValue().equalsIgnoreCase(args[2])) cand = entry.getKey();
                if (cand == null) { ZerexaNations.err(s, "候选人不存在, /nation election status 查看"); return; }
                e.votes.put(p.getUniqueId(), cand);
                store().saveAsync();
                ZerexaNations.msg(s, "已投票给 " + args[2]);
            }
            case "status" -> {
                if (e == null) { ZerexaNations.msg(s, "暂无进行中的选举"); return; }
                ZerexaNations.msg(s, n.name + " 选举进行中, 候选人:");
                for (var entry : e.candidates.entrySet()) {
                    long v = e.votes.values().stream().filter(c -> c.equals(entry.getKey())).count();
                    ZerexaNations.msg(s, "  " + entry.getValue() + " - " + v + " 票");
                }
            }
            case "end" -> {
                if (!n.leader.equals(p.getUniqueId()) && !plugin.isAdmin(s)) {
                    ZerexaNations.err(s, "只有领袖能结束选举"); return;
                }
                if (e == null) { ZerexaNations.err(s, "暂无进行中的选举"); return; }
                settleElection(plugin, n, e);
            }
            default -> ZerexaNations.err(s, "/nation election start|nominate|vote|status|end");
        }
    }

    public static void settleExpiredElections(ZerexaNations plugin) {
        long now = System.currentTimeMillis();
        for (Model.Election e : new ArrayList<>(plugin.store.elections.values())) {
            if (now < e.ends) continue;
            Model.Nation n = plugin.store.nations.get(e.nation);
            if (n != null) settleElection(plugin, n, e);
            else plugin.store.elections.remove(e.nation);
        }
    }

    private static void settleElection(ZerexaNations plugin, Model.Nation n, Model.Election e) {
        plugin.store.elections.remove(n.code);
        UUID winner = null; long best = -1;
        for (UUID cand : e.candidates.keySet()) {
            long v = e.votes.values().stream().filter(c -> c.equals(cand)).count();
            if (v > best) { best = v; winner = cand; }
        }
        if (winner == null || !n.members.containsKey(winner)) {
            plugin.diplomacy.broadcast("[选举] " + n.name + " 选举无人参选/当选, 领袖不变。");
            plugin.store.saveAsync();
            return;
        }
        Model.Member oldLeader = n.members.get(n.leader);
        if (oldLeader != null && oldLeader.role == Model.Role.LEADER)
            oldLeader.role = Model.Role.OFFICER;
        n.leader = winner;
        n.members.get(winner).role = Model.Role.LEADER;
        plugin.store.saveAsync();
        plugin.diplomacy.broadcast("[选举] " + e.candidates.get(winner) + " 以 " + best
                + " 票当选 " + n.name + " 新领袖!");
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command cmd,
                                      @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) return filter(List.of("list","create","info","apply","applications",
                "approve","reject","leave","kick","promote","demote","setcapital","capital",
                "bank","members","disband","policy","tax","contraband","stats","election","aicreate","gui"), args[0]);
        if (args.length == 2 && List.of("info","apply","capital","members").contains(args[0].toLowerCase()))
            return filter(new ArrayList<>(store().nations.keySet()), args[1]);
        if (args.length == 2 && args[0].equalsIgnoreCase("bank"))
            return filter(List.of("balance","deposit","withdraw"), args[1]);
        return List.of();
    }

    static List<String> filter(List<String> options, String prefix) {
        return options.stream().filter(o -> o.toLowerCase().startsWith(prefix.toLowerCase())).toList();
    }
}
