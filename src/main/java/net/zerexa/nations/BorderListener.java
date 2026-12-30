package net.zerexa.nations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BorderListener implements Listener {
    private final ZerexaNations plugin;
    private final Map<String, Long> denyCooldown = new ConcurrentHashMap<>();

    public BorderListener(ZerexaNations plugin) { this.plugin = plugin; }

    /** 边境区通行检查。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom(), to = event.getTo();
        if (to == null) return;
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ() && from.getWorld() == to.getWorld()) return;
        if (plugin.store.zones.isEmpty()) return;
        Player p = event.getPlayer();
        if (p.hasPermission("zerexa.nations.border.bypass")) return;
        if (plugin.getConfig().getBoolean("border-bypass-creative", true)
                && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) return;

        for (Model.BorderZone z : plugin.store.zones.values()) {
            boolean wasIn = z.contains(from);
            boolean isIn = z.contains(to);
            if (wasIn == isIn) continue;
            Model.Nation n = plugin.store.nations.get(z.nation);
            String nationName = n != null ? n.name : z.nation;
            if (isIn && (z.mode.equals("ENTRY") || z.mode.equals("BOTH"))) {
                // 海关违禁品检查
                if (n != null && !n.contraband.isEmpty() && !n.members.containsKey(p.getUniqueId())) {
                    String found = null;
                    for (var item : p.getInventory().getContents()) {
                        if (item != null && n.contraband.contains(item.getType().name())) {
                            found = item.getType().name();
                            if (plugin.getConfig().getBoolean("customs-confiscate", false))
                                item.setAmount(0);
                            break;
                        }
                    }
                    if (found != null) {
                        event.setTo(from);
                        p.sendMessage(Component.text("[海关] ", NamedTextColor.RED).append(Component.text(
                                "携带违禁品 " + found + ", " + nationName + " 海关拒绝入境"
                                        + (plugin.getConfig().getBoolean("customs-confiscate", false)
                                            ? " 并已没收" : ""), NamedTextColor.WHITE)));
                        return;
                    }
                }
                NationsAPI.EntryResult r = NationsAPI.instance().recordEntry(
                        p.getUniqueId(), z.nation, "border:" + z.name);
                if (r == NationsAPI.EntryResult.DENIED || r == NationsAPI.EntryResult.UNKNOWN_NATION
                        || r == NationsAPI.EntryResult.BANNED || r == NationsAPI.EntryResult.WAR) {
                    event.setTo(from);
                    p.setVelocity(p.getVelocity().multiply(0));
                    String key = p.getUniqueId() + ":" + z.name;
                    long now = System.currentTimeMillis();
                    if (now - denyCooldown.getOrDefault(key, 0L)
                            > plugin.getConfig().getLong("border-deny-cooldown-ms", 3000)) {
                        denyCooldown.put(key, now);
                        String why = switch (r) {
                            case BANNED -> "你已被 " + nationName + " 列入禁止入境名单";
                            case WAR -> nationName + " 与你所在国家处于战争状态, 边境关闭";
                            default -> "你无权进入 " + nationName + ": 需该国国籍或有效签证 (/visa apply "
                                    + z.nation + " 旅游)";
                        };
                        p.sendMessage(Component.text("[边检] ", NamedTextColor.RED)
                                .append(Component.text(why, NamedTextColor.WHITE)));
                        if (r == NationsAPI.EntryResult.BANNED && n != null) {
                            for (Model.Member m : n.members.values()) {
                                if (m.role == Model.Role.CITIZEN) continue;
                                Player officer = plugin.getServer().getPlayer(m.uuid);
                                if (officer != null) ZerexaNations.msg(officer,
                                        "[边检警报] 通缉人员 " + p.getName() + " 试图进入 " + nationName);
                            }
                        }
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.6f);
                    }
                    return;
                }
                p.sendMessage(Component.text("[边检] ", NamedTextColor.GREEN).append(Component.text(
                        "欢迎进入 " + nationName + switch (r) {
                            case VISA -> " (签证入境, 已盖章)";
                            case TREATY -> " (条约免签入境)";
                            case OPEN -> " (免签入境)";
                            default -> "";
                        },
                        NamedTextColor.WHITE)));
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.4f);
            } else if (!isIn && (z.mode.equals("EXIT") || z.mode.equals("BOTH"))) {
                NationsAPI.instance().recordExit(p.getUniqueId(), z.nation, "border:" + z.name);
                p.sendMessage(Component.text("[边检] ", NamedTextColor.YELLOW).append(Component.text(
                        "已离开 " + nationName + ", 一路顺风", NamedTextColor.WHITE)));
            }
        }
    }

    /** 战争击杀记分。 */
    @EventHandler(ignoreCancelled = true)
    public void onDeath(org.bukkit.event.entity.PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null) return;
        Model.Nation kn = plugin.store.nationOf(killer.getUniqueId());
        Model.Nation vn = plugin.store.nationOf(victim.getUniqueId());
        if (kn == null || vn == null || kn.code.equals(vn.code)) return;
        Model.Relation r = plugin.store.relation(kn.code, vn.code);
        if (r.state != Model.RelationState.WAR) return;
        if (r.a.equals(kn.code)) r.warKillsA++; else r.warKillsB++;
        plugin.store.saveAsync();
        plugin.diplomacy.broadcast("[战报] " + kn.name + " 击杀 " + vn.name + " 公民 "
                + victim.getName() + " (战绩 " + r.warKillsA + ":" + r.warKillsB + ")");
    }

    /** 选区工具 + 右键护照查看。 */
    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player p = event.getPlayer();
        var item = p.getInventory().getItemInMainHand();
        // 右键护照
        if ((event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)
                && plugin.passportItem.parse(item) != null) {
            event.setCancelled(true);
            p.performCommand("passport show");
            return;
        }
        // 选区工具
        if (item.getType() != Material.BLAZE_ROD || event.getClickedBlock() == null) return;
        if (!item.hasItemMeta() || item.getItemMeta().displayName() == null) return;
        String name = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                .plainText().serialize(item.getItemMeta().displayName());
        if (!name.contains("边境选区工具")) return;
        event.setCancelled(true);
        Location[] sel = BorderCommand.SELECTIONS.computeIfAbsent(p.getUniqueId(), k -> new Location[2]);
        Location loc = event.getClickedBlock().getLocation();
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            sel[0] = loc;
            ZerexaNations.msg(p, "点1: " + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ());
        } else if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            sel[1] = loc;
            ZerexaNations.msg(p, "点2: " + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ());
        }
    }

    /** 官员潜行右键玩家 = 边检。 */
    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player officer = event.getPlayer();
        if (!officer.isSneaking() || !(event.getRightClicked() instanceof Player target)) return;
        Model.Nation n = plugin.store.nationOf(officer.getUniqueId());
        if (!plugin.isAdmin(officer) && (n == null || !n.isOfficer(officer.getUniqueId()))) return;
        event.setCancelled(true);
        new BorderCommand(plugin).inspectPlayer(officer, target);
    }
}
