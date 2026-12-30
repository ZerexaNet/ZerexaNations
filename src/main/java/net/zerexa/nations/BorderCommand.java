package net.zerexa.nations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.util.*;

public final class BorderCommand implements CommandExecutor, TabCompleter {
    private final ZerexaNations plugin;
    /** 选区: uuid -> [pos1, pos2] */
    public static final Map<UUID, Location[]> SELECTIONS = new HashMap<>();

    public BorderCommand(ZerexaNations plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) { help(sender); return true; }
        switch (args[0].toLowerCase()) {
            case "wand" -> wand(sender);
            case "create" -> create(sender, args);
            case "list" -> list(sender);
            case "delete" -> delete(sender, args);
            case "inspect" -> inspect(sender, args);
            case "wanted" -> wanted(sender, args);
            case "deport" -> deport(sender, args);
            case "help" -> help(sender);
            default -> ZerexaNations.err(sender, "未知子命令, /border help");
        }
        return true;
    }

    private void help(CommandSender s) {
        ZerexaNations.msg(s, "/border wand - 领取边境选区工具 (左键点1 右键点2)");
        ZerexaNations.msg(s, "/border create <名称> <国家代码> [ENTRY|EXIT|BOTH] - 创建边境检查区");
        ZerexaNations.msg(s, "/border list - 边境区列表");
        ZerexaNations.msg(s, "/border delete <名称> - 删除边境区");
        ZerexaNations.msg(s, "/border inspect <玩家> - 边检: 核验对方护照与签证 (官员)");
        ZerexaNations.msg(s, "/border wanted add|remove|list <玩家> [天数] [理由] - 通缉/禁止入境 (官员)");
        ZerexaNations.msg(s, "/border deport <玩家> [禁入天数] - 驱逐出境 (官员)");
        ZerexaNations.msg(s, "说明: 进入 ENTRY 区需该国国籍或有效签证, 否则被拦回; 官员也可潜行右键玩家直接检查");
    }

    private void wand(CommandSender s) {
        if (!(s instanceof Player p)) { ZerexaNations.err(s, "只能由玩家执行"); return; }
        if (!plugin.isAdmin(s) && plugin.store.nationOf(p.getUniqueId()) == null) {
            ZerexaNations.err(s, "先加入或创建国家"); return;
        }
        ItemStack wand = new ItemStack(Material.BLAZE_ROD);
        ItemMeta meta = wand.getItemMeta();
        meta.displayName(Component.text("边境选区工具", NamedTextColor.GOLD)
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text("左键方块设点1 · 右键方块设点2", NamedTextColor.GRAY)
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)));
        wand.setItemMeta(meta);
        p.getInventory().addItem(wand);
        ZerexaNations.msg(s, "已领取选区工具: 左键点1, 右键点2, 然后 /border create <名称> <代码>");
    }

    private void create(CommandSender s, String[] args) {
        if (!(s instanceof Player p)) { ZerexaNations.err(s, "只能由玩家执行"); return; }
        if (args.length < 3) { ZerexaNations.err(s, "用法: /border create <名称> <国家代码> [ENTRY|EXIT|BOTH]"); return; }
        Model.Nation n = plugin.store.nations.get(args[2].toUpperCase());
        if (n == null) { ZerexaNations.err(s, "国家不存在: " + args[2]); return; }
        if (!n.isOfficer(p.getUniqueId()) && !plugin.isAdmin(s)) {
            ZerexaNations.err(s, "只有该国官员能创建边境区"); return;
        }
        Location[] sel = SELECTIONS.get(p.getUniqueId());
        if (sel == null || sel[0] == null || sel[1] == null) {
            ZerexaNations.err(s, "先用 /border wand 选区 (左键点1 右键点2)"); return;
        }
        if (!sel[0].getWorld().equals(sel[1].getWorld())) { ZerexaNations.err(s, "两点不在同一世界"); return; }
        String mode = args.length > 3 ? args[3].toUpperCase() : "ENTRY";
        if (!List.of("ENTRY", "EXIT", "BOTH").contains(mode)) { ZerexaNations.err(s, "模式: ENTRY/EXIT/BOTH"); return; }
        Model.BorderZone z = new Model.BorderZone();
        z.name = args[1]; z.nation = n.code; z.world = sel[0].getWorld().getName(); z.mode = mode;
        z.minX = Math.min(sel[0].getBlockX(), sel[1].getBlockX());
        z.maxX = Math.max(sel[0].getBlockX(), sel[1].getBlockX());
        z.minY = Math.min(sel[0].getBlockY(), sel[1].getBlockY());
        z.maxY = Math.max(sel[0].getBlockY(), sel[1].getBlockY());
        z.minZ = Math.min(sel[0].getBlockZ(), sel[1].getBlockZ());
        z.maxZ = Math.max(sel[0].getBlockZ(), sel[1].getBlockZ());
        plugin.store.zones.put(z.name.toLowerCase(Locale.ROOT), z);
        plugin.store.saveAsync();
        ZerexaNations.msg(s, "边境区 " + z.name + " 已创建: " + n.name + " " + mode + " 检查, 范围 "
                + (z.maxX - z.minX + 1) + "x" + (z.maxY - z.minY + 1) + "x" + (z.maxZ - z.minZ + 1));
    }

    private void list(CommandSender s) {
        if (plugin.store.zones.isEmpty()) { ZerexaNations.msg(s, "暂无边境区"); return; }
        for (Model.BorderZone z : plugin.store.zones.values()) {
            Model.Nation n = plugin.store.nations.get(z.nation);
            ZerexaNations.msg(s, z.name + " · " + (n != null ? n.name : z.nation) + " · " + z.mode
                    + " · " + z.world + " (" + z.minX + "," + z.minY + "," + z.minZ + ")~("
                    + z.maxX + "," + z.maxY + "," + z.maxZ + ")");
        }
    }

    private void delete(CommandSender s, String[] args) {
        if (!(s instanceof Player p)) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /border delete <名称>"); return; }
        Model.BorderZone z = plugin.store.zones.get(args[1].toLowerCase(Locale.ROOT));
        if (z == null) { ZerexaNations.err(s, "边境区不存在"); return; }
        Model.Nation n = plugin.store.nations.get(z.nation);
        if ((n == null || !n.isOfficer(p.getUniqueId())) && !plugin.isAdmin(s)) {
            ZerexaNations.err(s, "只有该国官员能删除"); return;
        }
        plugin.store.zones.remove(args[1].toLowerCase(Locale.ROOT));
        plugin.store.saveAsync();
        ZerexaNations.msg(s, "边境区 " + z.name + " 已删除");
    }

    /** 边检核验, 命令与潜行右键共用。 */
    public void inspectPlayer(CommandSender officer, Player target) {
        ZerexaNations.msg(officer, "== 边检: " + target.getName() + " ==");
        Model.Nation home = plugin.store.nationOf(target.getUniqueId());
        ZerexaNations.msg(officer, "国籍: " + (home != null ? home.name + " (" + home.code + ")" : "无国籍"));
        boolean found = false;
        for (ItemStack item : target.getInventory().getContents()) {
            PassportItem.Parsed parsed = plugin.passportItem.parse(item);
            if (parsed == null) continue;
            found = true;
            new PassportCommand(plugin).reportVerify(officer, parsed, target.getUniqueId());
            break;
        }
        if (!found) ZerexaNations.err(officer, "对方未携带护照");
        boolean anyVisa = false;
        for (Model.Visa v : plugin.store.visas) {
            if (!v.player.equals(target.getUniqueId()) || !v.valid()) continue;
            anyVisa = true;
            Model.Nation vn = plugin.store.nations.get(v.nation);
            ZerexaNations.msg(officer, "有效签证: " + (vn != null ? vn.name : v.nation) + " "
                    + v.type.zh + "签" + (v.entries < 0 ? " (多次)" : " (余 " + v.entries + " 次)"));
        }
        if (!anyVisa) ZerexaNations.msg(officer, "无有效签证");
    }

    private void inspect(CommandSender s, String[] args) {
        if (!(s instanceof Player p)) { ZerexaNations.err(s, "只能由玩家执行"); return; }
        Model.Nation n = plugin.store.nationOf(p.getUniqueId());
        if (!plugin.isAdmin(s) && (n == null || !n.isOfficer(p.getUniqueId()))) {
            ZerexaNations.err(s, "只有官员能执行边检"); return;
        }
        if (args.length < 2) { ZerexaNations.err(s, "用法: /border inspect <玩家>"); return; }
        Player target = plugin.onlinePlayer(args[1]);
        if (target == null) { ZerexaNations.err(s, "玩家不在线"); return; }
        inspectPlayer(s, target);
    }

    private Model.Nation officerNation(CommandSender s) {
        if (!(s instanceof Player p)) { ZerexaNations.err(s, "只能由玩家执行"); return null; }
        Model.Nation n = plugin.store.nationOf(p.getUniqueId());
        if (!plugin.isAdmin(s) && (n == null || !n.isOfficer(p.getUniqueId()))) {
            ZerexaNations.err(s, "只有官员能执行"); return null;
        }
        return n;
    }

    private void wanted(CommandSender s, String[] args) {
        Model.Nation n = officerNation(s); if (n == null) return;
        if (args.length < 2 || args[1].equalsIgnoreCase("list")) {
            boolean any = false;
            for (Model.WantedEntry w : plugin.store.wanted) {
                if (!w.nation.equals(n.code) || !w.active()) continue;
                any = true;
                ZerexaNations.msg(s, w.playerName + " · " + w.reason
                        + (w.expiry == 0 ? " · 永久" : " · 至 " + new java.util.Date(w.expiry)));
            }
            if (!any) ZerexaNations.msg(s, n.name + " 通缉名单为空");
            return;
        }
        if (args.length < 3) { ZerexaNations.err(s, "用法: /border wanted add|remove <玩家> [天数] [理由]"); return; }
        if (args[1].equalsIgnoreCase("remove")) {
            boolean removed = plugin.store.wanted.removeIf(w ->
                    w.nation.equals(n.code) && w.playerName.equalsIgnoreCase(args[2]));
            plugin.store.saveAsync();
            ZerexaNations.msg(s, removed ? "已解除对 " + args[2] + " 的通缉" : "名单中无此人");
            return;
        }
        if (!args[1].equalsIgnoreCase("add")) { ZerexaNations.err(s, "add|remove|list"); return; }
        Player target = plugin.onlinePlayer(args[2]);
        UUID uuid; String name;
        if (target != null) { uuid = target.getUniqueId(); name = target.getName(); }
        else {
            // 离线玩家按离线 UUID 计算
            name = args[2];
            byte[] h;
            try {
                h = java.security.MessageDigest.getInstance("MD5")
                        .digest(("OfflinePlayer:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (Exception e) { throw new IllegalStateException(e); }
            h[6] = (byte) ((h[6] & 0x0f) | 0x30); h[8] = (byte) ((h[8] & 0x3f) | 0x80);
            uuid = UUID.nameUUIDFromBytes(h);
            // nameUUIDFromBytes 会重做 MD5, 改用 ByteBuffer 直接构造
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(h);
            uuid = new UUID(bb.getLong(), bb.getLong());
        }
        int days = 0;
        String reason = "禁止入境";
        if (args.length > 3) {
            try { days = Integer.parseInt(args[3]); } catch (Exception ignored) { }
        }
        if (args.length > 4) reason = String.join(" ", Arrays.copyOfRange(args, 4, args.length));
        Model.WantedEntry w = new Model.WantedEntry();
        w.player = uuid; w.playerName = name; w.nation = n.code; w.reason = reason;
        w.expiry = days > 0 ? System.currentTimeMillis() + days * 86_400_000L : 0;
        UUID targetUuid = uuid;
        plugin.store.wanted.removeIf(old -> old.nation.equals(n.code) && old.player.equals(targetUuid));
        plugin.store.wanted.add(w);
        plugin.store.saveAsync();
        ZerexaNations.msg(s, "已将 " + name + " 列入 " + n.name + " 通缉/禁入名单"
                + (days > 0 ? " (" + days + " 天)" : " (永久)") + ": " + reason);
    }

    private void deport(CommandSender s, String[] args) {
        Model.Nation n = officerNation(s); if (n == null) return;
        if (args.length < 2) { ZerexaNations.err(s, "用法: /border deport <玩家> [禁入天数]"); return; }
        Player target = plugin.onlinePlayer(args[1]);
        if (target == null) { ZerexaNations.err(s, "玩家不在线"); return; }
        if (n.members.containsKey(target.getUniqueId())) {
            ZerexaNations.err(s, "不能驱逐本国公民 (先 /nation kick)"); return;
        }
        int days = 30;
        if (args.length > 2) {
            try { days = Integer.parseInt(args[2]); } catch (Exception ignored) { }
        }
        Model.WantedEntry w = new Model.WantedEntry();
        w.player = target.getUniqueId(); w.playerName = target.getName();
        w.nation = n.code; w.reason = "驱逐出境";
        w.expiry = days > 0 ? System.currentTimeMillis() + days * 86_400_000L : 0;
        plugin.store.wanted.add(w);
        plugin.store.saveAsync();
        target.teleportAsync(target.getWorld().getSpawnLocation());
        ZerexaNations.msg(target, "你已被 " + n.name + " 驱逐出境, " + days + " 天内禁止入境");
        ZerexaNations.msg(s, "已驱逐 " + target.getName() + " 并禁入 " + days + " 天");
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command cmd,
                                      @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) return NationCommand.filter(
                List.of("wand", "create", "list", "delete", "inspect", "wanted", "deport", "help"), args[0]);
        if (args.length == 3 && args[0].equalsIgnoreCase("create"))
            return NationCommand.filter(new ArrayList<>(plugin.store.nations.keySet()), args[2]);
        if (args.length == 4 && args[0].equalsIgnoreCase("create"))
            return NationCommand.filter(List.of("ENTRY", "EXIT", "BOTH"), args[3]);
        return List.of();
    }
}
