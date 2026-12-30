package net.zerexa.nations;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.bukkit.entity.Player;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * 外交引擎: 双边关系/条约/信誉, 以及 AI 国家的决策。
 * 决策模式由 config diplomacy.mode 选择: algorithm (规则算法) / ai (OpenAI 兼容接口) / off。
 * AI 调用失败或未配置 key 时自动回退算法, 不中断游戏。
 */
public final class DiplomacyEngine {
    private final ZerexaNations plugin;
    private final Random random = new Random();

    public DiplomacyEngine(ZerexaNations plugin) { this.plugin = plugin; }
    private NationsStore store() { return plugin.store; }

    public String mode() {
        return plugin.getConfig().getString("diplomacy.mode", "algorithm").toLowerCase();
    }

    public double power(Model.Nation n) {
        return n.members.size() * 10 + Math.min(200, n.treasury / 50.0) + n.reputation;
    }

    public void adjustScore(String a, String b, double delta) {
        Model.Relation r = store().relation(a, b);
        r.score = Math.max(-100, Math.min(100, r.score + delta));
        if (r.state != Model.RelationState.WAR && r.state != Model.RelationState.EMBARGO) {
            r.state = r.score >= 60 ? Model.RelationState.ALLIED
                    : r.score >= 25 ? Model.RelationState.FRIENDLY
                    : r.score <= -50 ? Model.RelationState.TENSE
                    : Model.RelationState.NEUTRAL;
        }
    }

    public void adjustReputation(Model.Nation n, double delta) {
        n.reputation = Math.max(0, Math.min(100, n.reputation + delta));
    }

    public void sendMessage(String from, String to, String text) {
        Model.DiplomaticMessage d = new Model.DiplomaticMessage();
        d.id = "M" + Long.toString(System.currentTimeMillis(), 36)
                + random.nextInt(1000);
        d.from = from; d.to = to; d.text = text; d.time = System.currentTimeMillis();
        store().dipMessages.add(d);
        Model.Nation target = store().nations.get(to);
        Model.Nation sender = store().nations.get(from);
        if (target != null) {
            for (Model.Member m : target.members.values()) {
                if (m.role == Model.Role.CITIZEN) continue;
                Player online = plugin.getServer().getPlayer(m.uuid);
                if (online != null) ZerexaNations.msg(online, "[外交电文] "
                        + (sender != null ? sender.name : from) + ": " + text
                        + " (/diplomacy inbox)");
            }
        }
        store().saveAsync();
    }

    public Model.Treaty propose(String from, String to, Model.TreatyType type, int days, String message) {
        Model.Treaty tr = new Model.Treaty();
        tr.id = "T" + Long.toString(System.currentTimeMillis(), 36) + random.nextInt(1000);
        tr.from = from; tr.to = to; tr.type = type; tr.status = "PROPOSED";
        tr.proposed = System.currentTimeMillis();
        tr.expiry = tr.proposed + Math.max(1, days) * 86_400_000L;
        tr.message = message == null ? "" : message;
        store().treaties.add(tr);
        store().saveAsync();
        Model.Nation fn = store().nations.get(from), tn = store().nations.get(to);
        sendMessage(from, to, (fn != null ? fn.name : from) + " 提议签署《" + type.zh
                + "》条约 (" + days + " 天), 编号 " + tr.id
                + ", 请用 /diplomacy accept " + tr.id + " 接受或 reject 拒绝。"
                + (tr.message.isBlank() ? "" : " 附言: " + tr.message));
        // AI 国家自动评估回复
        if (tn != null && tn.aiControlled && !"off".equals(mode())) {
            decideOnProposal(tn, tr);
        }
        return tr;
    }

    public void accept(Model.Treaty tr) {
        tr.status = "ACTIVE";
        adjustScore(tr.from, tr.to, 15);
        Model.Nation a = store().nations.get(tr.from), b = store().nations.get(tr.to);
        if (a != null) adjustReputation(a, 1);
        if (b != null) adjustReputation(b, 1);
        store().saveAsync();
        sendMessage(tr.to, tr.from, "已接受《" + tr.type.zh + "》条约 " + tr.id + ", 即日起生效。");
    }

    public void reject(Model.Treaty tr, String reason) {
        tr.status = "REJECTED";
        adjustScore(tr.from, tr.to, -5);
        store().saveAsync();
        sendMessage(tr.to, tr.from, "拒绝《" + tr.type.zh + "》条约提议 " + tr.id
                + (reason == null || reason.isBlank() ? "。" : ": " + reason));
    }

    public void breakTreaty(Model.Treaty tr, String breaker) {
        tr.status = "BROKEN";
        adjustScore(tr.from, tr.to, -30);
        Model.Nation bn = store().nations.get(breaker);
        if (bn != null) adjustReputation(bn, -10);
        store().saveAsync();
        sendMessage(breaker, tr.other(breaker), "单方面撕毁《" + tr.type.zh + "》条约 " + tr.id + "。");
    }

    public void declareWar(String from, String to) {
        Model.Relation r = store().relation(from, to);
        r.state = Model.RelationState.WAR; r.since = System.currentTimeMillis();
        r.score = -100; r.warKillsA = 0; r.warKillsB = 0;
        Model.Nation fn = store().nations.get(from);
        if (fn != null) adjustReputation(fn, -5);
        store().saveAsync();
        broadcast("[战争] " + nameOf(from) + " 向 " + nameOf(to) + " 宣战!");
        sendMessage(from, to, nameOf(from) + " 正式向贵国宣战。");
    }

    public void makePeace(String from, String to) {
        Model.Relation r = store().relation(from, to);
        r.state = Model.RelationState.TENSE; r.score = -40;
        store().saveAsync();
        broadcast("[和平] " + nameOf(from) + " 与 " + nameOf(to) + " 停战议和。");
        sendMessage(from, to, nameOf(from) + " 提议并确认停战, 战争状态解除。");
    }

    public void embargo(String from, String to, boolean lift) {
        Model.Relation r = store().relation(from, to);
        if (lift) {
            if (r.state == Model.RelationState.EMBARGO) r.state = Model.RelationState.TENSE;
            adjustScore(from, to, 10);
            sendMessage(from, to, nameOf(from) + " 解除对贵国的制裁。");
        } else {
            r.state = Model.RelationState.EMBARGO;
            adjustScore(from, to, -20);
            broadcast("[制裁] " + nameOf(from) + " 对 " + nameOf(to) + " 实施制裁。");
            sendMessage(from, to, nameOf(from) + " 对贵国实施经济制裁: 贵国公民票价加倍, 贸易协定冻结。");
        }
        store().saveAsync();
    }

    public String nameOf(String code) {
        Model.Nation n = store().nations.get(code);
        return n != null ? n.name + "(" + code + ")" : code;
    }

    public void broadcast(String text) {
        plugin.getServer().broadcast(net.kyori.adventure.text.Component.text(
                text, net.kyori.adventure.text.format.NamedTextColor.YELLOW));
    }

    // ---------- 决策: 算法 ----------

    /** 算法评估是否接受条约提议, 返回 [接受?, 理由]。 */
    public Object[] algorithmEvaluate(Model.Nation self, Model.Treaty tr) {
        Model.Nation other = store().nations.get(tr.from);
        Model.Relation r = store().relation(self.code, tr.from);
        double score = r.score * 0.6 + (other != null ? other.reputation - 50 : 0) * 0.5;
        switch (self.personality) {
            case "peaceful" -> score += 25;
            case "trade" -> score += tr.type == Model.TreatyType.TRADE
                    || tr.type == Model.TreatyType.VISA_FREE ? 35 : 10;
            case "expansionist" -> score += tr.type == Model.TreatyType.ALLIANCE ? 15 : -10;
            case "isolationist" -> score -= 35;
            default -> { }
        }
        if (r.state == Model.RelationState.WAR) score -= 80;
        boolean accept = score >= 0;
        return new Object[]{accept, "综合评估分 " + String.format("%.0f", score)
                + " (关系 " + String.format("%.0f", r.score) + ", 对方信誉 "
                + (other != null ? String.format("%.0f", other.reputation) : "?")
                + ", 本国性格 " + self.personality + ")"};
    }

    public record Decision(String action, Model.TreatyType treatyType, String message) {}

    /** 算法为 AI 国家生成一步外交行动。 */
    public Decision algorithmDecide(Model.Nation self, Model.Nation other) {
        Model.Relation r = store().relation(self.code, other.code);
        double powerRatio = power(self) / Math.max(1, power(other));
        if (r.state == Model.RelationState.WAR) {
            if (powerRatio < 0.7 || random.nextDouble() < 0.3)
                return new Decision("PEACE", null, "战争消耗巨大, 我方提议停战议和。");
            return new Decision("MESSAGE", null, "我方将继续战斗, 直至贵国投降。");
        }
        switch (self.personality) {
            case "expansionist" -> {
                if (r.score < -30 && powerRatio > 1.8
                        && !store().hasActiveTreaty(self.code, other.code, Model.TreatyType.NON_AGGRESSION)
                        && !store().hasActiveTreaty(self.code, other.code, Model.TreatyType.ALLIANCE))
                    return new Decision("WAR", null, "贵国的挑衅已不可容忍。");
                if (r.score < 0 && random.nextDouble() < 0.4)
                    return new Decision("EMBARGO", null, "贵国必须为其行为付出代价。");
            }
            case "isolationist" -> {
                if (random.nextDouble() < 0.8) return new Decision("NONE", null, "");
                return new Decision("MESSAGE", null, "我国奉行不结盟政策, 望互不干涉。");
            }
            case "trade" -> {
                if (!store().hasActiveTreaty(self.code, other.code, Model.TreatyType.TRADE)
                        && r.score > -20)
                    return new Decision("PROPOSE", Model.TreatyType.TRADE,
                            "贸易互惠, 共同繁荣, 望贵国签署贸易协定。");
                if (!store().hasActiveTreaty(self.code, other.code, Model.TreatyType.VISA_FREE)
                        && r.score > 10)
                    return new Decision("PROPOSE", Model.TreatyType.VISA_FREE,
                            "人员往来便利化, 提议签证互免。");
            }
            default -> { // peaceful
                if (!store().hasActiveTreaty(self.code, other.code, Model.TreatyType.NON_AGGRESSION)
                        && r.score > -40)
                    return new Decision("PROPOSE", Model.TreatyType.NON_AGGRESSION,
                            "和平共处, 提议互不侵犯条约。");
                if (r.score > 40 && !store().hasActiveTreaty(self.code, other.code, Model.TreatyType.ALLIANCE))
                    return new Decision("PROPOSE", Model.TreatyType.ALLIANCE,
                            "两国友谊深厚, 提议结为同盟。");
            }
        }
        if (random.nextDouble() < 0.3)
            return new Decision("MESSAGE", null, "愿两国关系持续向好发展。");
        return new Decision("NONE", null, "");
    }

    // ---------- 决策: AI (OpenAI 兼容接口) ----------

    public boolean aiConfigured() {
        String key = plugin.getConfig().getString("diplomacy.ai.api-key", "");
        return key != null && !key.isBlank();
    }

    private String nationBrief(Model.Nation n) {
        return n.name + "(" + n.code + ") 公民" + n.members.size() + "人 国库"
                + String.format("%.0f", n.treasury) + " 信誉" + String.format("%.0f", n.reputation)
                + " 移民政策" + n.immigrationPolicy
                + (n.aiControlled ? " 性格" + n.personality : " 玩家国家");
    }

    /** 调用 AI 生成决策 JSON; 失败返回 null (调用方回退算法)。 */
    public CompletableFuture<Decision> aiDecide(Model.Nation self, Model.Nation other, String situation) {
        String baseUrl = plugin.getConfig().getString("diplomacy.ai.base-url", "https://api.openai.com/v1");
        String apiKey = plugin.getConfig().getString("diplomacy.ai.api-key", "");
        String model = plugin.getConfig().getString("diplomacy.ai.model", "gpt-4o-mini");
        int timeout = plugin.getConfig().getInt("diplomacy.ai.timeout-seconds", 30);
        Model.Relation r = store().relation(self.code, other.code);
        String prompt = "你是一个 Minecraft 国家服务器中 AI 国家的外交决策者, 只输出 JSON, 不要其他文字。\n"
                + "本国: " + nationBrief(self) + "\n对方: " + nationBrief(other)
                + "\n双边关系: " + r.state + " 评分" + String.format("%.0f", r.score)
                + "\n局势: " + situation
                + "\n可选行动 action: PROPOSE(提议条约, 需 treatyType: ALLIANCE/NON_AGGRESSION/TRADE/VISA_FREE/FREE_MOVEMENT)"
                + "/WAR(宣战)/PEACE(议和)/EMBARGO(制裁)/MESSAGE(发外交电文)/NONE(无行动)"
                + "\n输出格式: {\"action\":\"...\",\"treatyType\":\"...\",\"message\":\"中文外交辞令, 一两句\"}";
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("temperature", 0.7);
        var messages = new com.google.gson.JsonArray();
        JsonObject msg = new JsonObject();
        msg.addProperty("role", "user");
        msg.addProperty("content", prompt);
        messages.add(msg);
        body.add("messages", messages);
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeout)).build();
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl.replaceAll("/+$", "") + "/chat/completions"))
                .timeout(Duration.ofSeconds(timeout))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(new Gson().toJson(body)))
                .build();
        return client.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenApply(resp -> {
                    try {
                        JsonObject json = new Gson().fromJson(resp.body(), JsonObject.class);
                        String content = json.getAsJsonArray("choices").get(0).getAsJsonObject()
                                .getAsJsonObject("message").get("content").getAsString();
                        int start = content.indexOf('{'), end = content.lastIndexOf('}');
                        JsonObject d = new Gson().fromJson(
                                content.substring(start, end + 1), JsonObject.class);
                        String action = d.has("action") ? d.get("action").getAsString() : "NONE";
                        Model.TreatyType type = d.has("treatyType")
                                ? Model.TreatyType.parse(d.get("treatyType").getAsString()) : null;
                        String message = d.has("message") ? d.get("message").getAsString() : "";
                        return new Decision(action.toUpperCase(), type, message);
                    } catch (Exception e) {
                        plugin.getLogger().warning("AI 外交响应解析失败, 回退算法: " + e.getMessage());
                        return null;
                    }
                })
                .exceptionally(e -> {
                    plugin.getLogger().warning("AI 外交调用失败, 回退算法: " + e.getMessage());
                    return null;
                });
    }

    /** AI 国家对条约提议的回复 (按配置模式)。 */
    public void decideOnProposal(Model.Nation self, Model.Treaty tr) {
        if ("ai".equals(mode()) && aiConfigured()) {
            aiDecide(self, store().nations.get(tr.from),
                    "对方提议签署《" + tr.type.zh + "》条约, 你决定接受还是拒绝。"
                            + "若接受 action=ACCEPT, 拒绝 action=REJECT, message 写回复辞令。")
                    .thenAccept(d -> plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                        if (!"PROPOSED".equals(tr.status)) return;
                        if (d != null && "ACCEPT".equals(d.action())) {
                            accept(tr);
                            if (!d.message().isBlank()) sendMessage(self.code, tr.from, d.message());
                        } else if (d != null && "REJECT".equals(d.action())) {
                            reject(tr, d.message());
                        } else {
                            Object[] eval = algorithmEvaluate(self, tr);
                            if ((Boolean) eval[0]) accept(tr); else reject(tr, (String) eval[1]);
                        }
                    }));
        } else {
            // 算法模式: 延迟数秒模拟外交流程
            plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
                if (!"PROPOSED".equals(tr.status)) return;
                Object[] eval = algorithmEvaluate(self, tr);
                if ((Boolean) eval[0]) accept(tr); else reject(tr, (String) eval[1]);
            }, 100L);
        }
    }

    /** 周期运行: 每个 AI 国家对随机一个其他国家采取一步行动。返回行动数。 */
    public int runAiNationsOnce() {
        if ("off".equals(mode())) return 0;
        int actions = 0;
        List<Model.Nation> all = new ArrayList<>(store().nations.values());
        for (Model.Nation self : all) {
            if (!self.aiControlled || all.size() < 2) continue;
            Model.Nation other = self;
            for (int tries = 0; tries < 10 && other.code.equals(self.code); tries++)
                other = all.get(random.nextInt(all.size()));
            if (other.code.equals(self.code)) continue;
            actions++;
            Model.Nation target = other;
            if ("ai".equals(mode()) && aiConfigured()) {
                aiDecide(self, target, "定期外交评估, 决定下一步行动。")
                        .thenAccept(d -> plugin.getServer().getGlobalRegionScheduler().run(plugin, task ->
                                execute(self, target, d != null ? d : algorithmDecide(self, target))));
            } else {
                execute(self, target, algorithmDecide(self, target));
            }
        }
        return actions;
    }

    private void execute(Model.Nation self, Model.Nation other, Decision d) {
        if (d == null) return;
        int days = plugin.getConfig().getInt("diplomacy.treaty-default-days", 30);
        switch (d.action()) {
            case "PROPOSE" -> {
                if (d.treatyType() != null
                        && !store().hasActiveTreaty(self.code, other.code, d.treatyType()))
                    propose(self.code, other.code, d.treatyType(), days, d.message());
            }
            case "WAR" -> {
                if (!store().hasActiveTreaty(self.code, other.code, Model.TreatyType.NON_AGGRESSION)
                        && !store().hasActiveTreaty(self.code, other.code, Model.TreatyType.ALLIANCE))
                    declareWar(self.code, other.code);
            }
            case "PEACE" -> makePeace(self.code, other.code);
            case "EMBARGO" -> embargo(self.code, other.code, false);
            case "MESSAGE" -> {
                if (!d.message().isBlank()) sendMessage(self.code, other.code, d.message());
            }
            default -> { }
        }
    }

    /** 给玩家国家的外交建议 (算法即时 / AI 异步回调)。 */
    public void advise(Model.Nation self, Model.Nation other,
                       java.util.function.Consumer<String> callback) {
        if ("ai".equals(mode()) && aiConfigured()) {
            aiDecide(self, other, "为本国领袖提供外交建议: action 写建议行动, message 写具体建议与理由。")
                    .thenAccept(d -> {
                        if (d != null) callback.accept("[AI 外交顾问] 建议行动: " + d.action()
                                + (d.treatyType() != null ? " " + d.treatyType().zh : "")
                                + "。" + d.message());
                        else callback.accept(algorithmAdvice(self, other));
                    });
        } else {
            callback.accept(algorithmAdvice(self, other));
        }
    }

    private String algorithmAdvice(Model.Nation self, Model.Nation other) {
        Model.Relation r = store().relation(self.code, other.code);
        Decision d = algorithmDecide(self, other);
        return "[算法外交顾问] 关系 " + r.state + " (" + String.format("%.0f", r.score)
                + "), 实力对比 " + String.format("%.1f", power(self) / Math.max(1, power(other)))
                + ":1, 对方信誉 " + String.format("%.0f", other.reputation)
                + "。建议: " + d.action()
                + (d.treatyType() != null ? " " + d.treatyType().zh : "")
                + (d.message().isBlank() ? "" : " - " + d.message());
    }
}
