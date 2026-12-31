package net.zerexa.nations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 图形化界面: 箱子菜单。/nation、/diplomacy 无参数 (玩家) 或 gui 子命令打开。
 * 点击动作复用现有命令逻辑 (performCommand), 权限与校验与打命令一致;
 * 需要输入文字的 (创建国家/存款/电文等) 给出可点击预填的命令提示。
 */
public final class NationsGui implements Listener {
    private final ZerexaNations plugin;

    public NationsGui(ZerexaNations plugin) { this.plugin = plugin; }
    private NationsStore store() { return plugin.store; }

    // ---------- 菜单框架 ----------
    static final class Menu implements InventoryHolder {
        final Inventory inv;
        final Map<Integer, Consumer<Player>> actions = new HashMap<>();
        Menu(int size, String title) {
            inv = Bukkit.createInventory(this, size,
                    Component.text(title, NamedTextColor.DARK_AQUA)
                            .decoration(TextDecoration.ITALIC, false));
        }
        @Override public @NotNull Inventory getInventory() { return inv; }
        Menu set(int slot, ItemStack item, Consumer<Player> action) {
            inv.setItem(slot, item);
            if (action != null) actions.put(slot, action);
            return this;
        }
        void open(Player p) { p.openInventory(inv); }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        Consumer<Player> action = menu.actions.get(e.getSlot());
        if (action != null) {
            p.playSound(p.getLocation(), org.bukkit.Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
            action.accept(p);
        }
    }

    static ItemStack item(Material mat, String name, NamedTextColor color, String... lore) {
        ItemStack it = new ItemStack(mat);
        var meta = it.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        if (lore.length > 0) {
            List<Component> lines = new ArrayList<>();
            for (String l : lore)
                lines.add(Component.text(l, NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false));
            meta.lore(lines);
        }
        it.setItemMeta(meta);
        return it;
    }

    private void suggest(Player p, String label, String command) {
        p.closeInventory();
        p.sendMessage(Component.text("[国家] ", NamedTextColor.AQUA)
                .append(Component.text(label + " 点击预填命令: ", NamedTextColor.WHITE))
                .append(Component.text(command, NamedTextColor.YELLOW)
                        .clickEvent(ClickEvent.suggestCommand(command))));
    }

    private void run(Player p, String command) {
        p.closeInventory();
        p.performCommand(command);
    }

    private Menu back(Menu m, int slot, Consumer<Player> back) {
        return m.set(slot, item(Material.ARROW, "返回", NamedTextColor.YELLOW), back);
    }

    private static String date(long t) {
        return new SimpleDateFormat("yyyy-MM-dd").format(new Date(t));
    }

    private static String policyZh(String policy) {
        return switch (policy == null ? "VISA" : policy) {
            case "OPEN" -> "开放 (免签入境)";
            case "CLOSED" -> "关闭 (禁止入境)";
            default -> "签证制";
        };
    }

    private static String stateZh(Model.RelationState s) {
        return switch (s) {
            case ALLIED -> "同盟"; case FRIENDLY -> "友好"; case NEUTRAL -> "中立";
            case TENSE -> "紧张"; case EMBARGO -> "制裁中"; case WAR -> "战争";
        };
    }

    private static Material woolFor(String code) {
        Material[] wools = {Material.RED_WOOL, Material.BLUE_WOOL, Material.GREEN_WOOL,
                Material.YELLOW_WOOL, Material.PURPLE_WOOL, Material.ORANGE_WOOL,
                Material.CYAN_WOOL, Material.PINK_WOOL, Material.LIME_WOOL,
                Material.LIGHT_BLUE_WOOL, Material.MAGENTA_WOOL, Material.WHITE_WOOL};
        return wools[Math.floorMod(code.hashCode(), wools.length)];
    }

    // ---------- 主菜单 ----------
    public void openMain(Player p) {
        Model.Nation mine = store().nationOf(p.getUniqueId());
        Menu m = new Menu(54, "国家系统");
        m.set(10, item(Material.BEACON, "我的国家", NamedTextColor.GOLD,
                        mine == null ? "你尚未加入任何国家" : mine.name + " [" + mine.code + "]",
                        mine == null ? "点击浏览国家列表" : "成员/国库/政策/选举"),
                mine == null ? this::openNationList : q -> openMyNation(q, mine.code));
        m.set(12, item(Material.MAP, "国家列表", NamedTextColor.AQUA,
                        "共 " + store().nations.size() + " 个国家", "点击查看详情/申请入籍/签证"),
                this::openNationList);
        m.set(14, item(Material.WRITTEN_BOOK, "护照", NamedTextColor.GREEN,
                        "查看护照与出入境章", "签发/验证"),
                this::openPassport);
        m.set(16, item(Material.PAPER, "签证", NamedTextColor.YELLOW,
                        "我的签证", "官员: 审批签证申请"),
                this::openVisa);
        m.set(28, item(Material.GLOBE_BANNER_PATTERN, "外交", NamedTextColor.LIGHT_PURPLE,
                        "双边关系/条约/电文", "模式: " + plugin.diplomacy.mode()),
                this::openDiplomacy);
        m.set(30, item(Material.IRON_SWORD, "边境与通缉", NamedTextColor.RED,
                        "边境检查区", "通缉/禁止入境名单"),
                this::openBorder);
        m.set(32, item(Material.EMERALD, "创建国家", NamedTextColor.GREEN,
                        "成为新国家领袖"),
                q -> suggest(q, "创建国家 (代码3位):", "/nation create "));
        m.set(34, item(Material.COMPASS, "前往首都", NamedTextColor.AQUA,
                        mine == null ? "加入国家后可用" : "传送到 " + mine.name + " 首都"),
                mine == null ? null : q -> run(q, "nation capital"));
        m.set(49, item(Material.BARRIER, "关闭", NamedTextColor.RED), Player::closeInventory);
        m.open(p);
    }

    // ---------- 国家列表 / 详情 ----------
    public void openNationList(Player p) {
        List<Model.Nation> nations = new ArrayList<>(store().nations.values());
        nations.sort((a, b) -> a.code.compareTo(b.code));
        int size = Math.min(54, Math.max(27, ((nations.size() + 8) / 9) * 9 + 9));
        Menu m = new Menu(size, "国家列表 (" + nations.size() + ")");
        for (int i = 0; i < nations.size() && i < size - 9; i++) {
            Model.Nation n = nations.get(i);
            m.set(i, item(woolFor(n.code), n.name + " [" + n.code + "]", NamedTextColor.WHITE,
                            "公民 " + n.members.size() + " · 信誉 " + (int) n.reputation,
                            "移民政策: " + policyZh(n.immigrationPolicy),
                            n.aiControlled ? "AI 国家 (" + n.personality + ")" : "玩家国家",
                            "点击查看详情"),
                    q -> openNationDetail(q, n.code));
        }
        if (nations.isEmpty())
            m.set(13, item(Material.GRAY_DYE, "暂无国家", NamedTextColor.GRAY,
                    "点击主菜单「创建国家」建立第一个"), null);
        back(m, size - 5, this::openMain);
        m.open(p);
    }

    public void openNationDetail(Player p, String code) {
        Model.Nation n = store().nations.get(code);
        if (n == null) { openNationList(p); return; }
        Model.Nation mine = store().nationOf(p.getUniqueId());
        boolean citizen = n.members.containsKey(p.getUniqueId());
        Menu m = new Menu(54, n.name + " [" + n.code + "]");
        m.set(4, item(woolFor(n.code), n.name, NamedTextColor.GOLD,
                "公民 " + n.members.size() + " · 国库 " + String.format("%.1f", n.treasury),
                "信誉 " + (int) n.reputation + " · 税率 " + (int) (n.taxRate * 100) + "%",
                "移民政策: " + policyZh(n.immigrationPolicy),
                n.aiControlled ? "AI 国家 (" + n.personality + ")" : "玩家国家",
                "成立 " + date(n.created)), null);
        if (!citizen)
            m.set(20, item(Material.OAK_DOOR, "申请入籍", NamedTextColor.GREEN),
                    q -> run(q, "nation apply " + n.code));
        m.set(22, item(Material.PAPER, "申请签证", NamedTextColor.YELLOW,
                        "选择签证类型"),
                q -> openVisaApply(q, n.code));
        m.set(24, item(Material.PLAYER_HEAD, "成员列表", NamedTextColor.AQUA,
                        n.members.size() + " 人"),
                q -> openMembers(q, n.code));
        if (n.capital != null)
            m.set(29, item(Material.COMPASS, "前往首都", NamedTextColor.AQUA),
                    q -> run(q, "nation capital " + n.code));
        if (mine != null && !mine.code.equals(n.code))
            m.set(31, item(Material.GLOBE_BANNER_PATTERN, "外交关系", NamedTextColor.LIGHT_PURPLE,
                            "查看 " + mine.code + " 与 " + n.code + " 的关系/条约"),
                    q -> openRelation(q, n.code));
        m.set(33, item(Material.BOOK, "国家统计", NamedTextColor.WHITE),
                q -> run(q, "nation stats " + n.code));
        back(m, 49, this::openNationList);
        m.open(p);
    }

    public void openMembers(Player p, String code) {
        Model.Nation n = store().nations.get(code);
        if (n == null) return;
        List<Model.Member> members = new ArrayList<>(n.members.values());
        int size = Math.min(54, Math.max(27, ((members.size() + 8) / 9) * 9 + 9));
        Menu m = new Menu(size, n.name + " 成员 (" + members.size() + ")");
        boolean leader = p.getUniqueId().equals(n.leader);
        for (int i = 0; i < members.size() && i < size - 9; i++) {
            Model.Member mem = members.get(i);
            String role = switch (mem.role) {
                case LEADER -> "领袖"; case OFFICER -> "官员"; case CITIZEN -> "公民";
            };
            Consumer<Player> act = null;
            if (leader && mem.role != Model.Role.LEADER)
                act = q -> openMemberManage(q, n.code, mem);
            m.set(i, item(Material.PLAYER_HEAD, mem.name, NamedTextColor.WHITE,
                    role, "加入 " + date(mem.joined),
                    act != null ? "点击管理" : ""), act);
        }
        back(m, size - 5, q -> openNationDetail(q, code));
        m.open(p);
    }

    private void openMemberManage(Player p, String code, Model.Member mem) {
        Menu m = new Menu(27, "管理成员 " + mem.name);
        if (mem.role == Model.Role.CITIZEN)
            m.set(11, item(Material.GOLD_INGOT, "晋升官员", NamedTextColor.GOLD),
                    q -> run(q, "nation promote " + mem.name));
        else
            m.set(11, item(Material.IRON_INGOT, "降为公民", NamedTextColor.WHITE),
                    q -> run(q, "nation demote " + mem.name));
        m.set(15, item(Material.BARRIER, "开除出国", NamedTextColor.RED),
                q -> confirm(q, "开除 " + mem.name + "?", "nation kick " + mem.name,
                        qq -> openMembers(qq, code)));
        back(m, 22, q -> openMembers(q, code));
        m.open(p);
    }

    private void confirm(Player p, String title, String command, Consumer<Player> backTo) {
        Menu m = new Menu(27, title);
        m.set(11, item(Material.LIME_WOOL, "确认", NamedTextColor.GREEN),
                q -> run(q, command));
        m.set(15, item(Material.RED_WOOL, "取消", NamedTextColor.RED), backTo);
        m.open(p);
    }

    // ---------- 我的国家 ----------
    public void openMyNation(Player p, String code) {
        Model.Nation n = store().nations.get(code);
        if (n == null) { openMain(p); return; }
        boolean leader = p.getUniqueId().equals(n.leader);
        boolean officer = n.isOfficer(p.getUniqueId());
        Menu m = new Menu(54, "我的国家 · " + n.name);
        m.set(4, item(woolFor(n.code), n.name + " [" + n.code + "]", NamedTextColor.GOLD,
                "公民 " + n.members.size() + " · 国库 " + String.format("%.1f", n.treasury),
                "信誉 " + (int) n.reputation + " · 政策 " + policyZh(n.immigrationPolicy)), null);
        m.set(19, item(Material.PLAYER_HEAD, "成员", NamedTextColor.AQUA),
                q -> openMembers(q, code));
        m.set(21, item(Material.GOLD_BLOCK, "国库", NamedTextColor.GOLD,
                        "余额 " + String.format("%.1f", n.treasury)),
                q -> openBank(q, code));
        m.set(23, item(Material.COMPASS, "前往首都", NamedTextColor.AQUA),
                q -> run(q, "nation capital"));
        m.set(25, item(Material.BELL, "选举", NamedTextColor.YELLOW,
                        store().elections.containsKey(code) ? "选举进行中" : "无进行中选举"),
                q -> openElection(q, code));
        if (officer) {
            long apps = store().citizenshipApps.stream()
                    .filter(a -> a.nation.equals(code)).count();
            m.set(29, item(Material.OAK_DOOR, "入籍申请", NamedTextColor.GREEN,
                            apps + " 份待审批"),
                    q -> openCitizenshipApps(q, code));
            long vapps = store().visaApps.stream()
                    .filter(a -> a.nation.equals(code)).count();
            m.set(31, item(Material.PAPER, "签证申请", NamedTextColor.YELLOW,
                            vapps + " 份待审批"),
                    q -> openVisaApps(q, code));
            m.set(33, item(Material.CHEST, "海关违禁品", NamedTextColor.RED,
                            n.contraband.size() + " 种"),
                    q -> run(q, "nation contraband list"));
        }
        if (leader) {
            m.set(38, item(Material.LECTERN, "移民政策", NamedTextColor.WHITE,
                            "当前: " + policyZh(n.immigrationPolicy), "点击切换"),
                    q -> openPolicy(q, code));
            m.set(40, item(Material.EMERALD, "税率", NamedTextColor.GREEN,
                            "当前 " + (int) (n.taxRate * 100) + "%"),
                    q -> suggest(q, "设置税率 (0-50):", "/nation tax "));
            m.set(42, item(Material.BEACON, "设置首都", NamedTextColor.AQUA,
                            "以当前位置为首都"),
                    q -> run(q, "nation setcapital"));
        }
        if (!leader)
            m.set(44, item(Material.BARRIER, "退出国籍", NamedTextColor.RED),
                    q -> confirm(q, "退出 " + n.name + "?", "nation leave",
                            qq -> openMyNation(qq, code)));
        back(m, 49, this::openMain);
        m.open(p);
    }

    private void openBank(Player p, String code) {
        Model.Nation n = store().nations.get(code);
        Menu m = new Menu(27, "国库 · " + (n == null ? code : n.name));
        m.set(11, item(Material.GOLD_INGOT, "存入", NamedTextColor.GREEN,
                        "余额 " + (n == null ? "?" : String.format("%.1f", n.treasury))),
                q -> suggest(q, "存入国库:", "/nation bank deposit "));
        m.set(15, item(Material.IRON_INGOT, "取出 (领袖)", NamedTextColor.YELLOW),
                q -> suggest(q, "从国库取出:", "/nation bank withdraw "));
        back(m, 22, q -> openMyNation(q, code));
        m.open(p);
    }

    private void openPolicy(Player p, String code) {
        Menu m = new Menu(27, "移民政策");
        m.set(11, item(Material.LIME_WOOL, "开放 OPEN", NamedTextColor.GREEN,
                        "免签入境"), q -> run(q, "nation policy OPEN"));
        m.set(13, item(Material.YELLOW_WOOL, "签证制 VISA", NamedTextColor.YELLOW,
                        "需签证入境"), q -> run(q, "nation policy VISA"));
        m.set(15, item(Material.RED_WOOL, "关闭 CLOSED", NamedTextColor.RED,
                        "禁止外国人入境"), q -> run(q, "nation policy CLOSED"));
        back(m, 22, q -> openMyNation(q, code));
        m.open(p);
    }

    private void openCitizenshipApps(Player p, String code) {
        List<Model.Application> apps = store().citizenshipApps.stream()
                .filter(a -> a.nation.equals(code)).toList();
        Menu m = new Menu(54, "入籍申请 (" + apps.size() + ")");
        for (int i = 0; i < apps.size() && i < 45; i++) {
            Model.Application a = apps.get(i);
            m.set(i, item(Material.PLAYER_HEAD, a.playerName, NamedTextColor.WHITE,
                            "申请 " + date(a.time), "左键通过 · 右键拒绝 (点开选择)"),
                    q -> {
                        Menu d = new Menu(27, "审批 " + a.playerName);
                        d.set(11, item(Material.LIME_WOOL, "通过", NamedTextColor.GREEN),
                                qq -> run(qq, "nation approve " + a.playerName));
                        d.set(15, item(Material.RED_WOOL, "拒绝", NamedTextColor.RED),
                                qq -> run(qq, "nation reject " + a.playerName));
                        back(d, 22, qq -> openCitizenshipApps(qq, code));
                        d.open(q);
                    });
        }
        back(m, 49, q -> openMyNation(q, code));
        m.open(p);
    }

    private void openElection(Player p, String code) {
        Model.Election e = store().elections.get(code);
        Menu m = new Menu(54, "选举 · " + code);
        if (e == null) {
            m.set(13, item(Material.GRAY_DYE, "无进行中选举", NamedTextColor.GRAY), null);
            Model.Nation n = store().nations.get(code);
            if (n != null && p.getUniqueId().equals(n.leader))
                m.set(22, item(Material.BELL, "发起选举", NamedTextColor.YELLOW),
                        q -> run(q, "nation election start"));
        } else {
            m.set(4, item(Material.BELL, "选举进行中", NamedTextColor.YELLOW,
                    "截止 " + new SimpleDateFormat("MM-dd HH:mm").format(new Date(e.ends)),
                    "候选人 " + e.candidates.size() + " · 已投票 " + e.votes.size()), null);
            int slot = 18;
            for (var entry : e.candidates.entrySet()) {
                if (slot >= 45) break;
                long votes = e.votes.values().stream()
                        .filter(v -> v.equals(entry.getKey())).count();
                String name = entry.getValue();
                m.set(slot++, item(Material.PLAYER_HEAD, name, NamedTextColor.WHITE,
                                votes + " 票", "点击投票"),
                        q -> run(q, "nation election vote " + name));
            }
            m.set(47, item(Material.NAME_TAG, "参选", NamedTextColor.GREEN),
                    q -> run(q, "nation election nominate"));
            Model.Nation n = store().nations.get(code);
            if (n != null && p.getUniqueId().equals(n.leader))
                m.set(51, item(Material.BARRIER, "结束选举并计票", NamedTextColor.RED),
                        q -> confirm(q, "结束选举?", "nation election end",
                                qq -> openElection(qq, code)));
        }
        back(m, 49, q -> openMyNation(q, code));
        m.open(p);
    }

    // ---------- 护照 / 签证 ----------
    public void openPassport(Player p) {
        Menu m = new Menu(27, "护照");
        m.set(11, item(Material.WRITTEN_BOOK, "查看我的护照", NamedTextColor.GREEN,
                        "身份/签证/出入境章"),
                q -> run(q, "passport show"));
        m.set(13, item(Material.BOOK, "签发护照", NamedTextColor.AQUA,
                        "为自己签发 (需国籍)"),
                q -> run(q, "passport issue"));
        m.set(15, item(Material.SPYGLASS, "验证手中护照", NamedTextColor.YELLOW,
                        "核验签名与有效期"),
                q -> run(q, "passport verify"));
        back(m, 22, this::openMain);
        m.open(p);
    }

    public void openVisa(Player p) {
        List<Model.Visa> mine = store().visas.stream()
                .filter(v -> v.player.equals(p.getUniqueId())).toList();
        Menu m = new Menu(54, "我的签证 (" + mine.size() + ")");
        for (int i = 0; i < mine.size() && i < 45; i++) {
            Model.Visa v = mine.get(i);
            m.set(i, item(v.valid() ? Material.PAPER : Material.GRAY_DYE,
                    v.nation + " " + v.type.zh + "签证",
                    v.valid() ? NamedTextColor.GREEN : NamedTextColor.GRAY,
                    "有效期至 " + date(v.expiry),
                    v.entries < 0 ? "多次入境" : "剩余入境 " + v.entries + " 次",
                    v.valid() ? "有效" : "已失效"), null);
        }
        if (mine.isEmpty())
            m.set(13, item(Material.GRAY_DYE, "暂无签证", NamedTextColor.GRAY,
                    "在国家详情里申请"), null);
        m.set(47, item(Material.MAP, "去申请签证", NamedTextColor.YELLOW),
                this::openNationList);
        back(m, 49, this::openMain);
        m.open(p);
    }

    private void openVisaApply(Player p, String code) {
        Menu m = new Menu(27, "申请 " + code + " 签证");
        Material[] mats = {Material.SUNFLOWER, Material.IRON_PICKAXE, Material.BOOK,
                Material.OAK_DOOR, Material.GOLD_INGOT};
        Model.VisaType[] types = Model.VisaType.values();
        for (int i = 0; i < types.length; i++) {
            Model.VisaType t = types[i];
            m.set(11 + i, item(mats[i], t.zh + "签证", NamedTextColor.YELLOW,
                            "点击申请 (默认天数)"),
                    q -> run(q, "visa apply " + code + " " + t.zh));
        }
        back(m, 22, q -> openNationDetail(q, code));
        m.open(p);
    }

    private void openVisaApps(Player p, String code) {
        List<Model.Application> apps = store().visaApps.stream()
                .filter(a -> a.nation.equals(code)).toList();
        Menu m = new Menu(54, "签证申请 (" + apps.size() + ")");
        for (int i = 0; i < apps.size() && i < 45; i++) {
            Model.Application a = apps.get(i);
            m.set(i, item(Material.PLAYER_HEAD, a.playerName, NamedTextColor.WHITE,
                            (a.visaType == null ? "" : a.visaType.zh) + "签证 · " + a.days + " 天",
                            "申请 " + date(a.time), "点击审批"),
                    q -> {
                        Menu d = new Menu(27, "审批签证 " + a.playerName);
                        d.set(10, item(Material.LIME_WOOL, "通过 (单次入境)", NamedTextColor.GREEN),
                                qq -> run(qq, "visa approve " + a.playerName));
                        d.set(13, item(Material.EMERALD_BLOCK, "通过 (多次入境)", NamedTextColor.GREEN),
                                qq -> run(qq, "visa approve " + a.playerName + " multiple"));
                        d.set(16, item(Material.RED_WOOL, "拒绝", NamedTextColor.RED),
                                qq -> run(qq, "visa reject " + a.playerName));
                        back(d, 22, qq -> openVisaApps(qq, code));
                        d.open(q);
                    });
        }
        back(m, 49, q -> openMyNation(q, code));
        m.open(p);
    }

    // ---------- 外交 ----------
    public void openDiplomacy(Player p) {
        Model.Nation mine = store().nationOf(p.getUniqueId());
        Menu m = new Menu(54, "外交");
        m.set(4, item(Material.GLOBE_BANNER_PATTERN, "外交部", NamedTextColor.LIGHT_PURPLE,
                mine == null ? "你尚未加入国家" : "代表 " + mine.name + " [" + mine.code + "]",
                "决策模式: " + plugin.diplomacy.mode()), null);
        m.set(20, item(Material.MAP, "双边关系", NamedTextColor.AQUA,
                        "与各国关系评分/状态"),
                this::openRelations);
        long pending = mine == null ? 0 : store().treaties.stream()
                .filter(t -> t.to.equals(mine.code) && "PROPOSED".equals(t.status)).count();
        m.set(22, item(Material.WRITABLE_BOOK, "条约", NamedTextColor.YELLOW,
                        pending > 0 ? pending + " 份待批条约" : "条约列表/提议新条约"),
                this::openTreaties);
        long unread = mine == null ? 0 : store().dipMessages.stream()
                .filter(d -> d.to.equals(mine.code) && !d.read).count();
        m.set(24, item(Material.PAPER, "外交电文", NamedTextColor.WHITE,
                        unread > 0 ? unread + " 封未读" : "收件箱"),
                q -> run(q, "diplomacy inbox"));
        m.set(30, item(Material.GOLD_INGOT, "信誉榜", NamedTextColor.GOLD),
                q -> run(q, "diplomacy reputation"));
        m.set(32, item(Material.SPYGLASS, "外交顾问", NamedTextColor.GREEN,
                        "选择国家获取建议"),
                q -> openPickNation(q, "外交顾问", code -> run(q, "diplomacy advise " + code)));
        if (plugin.isAdmin(p)) {
            m.set(38, item(Material.REDSTONE, "外交模式", NamedTextColor.RED,
                            "当前 " + plugin.diplomacy.mode(), "algorithm/ai/off"),
                    q -> openDipMode(q));
            m.set(40, item(Material.CLOCK, "立即模拟一轮", NamedTextColor.YELLOW,
                            "AI 国家立即行动一次"),
                    q -> run(q, "diplomacy simulate"));
        }
        back(m, 49, this::openMain);
        m.open(p);
    }

    private void openDipMode(Player p) {
        Menu m = new Menu(27, "外交决策模式");
        m.set(11, item(Material.COMPARATOR, "算法 algorithm", NamedTextColor.AQUA),
                q -> run(q, "diplomacy mode algorithm"));
        m.set(13, item(Material.BEACON, "AI ai", NamedTextColor.LIGHT_PURPLE,
                        "需 config 配 api-key, 失败回退算法"),
                q -> run(q, "diplomacy mode ai"));
        m.set(15, item(Material.BARRIER, "关闭 off", NamedTextColor.RED),
                q -> run(q, "diplomacy mode off"));
        back(m, 22, this::openDiplomacy);
        m.open(p);
    }

    private void openPickNation(Player p, String title, Consumer<String> pick) {
        Model.Nation mine = store().nationOf(p.getUniqueId());
        List<Model.Nation> nations = new ArrayList<>(store().nations.values());
        nations.sort((a, b) -> a.code.compareTo(b.code));
        Menu m = new Menu(54, title + " · 选择国家");
        int slot = 0;
        for (Model.Nation n : nations) {
            if (mine != null && n.code.equals(mine.code)) continue;
            if (slot >= 45) break;
            m.set(slot++, item(woolFor(n.code), n.name + " [" + n.code + "]",
                    NamedTextColor.WHITE, n.aiControlled ? "AI 国家" : "玩家国家"),
                    q -> pick.accept(n.code));
        }
        back(m, 49, this::openDiplomacy);
        m.open(p);
    }

    public void openRelations(Player p) {
        Model.Nation mine = store().nationOf(p.getUniqueId());
        Menu m = new Menu(54, "双边关系");
        if (mine == null) {
            m.set(13, item(Material.GRAY_DYE, "加入国家后查看", NamedTextColor.GRAY), null);
        } else {
            int slot = 0;
            for (Model.Nation n : store().nations.values()) {
                if (n.code.equals(mine.code) || slot >= 45) continue;
                Model.Relation r = store().relations.get(Model.Relation.key(mine.code, n.code));
                String state = r == null ? "中立" : stateZh(r.state);
                double score = r == null ? 0 : r.score;
                m.set(slot++, item(woolFor(n.code), n.name + " [" + n.code + "]",
                                NamedTextColor.WHITE,
                                state + " · 评分 " + (int) score,
                                "点击查看详情/操作"),
                        q -> openRelation(q, n.code));
            }
        }
        back(m, 49, this::openDiplomacy);
        m.open(p);
    }

    public void openRelation(Player p, String otherCode) {
        Model.Nation mine = store().nationOf(p.getUniqueId());
        Model.Nation other = store().nations.get(otherCode);
        if (mine == null || other == null) { openDiplomacy(p); return; }
        Model.Relation r = store().relations.get(Model.Relation.key(mine.code, otherCode));
        boolean officer = mine.isOfficer(p.getUniqueId());
        Menu m = new Menu(54, mine.code + " ↔ " + otherCode);
        m.set(4, item(woolFor(otherCode), other.name + " [" + otherCode + "]",
                NamedTextColor.GOLD,
                (r == null ? "中立" : stateZh(r.state)) + " · 评分 "
                        + (int) (r == null ? 0 : r.score),
                r != null && r.state == Model.RelationState.WAR
                        ? "战绩 " + r.warKillsA + " : " + r.warKillsB : ""), null);
        int slot = 18;
        for (Model.Treaty t : store().treaties) {
            if (!t.involves(mine.code) || !t.involves(otherCode)) continue;
            if (slot >= 27) break;
            m.set(slot++, item(t.active() ? Material.WRITTEN_BOOK : Material.BOOK,
                    t.type.zh + "条约 #" + t.id, NamedTextColor.YELLOW,
                    "状态 " + t.status, "到期 " + date(t.expiry)), null);
        }
        if (officer) {
            m.set(29, item(Material.WRITABLE_BOOK, "提议条约", NamedTextColor.GREEN),
                    q -> openPropose(q, otherCode));
            m.set(31, item(Material.PAPER, "发送外交电文", NamedTextColor.WHITE),
                    q -> suggest(q, "外交电文:", "/diplomacy message " + otherCode + " "));
            boolean war = r != null && r.state == Model.RelationState.WAR;
            boolean embargo = r != null && r.state == Model.RelationState.EMBARGO;
            if (war)
                m.set(38, item(Material.WHITE_BANNER, "议和", NamedTextColor.GREEN),
                        q -> confirm(q, "与 " + otherCode + " 议和?",
                                "diplomacy peace " + otherCode,
                                qq -> openRelation(qq, otherCode)));
            else
                m.set(38, item(Material.IRON_SWORD, "宣战", NamedTextColor.RED),
                        q -> confirm(q, "向 " + otherCode + " 宣战?",
                                "diplomacy war " + otherCode,
                                qq -> openRelation(qq, otherCode)));
            if (embargo)
                m.set(40, item(Material.EMERALD, "解除制裁", NamedTextColor.GREEN),
                        q -> run(q, "diplomacy lift " + otherCode));
            else if (!war)
                m.set(40, item(Material.BARRIER, "制裁", NamedTextColor.RED,
                                "对方公民票价加倍"),
                        q -> confirm(q, "制裁 " + otherCode + "?",
                                "diplomacy embargo " + otherCode,
                                qq -> openRelation(qq, otherCode)));
        }
        back(m, 49, this::openRelations);
        m.open(p);
    }

    private void openPropose(Player p, String otherCode) {
        Menu m = new Menu(27, "向 " + otherCode + " 提议条约");
        Material[] mats = {Material.SHIELD, Material.WHITE_BANNER, Material.EMERALD,
                Material.PAPER, Material.OAK_DOOR};
        Model.TreatyType[] types = Model.TreatyType.values();
        for (int i = 0; i < types.length; i++) {
            Model.TreatyType t = types[i];
            m.set(11 + i, item(mats[i], t.zh, NamedTextColor.YELLOW, "点击提议"),
                    q -> run(q, "diplomacy propose " + otherCode + " " + t.zh));
        }
        back(m, 22, q -> openRelation(q, otherCode));
        m.open(p);
    }

    public void openTreaties(Player p) {
        Model.Nation mine = store().nationOf(p.getUniqueId());
        Menu m = new Menu(54, "条约");
        if (mine != null) {
            List<Model.Treaty> list = store().treaties.stream()
                    .filter(t -> t.involves(mine.code)).toList();
            for (int i = 0; i < list.size() && i < 36; i++) {
                Model.Treaty t = list.get(i);
                boolean pendingMine = "PROPOSED".equals(t.status) && t.to.equals(mine.code);
                m.set(i, item(pendingMine ? Material.WRITABLE_BOOK
                                : t.active() ? Material.WRITTEN_BOOK : Material.BOOK,
                        "#" + t.id + " " + t.type.zh + " " + t.from + "↔" + t.to,
                        pendingMine ? NamedTextColor.YELLOW : NamedTextColor.WHITE,
                        "状态 " + t.status, "到期 " + date(t.expiry),
                        pendingMine ? "点击审批" : t.active() ? "点击可撕约" : ""),
                        pendingMine ? q -> {
                            Menu d = new Menu(27, "审批条约 #" + t.id);
                            d.set(11, item(Material.LIME_WOOL, "接受", NamedTextColor.GREEN),
                                    qq -> run(qq, "diplomacy accept " + t.id));
                            d.set(15, item(Material.RED_WOOL, "拒绝", NamedTextColor.RED),
                                    qq -> run(qq, "diplomacy reject " + t.id));
                            back(d, 22, this::openTreaties);
                            d.open(q);
                        } : t.active() && mine.isOfficer(p.getUniqueId()) ? q ->
                            confirm(q, "撕毁条约 #" + t.id + "? (扣信誉)",
                                    "diplomacy break " + t.id, this::openTreaties)
                        : null);
            }
            m.set(47, item(Material.WRITABLE_BOOK, "提议新条约", NamedTextColor.GREEN),
                    q -> openPickNation(q, "提议条约", code -> openPropose(q, code)));
        }
        back(m, 49, this::openDiplomacy);
        m.open(p);
    }

    // ---------- 边境 ----------
    public void openBorder(Player p) {
        Menu m = new Menu(54, "边境与通缉");
        m.set(20, item(Material.IRON_BARS, "边境检查区", NamedTextColor.AQUA,
                        store().zones.size() + " 个区域"),
                q -> {
                    Menu z = new Menu(54, "边境检查区");
                    int slot = 0;
                    for (Model.BorderZone zone : store().zones.values()) {
                        if (slot >= 45) break;
                        z.set(slot++, item(Material.IRON_BARS, zone.name,
                                NamedTextColor.WHITE,
                                "国家 " + zone.nation + " · " + zone.mode,
                                zone.world + " " + zone.minX + "," + zone.minZ
                                        + " ~ " + zone.maxX + "," + zone.maxZ), null);
                    }
                    back(z, 49, this::openBorder);
                    z.open(q);
                });
        long wanted = store().wanted.stream().filter(Model.WantedEntry::active).count();
        m.set(22, item(Material.BARRIER, "通缉/禁止入境名单", NamedTextColor.RED,
                        wanted + " 人"),
                q -> {
                    Menu w = new Menu(54, "通缉名单");
                    int slot = 0;
                    for (Model.WantedEntry e : store().wanted) {
                        if (!e.active() || slot >= 45) continue;
                        w.set(slot++, item(Material.PLAYER_HEAD, e.playerName,
                                NamedTextColor.RED,
                                "国家 " + e.nation,
                                e.reason == null ? "" : e.reason,
                                e.expiry == 0 ? "永久" : "至 " + date(e.expiry)), null);
                    }
                    back(w, 49, this::openBorder);
                    w.open(q);
                });
        m.set(24, item(Material.BLAZE_ROD, "领取选区工具", NamedTextColor.YELLOW,
                        "官员: 划定边境区"),
                q -> run(q, "border wand"));
        back(m, 49, this::openMain);
        m.open(p);
    }
}
