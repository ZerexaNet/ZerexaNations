package net.zerexa.nations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** 护照物品: PDC 存数据 + 服务端密钥签名, 防伪造/篡改。 */
public final class PassportItem {
    private final ZerexaNations plugin;
    private final NamespacedKey kId, kHolder, kNation, kIssued, kExpiry, kSig;

    public PassportItem(ZerexaNations plugin) {
        this.plugin = plugin;
        kId = new NamespacedKey(plugin, "passport_id");
        kHolder = new NamespacedKey(plugin, "passport_holder");
        kNation = new NamespacedKey(plugin, "passport_nation");
        kIssued = new NamespacedKey(plugin, "passport_issued");
        kExpiry = new NamespacedKey(plugin, "passport_expiry");
        kSig = new NamespacedKey(plugin, "passport_sig");
    }

    public String sign(String id, UUID holder, String nation, long issued, long expiry) {
        try {
            String raw = plugin.passportSecret() + "|" + id + "|" + holder + "|" + nation + "|" + issued + "|" + expiry;
            byte[] h = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public ItemStack create(Model.PassportRecord p, Model.Nation nation) {
        ItemStack item = new ItemStack(Material.WRITTEN_BOOK);
        ItemMeta meta = item.getItemMeta();
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd");
        meta.displayName(Component.text("护照 · " + nation.name, NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                line("持照人: " + p.holderName),
                line("国籍: " + nation.name + " (" + nation.code + ")"),
                line("护照号: " + p.id),
                line("签发: " + df.format(new Date(p.issued))),
                line("有效期至: " + df.format(new Date(p.expiry))),
                Component.text("右键查看 · 边检时出示", NamedTextColor.DARK_GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
        var pdc = meta.getPersistentDataContainer();
        pdc.set(kId, PersistentDataType.STRING, p.id);
        pdc.set(kHolder, PersistentDataType.STRING, p.holder.toString());
        pdc.set(kNation, PersistentDataType.STRING, p.nation);
        pdc.set(kIssued, PersistentDataType.LONG, p.issued);
        pdc.set(kExpiry, PersistentDataType.LONG, p.expiry);
        pdc.set(kSig, PersistentDataType.STRING, sign(p.id, p.holder, p.nation, p.issued, p.expiry));
        item.setItemMeta(meta);
        return item;
    }

    private static Component line(String s) {
        return Component.text(s, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
    }

    public record Parsed(String id, UUID holder, String nation, long issued, long expiry, boolean signatureOk) {}

    /** 解析并验签; 不是护照物品返回 null。 */
    public Parsed parse(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        var pdc = item.getItemMeta().getPersistentDataContainer();
        String id = pdc.get(kId, PersistentDataType.STRING);
        if (id == null) return null;
        try {
            UUID holder = UUID.fromString(pdc.get(kHolder, PersistentDataType.STRING));
            String nation = pdc.get(kNation, PersistentDataType.STRING);
            long issued = pdc.getOrDefault(kIssued, PersistentDataType.LONG, 0L);
            long expiry = pdc.getOrDefault(kExpiry, PersistentDataType.LONG, 0L);
            String sig = pdc.get(kSig, PersistentDataType.STRING);
            boolean ok = sign(id, holder, nation, issued, expiry).equals(sig);
            return new Parsed(id, holder, nation, issued, expiry, ok);
        } catch (Exception e) { return null; }
    }
}
