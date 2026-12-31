package net.zerexa.nations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.security.SecureRandom;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ZerexaNations extends JavaPlugin {
    public NationsStore store;
    public PassportItem passportItem;
    public DiplomacyEngine diplomacy;
    public NationsGui gui;
    private Economy economy;
    private String secret;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        secret = getConfig().getString("passport-secret", "");
        if (secret == null || secret.isBlank()) {
            byte[] b = new byte[24];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            secret = sb.toString();
            getConfig().set("passport-secret", secret);
            saveConfig();
            getLogger().info("已生成护照签名密钥并写入 config.yml (请勿泄露)");
        }
        store = new NationsStore(this);
        store.load();
        passportItem = new PassportItem(this);
        if (getServer().getPluginManager().getPlugin("Vault") != null) {
            RegisteredServiceProvider<Economy> rsp =
                    getServer().getServicesManager().getRegistration(Economy.class);
            if (rsp != null) economy = rsp.getProvider();
        }
        getLogger().info("经济系统: " + (economy != null ? economy.getName() : "未找到 Vault 经济, 收费功能将跳过"));

        NationCommand nationCmd = new NationCommand(this);
        getCommand("nation").setExecutor(nationCmd);
        getCommand("nation").setTabCompleter(nationCmd);
        PassportCommand passportCmd = new PassportCommand(this);
        getCommand("passport").setExecutor(passportCmd);
        getCommand("passport").setTabCompleter(passportCmd);
        VisaCommand visaCmd = new VisaCommand(this);
        getCommand("visa").setExecutor(visaCmd);
        getCommand("visa").setTabCompleter(visaCmd);
        BorderCommand borderCmd = new BorderCommand(this);
        getCommand("border").setExecutor(borderCmd);
        getCommand("border").setTabCompleter(borderCmd);

        DiplomacyCommand dipCmd = new DiplomacyCommand(this);
        getCommand("diplomacy").setExecutor(dipCmd);
        getCommand("diplomacy").setTabCompleter(dipCmd);
        diplomacy = new DiplomacyEngine(this);
        getServer().getPluginManager().registerEvents(new BorderListener(this), this);
        gui = new NationsGui(this);
        getServer().getPluginManager().registerEvents(gui, this);
        new NationsAPI(this);
        // AI 国家定期外交 + 选举到期结算
        long intervalMin = getConfig().getLong("diplomacy.ai-nation-interval-minutes", 30);
        if (intervalMin > 0) {
            getServer().getGlobalRegionScheduler().runAtFixedRate(this, task -> {
                diplomacy.runAiNationsOnce();
                NationCommand.settleExpiredElections(this);
            }, intervalMin * 60 * 20L, intervalMin * 60 * 20L);
        }
        getLogger().info("ZerexaNations 已启用: " + store.nations.size() + " 个国家, "
                + store.zones.size() + " 个边境区, 外交模式 " + diplomacy.mode());
    }

    @Override
    public void onDisable() {
        NationsAPI.shutdown();
        if (store != null) store.saveSync();
    }

    public String passportSecret() { return secret; }
    public Economy economy() {
        if (economy == null && getServer().getPluginManager().getPlugin("Vault") != null) {
            RegisteredServiceProvider<Economy> rsp =
                    getServer().getServicesManager().getRegistration(Economy.class);
            if (rsp != null) economy = rsp.getProvider();
        }
        return economy;
    }

    /** 扣费; 无经济系统或金额<=0 时视为成功。 */
    public boolean charge(Player player, double amount, String reason) {
        if (amount <= 0 || economy() == null) return true;
        if (!economy.has(player, amount)) {
            err(player, "余额不足: 需要 " + amount + " (" + reason + "), 当前 " + economy.getBalance(player));
            return false;
        }
        economy.withdrawPlayer(player, amount);
        return true;
    }

    public Model.Visa findValidVisa(UUID player, String nationCode) {
        for (Model.Visa v : store.visas)
            if (v.player.equals(player) && v.nation.equals(nationCode) && v.valid()) return v;
        return null;
    }

    public void addStamp(UUID player, String nation, String kind, String zone) {
        List<Model.Stamp> list = store.stamps.computeIfAbsent(player, k -> new CopyOnWriteArrayList<>());
        list.add(new Model.Stamp(nation, System.currentTimeMillis(), kind, zone));
        while (list.size() > 50) list.remove(0);
        store.saveAsync();
    }

    public boolean isAdmin(CommandSender sender) {
        return sender.hasPermission("zerexa.nations.admin");
    }

    public Player onlinePlayer(String name) {
        for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().equalsIgnoreCase(name)) return p;
        return null;
    }

    public static void msg(CommandSender to, String text) {
        to.sendMessage(Component.text("[国家] ", NamedTextColor.GOLD)
                .append(Component.text(text, NamedTextColor.WHITE)));
    }

    public static void err(CommandSender to, String text) {
        to.sendMessage(Component.text("[国家] ", NamedTextColor.GOLD)
                .append(Component.text(text, NamedTextColor.RED)));
    }

    public static NamedTextColor colorOf(Model.Nation n) {
        NamedTextColor c = NamedTextColor.NAMES.value(n.color.toLowerCase());
        return c != null ? c : NamedTextColor.GOLD;
    }
}
