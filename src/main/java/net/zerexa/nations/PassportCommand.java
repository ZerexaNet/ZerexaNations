package net.zerexa.nations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.text.SimpleDateFormat;
import java.util.*;

public final class PassportCommand implements CommandExecutor, TabCompleter {
    private final ZerexaNations plugin;
    public PassportCommand(ZerexaNations plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) { show(sender, null); return true; }
        switch (args[0].toLowerCase()) {
            case "issue" -> issue(sender, args);
            case "show" -> show(sender, args.length > 1 ? args[1] : null);
            case "verify" -> verify(sender);
            case "help" -> {
                ZerexaNations.msg(sender, "/passport issue [玩家] - 签发护照 (官员可为他人签发)");
                ZerexaNations.msg(sender, "/passport show [玩家] - 查看护照与出入境章");
                ZerexaNations.msg(sender, "/passport verify - 验证手中护照真伪");
            }
            default -> ZerexaNations.err(sender, "未知子命令, /passport help");
        }
        return true;
    }

    private void issue(CommandSender s, String[] args) {
        if (!(s instanceof Player issuer)) { ZerexaNations.err(s, "只能由玩家执行"); return; }
        Player target = issuer;
        if (args.length > 1) {
            target = plugin.onlinePlayer(args[1]);
            if (target == null) { ZerexaNations.err(s, "玩家不在线: " + args[1]); return; }
        }
        Model.Nation n = plugin.store.nationOf(target.getUniqueId());
        if (n == null) { ZerexaNations.err(s, target.getName() + " 尚无国籍, 不能签发护照"); return; }
        if (!target.equals(issuer) && !n.isOfficer(issuer.getUniqueId()) && !plugin.isAdmin(s)) {
            ZerexaNations.err(s, "只有该国官员能为他人签发护照"); return;
        }
        double fee = plugin.getConfig().getDouble("passport-fee", 10);
        if (!plugin.charge(target, fee, "护照签发费")) return;
        n.treasury += fee;
        long now = System.currentTimeMillis();
        long days = plugin.getConfig().getLong("passport-valid-days", 365);
        Model.PassportRecord p = new Model.PassportRecord();
        p.id = n.code + String.format("%08d", Math.abs(new Random().nextInt(100_000_000)));
        p.holder = target.getUniqueId(); p.holderName = target.getName(); p.nation = n.code;
        p.issued = now; p.expiry = now + days * 86_400_000L;
        plugin.store.passports.put(p.holder, p);
        plugin.store.saveAsync();
        ItemStack item = plugin.passportItem.create(p, n);
        Player recipient = target;
        var leftover = recipient.getInventory().addItem(item);
        leftover.values().forEach(i -> recipient.getWorld().dropItemNaturally(recipient.getLocation(), i));
        ZerexaNations.msg(s, "已为 " + target.getName() + " 签发 " + n.name + " 护照 " + p.id
                + " (旧护照同时失效)");
        if (!target.equals(issuer)) ZerexaNations.msg(target, "你已领取 " + n.name + " 护照");
    }

    private void show(CommandSender s, String targetName) {
        if (!(s instanceof Player viewer)) { ZerexaNations.err(s, "只能由玩家执行"); return; }
        Player target = viewer;
        if (targetName != null && !targetName.equalsIgnoreCase(viewer.getName())) {
            target = plugin.onlinePlayer(targetName);
            if (target == null) { ZerexaNations.err(s, "玩家不在线"); return; }
            Model.Nation vn = plugin.store.nationOf(viewer.getUniqueId());
            if (!plugin.isAdmin(s) && (vn == null || !vn.isOfficer(viewer.getUniqueId()))) {
                ZerexaNations.err(s, "只有官员能查看他人护照, 边检请用 /border inspect <玩家>"); return;
            }
        }
        Model.PassportRecord p = plugin.store.passports.get(target.getUniqueId());
        Model.Nation n = plugin.store.nationOf(target.getUniqueId());
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        Inventory inv = Bukkit.createInventory(null, 27,
                Component.text("护照 · " + target.getName(), NamedTextColor.GOLD));
        if (p != null) {
            Model.Nation pn = plugin.store.nations.get(p.nation);
            inv.setItem(4, plugin.passportItem.create(p, pn != null ? pn : n));
        } else {
            inv.setItem(4, infoItem(Material.PAPER, "无护照记录", List.of("使用 /passport issue 签发")));
        }
        inv.setItem(11, infoItem(Material.PLAYER_HEAD, "身份", List.of(
                "姓名: " + target.getName(),
                "国籍: " + (n != null ? n.name + " (" + n.code + ")" : "无国籍"),
                "身份: " + (n != null && n.members.get(target.getUniqueId()) != null
                        ? NationCommand.roleZh(n.members.get(target.getUniqueId()).role) : "-"))));
        List<String> visaLines = new ArrayList<>();
        for (Model.Visa v : plugin.store.visas) {
            if (!v.player.equals(target.getUniqueId())) continue;
            Model.Nation vn = plugin.store.nations.get(v.nation);
            visaLines.add((vn != null ? vn.name : v.nation) + " " + v.type.zh + "签 · "
                    + (v.valid() ? "有效至 " + df.format(new Date(v.expiry))
                            + (v.entries < 0 ? " · 多次" : " · 余 " + v.entries + " 次") : "已失效"));
        }
        inv.setItem(13, infoItem(Material.MAP, "签证 (" + visaLines.size() + ")",
                visaLines.isEmpty() ? List.of("无签证记录") : visaLines));
        List<Model.Stamp> stamps = plugin.store.stamps.getOrDefault(target.getUniqueId(), List.of());
        List<String> stampLines = new ArrayList<>();
        for (int i = stamps.size() - 1; i >= 0 && stampLines.size() < 10; i--) {
            Model.Stamp st = stamps.get(i);
            Model.Nation sn = plugin.store.nations.get(st.nation);
            stampLines.add(df.format(new Date(st.time)) + " " + (sn != null ? sn.name : st.nation)
                    + " " + ("ENTRY".equals(st.kind) ? "入境" : "出境") + " (" + st.zone + ")");
        }
        inv.setItem(15, infoItem(Material.INK_SAC, "出入境章 (" + stamps.size() + ")",
                stampLines.isEmpty() ? List.of("暂无记录") : stampLines));
        viewer.openInventory(inv);
    }

    static ItemStack infoItem(Material mat, String name, List<String> lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.WHITE)
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        meta.lore(lore.stream().map(l -> Component.text(l, NamedTextColor.GRAY)
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)).toList());
        item.setItemMeta(meta);
        return item;
    }

    private void verify(CommandSender s) {
        if (!(s instanceof Player p)) { ZerexaNations.err(s, "只能由玩家执行"); return; }
        PassportItem.Parsed parsed = plugin.passportItem.parse(p.getInventory().getItemInMainHand());
        if (parsed == null) { ZerexaNations.err(s, "主手不是护照"); return; }
        reportVerify(s, parsed, p.getUniqueId());
    }

    /** 边检共用: 报告一本护照的核验结果, 返回是否有效。 */
    public boolean reportVerify(CommandSender s, PassportItem.Parsed parsed, UUID expectedHolder) {
        Model.Nation n = plugin.store.nations.get(parsed.nation());
        Model.PassportRecord rec = plugin.store.passports.get(parsed.holder());
        boolean ok = true;
        if (!parsed.signatureOk()) { ZerexaNations.err(s, "护照签名无效: 伪造或被篡改!"); ok = false; }
        if (!parsed.holder().equals(expectedHolder)) { ZerexaNations.err(s, "持照人与本人不符!"); ok = false; }
        if (System.currentTimeMillis() >= parsed.expiry()) { ZerexaNations.err(s, "护照已过期"); ok = false; }
        if (rec == null || !rec.id.equals(parsed.id())) { ZerexaNations.err(s, "护照已被注销/换发, 本册失效"); ok = false; }
        if (n == null || !n.members.containsKey(parsed.holder())) {
            ZerexaNations.err(s, "持照人已非 " + parsed.nation() + " 公民"); ok = false;
        }
        if (ok) ZerexaNations.msg(s, "护照核验通过: " + (n != null ? n.name : parsed.nation())
                + " · " + parsed.id());
        return ok;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command cmd,
                                      @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) return NationCommand.filter(List.of("issue", "show", "verify", "help"), args[0]);
        return List.of();
    }
}
