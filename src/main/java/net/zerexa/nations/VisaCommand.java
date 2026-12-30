package net.zerexa.nations;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.text.SimpleDateFormat;
import java.util.*;

public final class VisaCommand implements CommandExecutor, TabCompleter {
    private final ZerexaNations plugin;
    public VisaCommand(ZerexaNations plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) { list(sender); return true; }
        switch (args[0].toLowerCase()) {
            case "apply" -> apply(sender, args);
            case "approve" -> decide(sender, args, true);
            case "reject" -> decide(sender, args, false);
            case "list" -> list(sender);
            case "applications", "apps" -> applications(sender);
            case "revoke" -> revoke(sender, args);
            case "help" -> {
                ZerexaNations.msg(sender, "/visa apply <国家代码> <类型> [天数] - 申请签证 (类型: 旅游/工作/留学/居留/外交)");
                ZerexaNations.msg(sender, "/visa applications - 待审批签证申请 (官员)");
                ZerexaNations.msg(sender, "/visa approve|reject <玩家> [single|multiple] - 审批 (官员)");
                ZerexaNations.msg(sender, "/visa list - 我的签证");
                ZerexaNations.msg(sender, "/visa revoke <玩家> - 吊销签证 (官员)");
            }
            default -> ZerexaNations.err(sender, "未知子命令, /visa help");
        }
        return true;
    }

    private void apply(CommandSender s, String[] args) {
        if (!(s instanceof Player p)) { ZerexaNations.err(s, "只能由玩家执行"); return; }
        if (args.length < 3) { ZerexaNations.err(s, "用法: /visa apply <国家代码> <类型> [天数]"); return; }
        Model.Nation n = plugin.store.nations.get(args[1].toUpperCase());
        if (n == null) { ZerexaNations.err(s, "国家不存在: " + args[1]); return; }
        if (n.members.containsKey(p.getUniqueId())) { ZerexaNations.err(s, "你是该国公民, 无需签证"); return; }
        Model.VisaType type = Model.VisaType.parse(args[2]);
        if (type == null) { ZerexaNations.err(s, "签证类型: 旅游/工作/留学/居留/外交"); return; }
        int days = plugin.getConfig().getInt("visa-default-days", 30);
        if (args.length > 3) {
            try { days = Integer.parseInt(args[3]); } catch (Exception e) {
                ZerexaNations.err(s, "天数无效"); return;
            }
        }
        days = Math.max(1, Math.min(days, plugin.getConfig().getInt("visa-max-days", 365)));
        for (Model.Application a : plugin.store.visaApps)
            if (a.player.equals(p.getUniqueId()) && a.nation.equals(n.code)) {
                ZerexaNations.err(s, "你已有待审批的该国签证申请"); return;
            }
        Model.Application a = new Model.Application();
        a.player = p.getUniqueId(); a.playerName = p.getName(); a.nation = n.code;
        a.visaType = type; a.days = days; a.time = System.currentTimeMillis();
        plugin.store.visaApps.add(a);
        plugin.store.saveAsync();
        ZerexaNations.msg(s, "已向 " + n.name + " 申请 " + type.zh + "签证 (" + days + " 天), 等待审批");
        for (Model.Member m : n.members.values()) {
            if (m.role == Model.Role.CITIZEN) continue;
            Player online = plugin.getServer().getPlayer(m.uuid);
            if (online != null) ZerexaNations.msg(online, p.getName() + " 申请 " + n.name + " "
                    + type.zh + "签证, /visa approve " + p.getName() + " 批准");
        }
    }

    private void applications(CommandSender s) {
        if (!(s instanceof Player p)) return;
        boolean any = false;
        for (Model.Application a : plugin.store.visaApps) {
            Model.Nation n = plugin.store.nations.get(a.nation);
            if (n == null || !(n.isOfficer(p.getUniqueId()) || plugin.isAdmin(s))) continue;
            any = true;
            ZerexaNations.msg(s, a.playerName + " 申请 [" + n.code + "] " + a.visaType.zh
                    + "签 " + a.days + " 天  (/visa approve " + a.playerName + ")");
        }
        if (!any) ZerexaNations.msg(s, "暂无待审批签证申请");
    }

    private void decide(CommandSender s, String[] args, boolean approve) {
        if (!(s instanceof Player p)) { ZerexaNations.err(s, "只能由玩家执行"); return; }
        if (args.length < 2) { ZerexaNations.err(s, "用法: /visa approve|reject <玩家> [single|multiple]"); return; }
        Model.Application target = null;
        for (Model.Application a : plugin.store.visaApps) {
            if (!a.playerName.equalsIgnoreCase(args[1])) continue;
            Model.Nation n = plugin.store.nations.get(a.nation);
            if (n != null && (n.isOfficer(p.getUniqueId()) || plugin.isAdmin(s))) { target = a; break; }
        }
        if (target == null) { ZerexaNations.err(s, "未找到该玩家的签证申请 (或无审批权限)"); return; }
        Model.Nation n = plugin.store.nations.get(target.nation);
        plugin.store.visaApps.remove(target);
        if (approve) {
            boolean multiple = args.length > 2 && args[2].equalsIgnoreCase("multiple");
            Model.Visa v = new Model.Visa();
            v.id = "V" + target.nation + System.currentTimeMillis() % 100_000_000;
            v.player = target.player; v.playerName = target.playerName; v.nation = target.nation;
            v.type = target.visaType; v.issued = System.currentTimeMillis();
            v.expiry = v.issued + target.days * 86_400_000L;
            v.entries = multiple ? -1 : 1;
            plugin.store.visas.add(v);
            ZerexaNations.msg(s, "已批准 " + target.playerName + " 的 " + n.name + " " + v.type.zh
                    + "签证 (" + target.days + " 天, " + (multiple ? "多次入境" : "单次入境") + ")");
            Player online = plugin.getServer().getPlayer(target.player);
            if (online != null) ZerexaNations.msg(online, "你的 " + n.name + " " + v.type.zh + "签证已批准");
        } else {
            ZerexaNations.msg(s, "已拒绝 " + target.playerName + " 的签证申请");
        }
        plugin.store.saveAsync();
    }

    private void list(CommandSender s) {
        if (!(s instanceof Player p)) { ZerexaNations.err(s, "只能由玩家执行"); return; }
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd");
        boolean any = false;
        for (Model.Visa v : plugin.store.visas) {
            if (!v.player.equals(p.getUniqueId())) continue;
            any = true;
            Model.Nation n = plugin.store.nations.get(v.nation);
            ZerexaNations.msg(s, (n != null ? n.name : v.nation) + " " + v.type.zh + "签 · "
                    + (v.valid() ? "有效至 " + df.format(new Date(v.expiry))
                        + (v.entries < 0 ? " · 多次入境" : " · 余 " + v.entries + " 次") : "已失效"));
        }
        if (!any) ZerexaNations.msg(s, "你暂无签证, /visa apply <代码> <类型> 申请");
    }

    private void revoke(CommandSender s, String[] args) {
        if (!(s instanceof Player p)) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /visa revoke <玩家>"); return; }
        int removed = 0;
        Iterator<Model.Visa> it = plugin.store.visas.iterator();
        while (it.hasNext()) {
            Model.Visa v = it.next();
            if (!v.playerName.equalsIgnoreCase(args[1])) continue;
            Model.Nation n = plugin.store.nations.get(v.nation);
            if (n != null && (n.isOfficer(p.getUniqueId()) || plugin.isAdmin(s))) { it.remove(); removed++; }
        }
        plugin.store.saveAsync();
        ZerexaNations.msg(s, removed > 0 ? "已吊销 " + args[1] + " 的 " + removed + " 张签证"
                : "未找到可吊销的签证 (或无权限)");
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command cmd,
                                      @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) return NationCommand.filter(
                List.of("apply", "approve", "reject", "list", "applications", "revoke", "help"), args[0]);
        if (args.length == 2 && args[0].equalsIgnoreCase("apply"))
            return NationCommand.filter(new ArrayList<>(plugin.store.nations.keySet()), args[1]);
        if (args.length == 3 && args[0].equalsIgnoreCase("apply"))
            return NationCommand.filter(List.of("旅游", "工作", "留学", "居留", "外交"), args[2]);
        return List.of();
    }
}
