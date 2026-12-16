package org.ymyu.relife.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.ymyu.relife.ReLife;
import org.ymyu.relife.compat.InventoryCompat;
import org.ymyu.relife.engine.AchievementDef;
import org.ymyu.relife.engine.AdditionalPoint;
import org.ymyu.relife.engine.AllocationRules;
import org.ymyu.relife.engine.BaseChara;
import org.ymyu.relife.engine.CharacterDef;
import org.ymyu.relife.engine.ConditionEvaluator;
import org.ymyu.relife.engine.GameConfig;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.engine.GameLog;
import org.ymyu.relife.engine.GameState;
import org.ymyu.relife.engine.Judges;
import org.ymyu.relife.engine.LifeRecord;
import org.ymyu.relife.engine.PickResult;
import org.ymyu.relife.engine.Prop;
import org.ymyu.relife.engine.Properties;
import org.ymyu.relife.engine.Replacement;
import org.ymyu.relife.engine.SpecialThanks;
import org.ymyu.relife.engine.Talent;
import org.ymyu.relife.engine.WeightedId;
import org.ymyu.relife.session.Mode;
import org.ymyu.relife.session.Phase;
import org.ymyu.relife.session.PlayerSession;
import org.ymyu.relife.util.TextWrap;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 百分百服务端原生容器 GUI 的渲染器：只负责展示与生成按钮动作，不承担规则结算。
 */
public final class GameGui {
    public static final int HOME_SIZE = 27;
    public static final int MODE_SIZE = 27;
    public static final int CONFIRM_SIZE = 27;
    public static final int ERROR_SIZE = 27;
    public static final int PICK_SIZE = 54;
    public static final int ALLOC_SIZE = 54;
    public static final int CHARA_SIZE = 54;
    public static final int PLAY_SIZE = 54;
    public static final int SUMMARY_SIZE = 54;
    public static final int ACHIEVEMENTS_SIZE = 54;
    public static final int THANKS_SIZE = 54;
    public static final int HISTORY_SIZE = 54;
    public static final int SUMMARY_PAGE_SIZE = 27;
    public static final int LIST_PAGE_SIZE = 36;
    private static final int[] PICK_CARD_SLOTS = {11, 12, 13, 14, 15, 20, 21, 22, 23, 24};
    private static final int[] LIST_SLOTS = {
            9, 10, 11, 12, 13, 14, 15, 16, 17,
            18, 19, 20, 21, 22, 23, 24, 25, 26,
            27, 28, 29, 30, 31, 32, 33, 34, 35
    };
    private static final int[] SUMMARY_SLOTS = {
            9, 10, 11, 12, 13, 14, 15, 16, 17,
            18, 19, 20, 21, 22, 23, 24, 25, 26,
            27, 28, 29, 30, 31, 32, 33, 34, 35
    };
    private static final int[] LIST36 = new int[36];

    static {
        for (int i = 0; i < 27; i++) {
            LIST36[i] = 9 + i;
        }
        for (int i = 27; i < 36; i++) {
            LIST36[i] = 36 + (i - 27);
        }
    }

    private final ReLife plugin;

    public GameGui(ReLife plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------
    // 打开与容器包装
    // ------------------------------------------------------------------
    public static final class Rendered {
        public final String title;
        public final int size;
        public final Map<Integer, ItemStack> items = new LinkedHashMap<>();
        public final Map<Integer, GuiAction> actions = new LinkedHashMap<>();

        Rendered(String title, int size) {
            this.title = title;
            this.size = size;
            for (int i = 0; i < size; i++) {
                items.put(i, ItemBuilder.item(Material.GRAY_STAINED_GLASS_PANE, "§8·"));
            }
        }

        public void set(int slot, ItemStack item, GuiAction action) {
            if (slot < 0 || slot >= size) {
                return;
            }
            items.put(slot, item);
            if (action == null) {
                actions.remove(slot);
            } else {
                actions.put(slot, action);
            }
        }
    }

    public Rendered render(PlayerSession s) {
        if (s.confirmKind != null) {
            return renderConfirm(s);
        }
        return switch (s.phase) {
            case HOME -> renderHome(s);
            case MODE -> renderMode(s);
            case CHARA -> renderChara(s);
            case PICK -> renderPick(s);
            case ALLOC -> renderAlloc(s);
            case PLAY -> renderPlay(s);
            case SUMMARY -> renderSummary(s);
            case ACHIEVEMENTS -> renderAchievements(s);
            case THANKS -> renderThanks(s);
            case HISTORY -> renderHistory(s);
            case ERROR -> renderError(s);
        };
    }

    public void open(Player player, PlayerSession session) {
        Rendered rendered = render(session);
        GuiHolder holder = new GuiHolder(player.getUniqueId(), rendered.actions);
        Inventory inventory = Bukkit.createInventory(holder, rendered.size, rendered.title);
        holder.setInventory(inventory);
        for (Map.Entry<Integer, ItemStack> e : rendered.items.entrySet()) {
            inventory.setItem(e.getKey(), e.getValue());
        }
        deactivateCurrentHolder(player);
        player.openInventory(inventory);
    }

    /** 让旧容器触发的 Close 事件成为内部切换，而不是“玩家关闭界面”。 */
    public void deactivateCurrentHolder(Player player) {
        try {
            Inventory top = InventoryCompat.topInventory(player);
            if (top != null && top.getHolder() instanceof GuiHolder old) {
                old.deactivate();
            }
        } catch (RuntimeException ignored) {
            // 玩家离线或容器已变化，无需处理
        }
    }

    public GuiHolder currentHolder(Player player) {
        try {
            Inventory top = InventoryCompat.topInventory(player);
            if (top != null && top.getHolder() instanceof GuiHolder h
                    && h.owner().equals(player.getUniqueId())) {
                return h;
            }
        } catch (RuntimeException ignored) {
            // 离线/容器尚未打开
        }
        return null;
    }

    /** 强制关闭本插件容器（不再触发暂停提示）。 */
    public void closeInventory(Player player) {
        deactivateCurrentHolder(player);
        try {
            Inventory top = InventoryCompat.topInventory(player);
            if (top != null && top.getHolder() instanceof GuiHolder) {
                player.closeInventory();
            }
        } catch (RuntimeException ignored) {
        }
    }

    // ------------------------------------------------------------------
    // 主菜单 / 模式 / 确认
    // ------------------------------------------------------------------
    private Rendered renderHome(PlayerSession s) {
        GameConfig cfg = config();
        Rendered r = new Rendered("§8ReLife §7· 人生重开", HOME_SIZE);
        r.set(4, ItemBuilder.item(Material.NETHER_STAR, "§d§l人生重开模拟器",
                List.of("§7这垃圾人生一秒也不想待了",
                        "§7已重开 §f" + s.profile.times + " §7次 §8· §7已达成成就 §f" + s.profile.achievements.size() + " §7个",
                        "§8ReLife · Spigot 1.20.1 移植版"), false), null);
        boolean unlocked = s.isFeaturesUnlocked(cfg.featuresUnlockRuns());
        ItemStack start = ItemBuilder.item(Material.EXPERIENCE_BOTTLE, "§a§l立即重开",
                List.of("§7开启一次全新的人生。",
                        "§7经典模式：十连抽天赋 · 自由分配属性。",
                        cfg.modeUnlockRuns() <= 0 || s.profile.times >= cfg.modeUnlockRuns()
                                ? "§6现已可以选择经典模式或名人模式。"
                                : "§8再完成 " + (cfg.modeUnlockRuns() - s.profile.times) + " 局解锁名人模式。"), true);
        if (!unlocked) {
            r.set(13, start, GuiAction.of(GuiAction.Type.HOME_START));
            return r;
        }
        r.set(10, start, GuiAction.of(GuiAction.Type.HOME_START));
        r.set(12, ItemBuilder.item(Material.NETHER_STAR, "§6§l成就与统计",
                List.of("§7查看轮回次数、收集进度与全部成就。",
                        "§7已达成 §f" + s.profile.achievements.size() + " §7/ §f" + data().achievementList().size()), false),
                GuiAction.of(GuiAction.Type.HOME_ACHIEVEMENTS));
        r.set(14, ItemBuilder.item(Material.BOOK, "§b§l感谢",
                List.of("§7查看原项目的特别鸣谢名单。"), false),
                GuiAction.of(GuiAction.Type.HOME_THANKS));
        r.set(16, ItemBuilder.item(Material.CLOCK, "§e§l人生档案",
                List.of("§7回顾已经结算的人生。",
                        "§7已保存 §f" + s.history.size() + " §7条档案"), false),
                GuiAction.of(GuiAction.Type.HOME_HISTORY));
        return r;
    }

    private Rendered renderMode(PlayerSession s) {
        GameConfig cfg = config();
        Rendered r = new Rendered("§8ReLife §7· 选择模式", MODE_SIZE);
        r.set(4, ItemBuilder.item(Material.COMPASS, "§e§l选择这一世的起点",
                List.of("§7这是第 §f" + (s.profile.times + 1) + " §7次重开。",
                        "§7两种模式共享同一份成就、图鉴与属性纪录。"), false), null);
        r.set(11, ItemBuilder.item(Material.BOOK, "§a§l经典模式",
                List.of("§7" + cfg.talentPullCount() + " 连抽天赋，从抽到的天赋中选择 " + cfg.minTalentPicks() + " 个。",
                        "§7基础属性点自由分配。",
                        "§7结算时可在本局天赋中锁定至多 " + cfg.lockLimit() + " 个。",
                        "§a点击开始经典模式"), true),
                GuiAction.of(GuiAction.Type.MODE_CLASSIC));
        r.set(15, ItemBuilder.item(Material.NAME_TAG, "§6§l名人模式",
                List.of("§7前世古代名人，重开到了现代。",
                        "§7每次从 " + cfg.charaPullCount() + " 名角色中选择，或继续重抽。",
                        "§7角色自带属性与天赋；只能分配天赋额外点数。",
                        "§6点击开始名人模式"), true),
                GuiAction.of(GuiAction.Type.MODE_CELEBRITY));
        r.set(22, ItemBuilder.item(Material.ARROW, "§7返回主菜单",
                List.of("§8回到主菜单，不消耗任何次数。"), false),
                GuiAction.of(GuiAction.Type.BACK_HOME));
        return r;
    }

    private Rendered renderConfirm(PlayerSession s) {
        Rendered r = new Rendered("§8ReLife §7· 确认", CONFIRM_SIZE);
        String hint;
        if (s.phase == Phase.PLAY) {
            hint = s.gameState != null && s.gameState.life < 1
                    ? "本次人生已经结束但尚未总结；放弃后不会计入轮回、不会解锁任何成就。"
                    : "当前人生仍在进行；放弃后本次属性、事件与天赋选择都会丢失，且不会计入轮回。";
        } else if (s.phase == Phase.ALLOC || s.phase == Phase.PICK) {
            hint = "当前正在准备新人生；放弃后已抽取/已选择的天赋会作废，不会消耗重开次数。";
        } else {
            hint = "当前进行中的人生进度将从暂存中移除，已结算的档案、图鉴与历史不受影响。";
        }
        r.set(13, ItemBuilder.item(Material.PAPER, "§e§l放弃当前进度？",
                wrap("§7", hint), false), null);
        r.set(11, ItemBuilder.item(Material.RED_CONCRETE, "§c§l确认放弃",
                List.of("§7返回主菜单，丢弃当前未结算进度。"), true),
                GuiAction.of(GuiAction.Type.CONFIRM_YES));
        r.set(15, ItemBuilder.item(Material.LIME_CONCRETE, "§a§l继续当前人生",
                List.of("§7关闭确认，回到刚才的界面。"), true),
                GuiAction.of(GuiAction.Type.CONFIRM_NO));
        return r;
    }

    private Rendered renderError(PlayerSession s) {
        Rendered r = new Rendered("§8ReLife §7· 状态异常", ERROR_SIZE);
        List<String> lore = new ArrayList<>();
        lore.add("§7年龄推进时没有找到可用事件，引擎已回滚本次推进。");
        lore.addAll(wrap("§c", s.errorMessage == null ? "未知错误" : s.errorMessage));
        lore.add("§7可按当前状态强制结算，避免本局无法完成。");
        r.set(4, ItemBuilder.item(Material.PAPER, "§c§l命运之书缺了一页", lore, false), null);
        r.set(11, ItemBuilder.item(Material.LIME_CONCRETE, "§a§l重试下一年",
                List.of("§7回到当前人生，再次尝试推进。"), false),
                GuiAction.of(GuiAction.Type.ERROR_RETRY));
        r.set(13, ItemBuilder.item(Material.GOLD_INGOT, "§6§l按当前状态结算",
                List.of("§7跳过无法推进的年份，直接计算人生总结。",
                        "§7这是对参考实现异常分支的修复选项，正常游玩不会出现。"), true),
                GuiAction.of(GuiAction.Type.ERROR_SUMMARY));
        r.set(15, ItemBuilder.item(Material.RED_CONCRETE, "§c§l返回主菜单",
                List.of("§7放弃本次人生并回到主菜单。"), false),
                GuiAction.of(GuiAction.Type.ERROR_MENU));
        return r;
    }

    // ------------------------------------------------------------------
    // 天赋抽取
    // ------------------------------------------------------------------
    private Rendered renderPick(PlayerSession s) {
        GameConfig cfg = config();
        GameData data = data();
        Rendered r = new Rendered("§8ReLife §7· 天赋十连抽", PICK_SIZE);
        boolean drawn = !s.pulledTalents.isEmpty();
        List<String> info = new ArrayList<>();
        if (!drawn) {
            info.add("§7点击下方「十连抽」抽取本世天赋。");
            info.add("§7每次重开只有一次抽取机会，不能重抽。");
            info.add("§7抽到 " + cfg.talentPullCount() + " 个天赋后，选择 " + pickRangeText(cfg) + "。");
        } else {
            info.add("§7从抽到的天赋中选择 §f" + pickRangeText(cfg) + "§7。");
            info.add("§7已选：§a" + s.pickedOrder.size() + " §7个 §8· §7最多 §f" + cfg.maxTalentPicks() + " §7个");
            info.add("§7互斥天赋不能同时选择；再次点击可取消。");
        }
        info.add("§8紫色概率倍率：×" + (Judges.judge("times", s.profile.times) + 1)
                + " §8· 橙色概率倍率：×" + (Judges.judge("achievements", s.profile.achievements.size()) + 1));
        r.set(4, ItemBuilder.item(Material.NETHER_STAR, drawn ? "§e§l选择你的天赋" : "§e§l天赋十连抽", info, false), null);

        if (!drawn) {
            r.set(22, ItemBuilder.item(Material.NETHER_STAR, "§6§l" + cfg.talentPullCount() + " 连抽！",
                    List.of("§7抽取 " + cfg.talentPullCount() + " 个天赋（包含已锁定的天赋）。",
                            "§7抽到什么，这一世就用什么。", "§e点击开始抽取"), true),
                    GuiAction.of(GuiAction.Type.PICK_DRAW));
            r.set(45, ItemBuilder.item(Material.ARROW, "§7返回主菜单",
                    List.of("§8放弃本次重开，不消耗次数。"), false),
                    GuiAction.of(GuiAction.Type.PICK_BACK));
            return r;
        }

        int limit = Math.min(10, s.pulledTalents.size());
        for (int i = 0; i < limit; i++) {
            Integer id = s.pulledTalents.get(i);
            Talent t = data.talent(id);
            if (t == null) {
                r.set(PICK_CARD_SLOTS[i], ItemBuilder.item(Material.BARRIER, "§c未知天赋 #" + id, null, false), null);
                continue;
            }
            boolean selected = s.pickedOrder.contains(id);
            List<String> lore = new ArrayList<>();
            lore.add("§7稀有度：" + gradeColor(t.grade()) + gradeName(t.grade()));
            lore.addAll(wrap("§7", t.description()));
            if (s.profile.locked.contains(id)) {
                lore.add("§8上局锁定天赋 · 本局必得");
            }
            lore.add(selected ? "§a已选择 · 点击取消" : "§e点击选择");
            r.set(PICK_CARD_SLOTS[i],
                    ItemBuilder.item(gradeMaterial(t.grade()),
                            (selected ? "§a[已选] " : "") + gradeColor(t.grade()) + t.name(), lore, selected),
                    selected ? GuiAction.index(GuiAction.Type.PICK_TALENT, id)
                            : GuiAction.index(GuiAction.Type.PICK_TALENT, id));
        }

        int count = s.pickedOrder.size();
        boolean enabled = count >= cfg.minTalentPicks() && count <= cfg.maxTalentPicks();
        r.set(45, ItemBuilder.item(Material.ARROW, "§7返回主菜单",
                List.of("§7放弃本次重开（会先确认）。"), false),
                GuiAction.of(GuiAction.Type.PICK_BACK));
        r.set(48, ItemBuilder.item(Material.PAPER, "§7已选 §f" + count + " §7/ §f" + cfg.maxTalentPicks(),
                List.of("§8点击上方卡牌调整选择。"), false), null);
        r.set(49, enabled
                        ? ItemBuilder.item(Material.LIME_CONCRETE, "§a§l下一步：分配属性",
                                List.of("§7确认选择并进入属性点分配。", "§8确认后盲盒类天赋会自动结算。"), true)
                        : ItemBuilder.item(Material.BARRIER, "§c请选取 " + pickRangeText(cfg) + " 个天赋",
                                List.of("§7当前已选 §f" + count + " §7个。"), false),
                GuiAction.of(GuiAction.Type.PICK_CONFIRM));
        return r;
    }

    // ------------------------------------------------------------------
    // 属性点分配
    // ------------------------------------------------------------------
    private Rendered renderAlloc(PlayerSession s) {
        GameConfig cfg = config();
        GameData data = data();
        Rendered r = new Rendered("§8ReLife §7· 属性分配", ALLOC_SIZE);
        boolean classic = s.mode == Mode.CLASSIC;
        PickResult pick = s.pickResult;
        if (pick == null) {
            return renderErrorText("分配数据缺失，请返回主菜单重新开始。");
        }
        int additional = pick.additionalPoints();
        int total = (classic ? cfg.basePoints() : 0) + additional;
        int limit = AllocationRules.limit(total, classic, cfg.allocationLimit());
        int allocated = AllocationRules.allocated(s.allocation);
        int remaining = total - allocated;
        boolean feasible = AllocationRules.feasible(total, limit);

        List<String> info = new ArrayList<>();
        info.add("§7模式：" + (classic ? "§a经典模式" : "§6名人模式"));
        info.add("§7基础点数：§f" + (classic ? cfg.basePoints() : 0) + " §8· §7天赋加点：§f" + signed(additional));
        info.add("§7可用总点数：§f" + total + " §8· §7每项上限：§f" + limit);
        info.add((remaining == 0 ? "§a" : (feasible ? "§e" : "§c")) + "剩余点数：" + remaining);
        info.add(classic ? "§8全部点数必须分配完才能开始新人生。"
                : "§8名人基础属性会自动加上；这里只分配天赋带来的额外点数。");
        if (!feasible) {
            info.add("§c当前总点数无法在四项属性中分配完，请返回重选天赋。");
        }
        r.set(4, ItemBuilder.item(Material.BOOK, "§e§l分配属性点", info, false), null);

        int[][] boxes = {{9, 10, 11}, {13, 14, 15}, {18, 19, 20}, {22, 23, 24}};
        BaseChara chara = currentChara(s);
        for (int i = 0; i < AllocationRules.ALLOC_PROPS.size(); i++) {
            Prop p = AllocationRules.ALLOC_PROPS.get(i);
            int added = s.allocation.getOrDefault(p, 0);
            double base = (!classic && chara != null) ? AllocationRules.charaProperty(chara, p) : 0.0;
            double finalValue = base + added;
            int level = Judges.judge(p.key(), finalValue);
            int grade = Judges.judgeGrade(p.key(), level);
            List<String> lore = new ArrayList<>();
            lore.add("§7本项加点：§e" + signed(added));
            if (!classic) {
                lore.add("§7名人基础：§f" + fmt(base));
            }
            lore.add("§7最终数值：§f" + fmt(finalValue));
            lore.add("§7评级：" + gradeColor(grade) + Judges.judgeDisplay(p.key(), level));
            lore.add("§8使用下方 − / + 按钮调整。");
            r.set(boxes[i][0], ItemBuilder.item(propMaterial(p),
                    gradeColor(grade) + "§l" + p.displayName() + " §f" + fmt(finalValue), lore, false), null);

            ItemStack minus = ItemBuilder.item(Material.RED_STAINED_GLASS_PANE,
                    "§c§l− 减少 1 点", List.of("§7" + p.displayName() + " 加点：" + signed(added)), false);
            ItemStack plus = ItemBuilder.item(Material.LIME_STAINED_GLASS_PANE,
                    "§a§l+ 增加 1 点", List.of("§7" + p.displayName() + " 加点：" + signed(added)), false);
            r.set(boxes[i][1], minus, GuiAction.change(p.ordinal(), -1));
            r.set(boxes[i][2], plus, GuiAction.change(p.ordinal(), 1));
        }

        // 已选天赋（含盲盒替换结果）展示在第三行中央
        int n = Math.min(3, s.pickedOrder.size());
        int start = 31 - (n - 1);
        for (int i = 0; i < n; i++) {
            int id = s.pickedOrder.get(i);
            Talent t = data.talent(id);
            if (t == null) {
                continue;
            }
            List<String> lore = new ArrayList<>();
            lore.addAll(wrap("§7", t.description()));
            if (t.points() != null && t.points() != 0) {
                lore.add("§7点数调整：§e" + signed(t.points()));
            }
            List<Integer> chain = pick.chain(id);
            for (Integer rid : chain) {
                Talent rt = data.talent(rid);
                if (rt == null) {
                    continue;
                }
                lore.add("§8→ " + gradeColor(rt.grade()) + rt.name() + " §8[" + gradeName(rt.grade()) + "]");
                lore.addAll(wrap("§7  ", rt.description()));
                if (rt.points() != null && rt.points() != 0) {
                    lore.add("§7  点数调整：§e" + signed(rt.points()));
                }
            }
            if (chain.isEmpty() && t.replacement() != null && t.replacement().grade() != null && t.replacement().grade() == 0) {
                lore.add("§8白色转盘：上游数据中该盲盒不产生替换。");
            }
            r.set(start + i, ItemBuilder.item(gradeMaterial(t.grade()),
                    gradeColor(t.grade()) + t.name() + (chain.isEmpty() ? "" : " §8→ 盲盒已展开"), lore, true), null);
        }

        List<String> detail = new ArrayList<>();
        detail.add("§7基础点数：§f" + (classic ? cfg.basePoints() : 0));
        for (AdditionalPoint p : pick.source()) {
            Talent t = data.talent(p.talent());
            detail.add("§7" + (t == null ? "#" + p.talent() : t.name()) + "：§e" + signed(p.points()));
        }
        if (pick.source().isEmpty()) {
            detail.add("§8没有天赋改变初始属性点。");
        }
        detail.add("§7合计可用：§f" + total);
        r.set(40, ItemBuilder.item(Material.PAPER, "§b§l点数明细", detail, false), null);

        r.set(45, ItemBuilder.item(Material.ARROW, "§7返回修改天赋",
                List.of("§7保留十连抽结果与当前选择，回到天赋选择界面。"), false),
                GuiAction.of(GuiAction.Type.ALLOC_BACK));
        r.set(47, ItemBuilder.item(Material.HONEYCOMB, "§e§l随机分配",
                feasible ? List.of("§7将剩余点数随机分配到四项属性。", "§7每项不会超过上限。")
                        : List.of("§c当前总点数不可行，随机分配已禁用。"), false),
                GuiAction.of(GuiAction.Type.ALLOC_RANDOM));
        boolean ready = remaining == 0;
        r.set(49, ready
                        ? ItemBuilder.item(Material.LIME_CONCRETE, "§a§l开始新人生",
                                List.of("§7确认属性，开始这一次人生。", "§7初始快乐固定为 " + cfg.initialSpirit() + "。"), true)
                        : ItemBuilder.item(Material.BARRIER, "§c还有点数未分配",
                                List.of("§7当前剩余点数：§f" + remaining, "§7全部点数分配完才能开始。"), false),
                GuiAction.of(GuiAction.Type.ALLOC_START));
        r.set(53, ItemBuilder.item(Material.RED_CONCRETE, "§c放弃本次重开",
                List.of("§7放弃当前抽取与分配（会先确认）。"), false),
                GuiAction.of(GuiAction.Type.PICK_BACK));
        return r;
    }

    private Rendered renderErrorText(String message) {
        Rendered r = new Rendered("§8ReLife §7· 状态异常", HOME_SIZE);
        r.set(13, ItemBuilder.item(Material.BARRIER, "§c数据不完整",
                wrap("§7", message), false), null);
        return r;
    }

    // ------------------------------------------------------------------
    // 名人模式
    // ------------------------------------------------------------------
    private Rendered renderChara(PlayerSession s) {
        GameConfig cfg = config();
        GameData data = data();
        Rendered r = new Rendered("§8ReLife §7· 选择前世名人", CHARA_SIZE);
        List<String> info = new ArrayList<>();
        info.add("§7前世古代名人，重开到了现代。");
        info.add("§7每次展示 " + cfg.charaPullCount() + " 名角色；点击角色后按「开始新人生」确认。");
        info.add("§7同一批不会出现重复角色，每批结束后抽卡次数会累计。");
        info.add("§7已累计抽取角色：§f" + s.charaTimes + " §7名");
        int threshold = cfg.uniqueLimit() * data.characterList().size();
        if (s.uniqueChara != null) {
            info.add("§d已拥有「独一无二的我」角色卡。");
        } else if (s.charaUniqueAvailable) {
            info.add("§d已解锁「独一无二的我」：点击角色卡即可生成。");
        } else {
            info.add("§8累计抽取 " + threshold + " 名角色后解锁「独一无二的我」。");
        }
        r.set(4, ItemBuilder.item(Material.NAME_TAG, "§6§l选择你的前世", info, false), null);

        List<CharaCard> cards = new ArrayList<>();
        if (s.charaUniqueAvailable || s.uniqueChara != null) {
            cards.add(new CharaCard(-1, null));
        }
        for (Integer id : s.charaPulled) {
            CharacterDef def = data.character(id);
            if (def != null) {
                cards.add(new CharaCard(id, def));
            }
        }
        for (int i = 0; i < cards.size(); i++) {
            CharaCard card = cards.get(i);
            int slot = i < 4 ? 10 + 2 * i : 19 + 2 * (i - 4);
            if (card.id == -1) {
                r.set(slot, renderUniqueCard(s), GuiAction.index(GuiAction.Type.CHARA_SELECT, -1));
            } else {
                boolean selected = "character".equals(s.charaSelectedType)
                        && Integer.valueOf(card.id).equals(s.charaSelectedId);
                r.set(slot, renderCharacterCard(card.def, selected, s, data),
                        GuiAction.index(GuiAction.Type.CHARA_SELECT, card.id));
            }
        }

        r.set(45, ItemBuilder.item(Material.ENDER_EYE, "§e§l都不是，再抽一批",
                List.of("§7从角色池再抽 " + cfg.charaPullCount() + " 名角色。",
                        "§7本次选择将被清空；已生成的唯一角色不会丢失。"), false),
                GuiAction.of(GuiAction.Type.CHARA_REROLL));
        boolean ready = s.charaSelectedType != null
                && ("character".equals(s.charaSelectedType)
                || ("unique".equals(s.charaSelectedType) && s.uniqueChara != null));
        r.set(49, ready
                        ? ItemBuilder.item(Material.LIME_CONCRETE, "§a§l开始新人生",
                                List.of("§7以所选角色的属性与天赋开始人生。", "§7进入属性点分配。"), true)
                        : ItemBuilder.item(Material.BARRIER, "§c请先选择角色",
                                List.of("§7点击上方角色卡选择，或先重抽一批。"), false),
                GuiAction.of(GuiAction.Type.CHARA_START));
        r.set(53, ItemBuilder.item(Material.ARROW, "§7返回模式选择",
                List.of("§7不消耗重开次数，已累计的抽卡计数会暂存在本次重开流程。"), false),
                GuiAction.of(GuiAction.Type.CHARA_BACK));
        return r;
    }

    private record CharaCard(int id, CharacterDef def) {
    }

    private ItemStack renderUniqueCard(PlayerSession s) {
        BaseChara u = s.uniqueChara;
        if (u == null) {
            return ItemBuilder.item(Material.NETHER_STAR, "§d§l独一无二的我",
                    List.of("§7六千万玩家中独一无二的角色卡。",
                            "§7所有属性、所有天赋随机生成。",
                            "§7每人只能生成一次。",
                            "§e点击生成并选择"), true);
        }
        boolean selected = "unique".equals(s.charaSelectedType);
        List<String> lore = new ArrayList<>();
        lore.add("§7六千万玩家中独一无二的角色卡。");
        lore.add("§7颜值 §f" + fmt(u.charm()) + " §8| §7智力 §f" + fmt(u.intelligence())
                + " §8| §7体质 §f" + fmt(u.strength()) + " §8| §7家境 §f" + fmt(u.money()));
        lore.add("§7天赋：");
        appendTalentLines(lore, u.talents(), data());
        lore.add(selected ? "§a已选择 · 点击保持选择" : "§e点击选择「独一无二的我」");
        return ItemBuilder.item(Material.NETHER_STAR, (selected ? "§a[已选] " : "") + "§d§l独一无二的我", lore, selected);
    }

    private ItemStack renderCharacterCard(CharacterDef c, boolean selected, PlayerSession s, GameData data) {
        List<String> lore = new ArrayList<>();
        lore.add("§7颜值 §f" + fmt(c.charm()) + " §8| §7智力 §f" + fmt(c.intelligence())
                + " §8| §7体质 §f" + fmt(c.strength()) + " §8| §7家境 §f" + fmt(c.money()));
        lore.add("§7天赋：");
        appendTalentLines(lore, c.talents(), data);
        lore.add(selected ? "§a已选择 · 点击保持选择" : "§e点击选择 " + c.name());
        return ItemBuilder.item(Material.NAME_TAG, (selected ? "§a[已选] " : "") + "§6" + c.name(), lore, selected);
    }

    private void appendTalentLines(List<String> lore, List<Integer> talents, GameData data) {
        for (Integer id : talents) {
            Talent t = data.talent(id);
            if (t == null) {
                continue;
            }
            lore.add(" §8· " + gradeColor(t.grade()) + t.name() + " §7— " + t.description());
        }
    }

    // ------------------------------------------------------------------
    // 游戏主界面
    // ------------------------------------------------------------------
    private Rendered renderPlay(PlayerSession s) {
        GameConfig cfg = config();
        GameData data = data();
        GameState st = s.gameState;
        Rendered r = new Rendered("§8ReLife §7· 人生轨迹", PLAY_SIZE);
        if (st == null) {
            return renderErrorText("人生状态缺失，请返回主菜单重新开始。");
        }
        boolean ended = st.life < 1;
        // 顶部属性栏
        r.set(0, ItemBuilder.item(Material.CLOCK, "§e§l人生轨迹",
                List.of("§7当前年龄：§f" + (st.current.age() < 0 ? "尚未出生" : fmt(st.current.age()) + " 岁"),
                        "§7已记录年份：§f" + s.logs.size(),
                        "§7状态：" + (ended ? "§c生命已终结" : (s.autoPlay ? "§a自动书写中" : "§7等待下一年"))), false), null);
        Material[] statMats = {Material.POPPY, Material.BOOK, Material.GOLDEN_APPLE, Material.GOLD_INGOT, Material.CAKE};
        Prop[] props = {Prop.CHARM, Prop.INTELLIGENCE, Prop.STRENGTH, Prop.MONEY, Prop.SPIRIT};
        for (int i = 0; i < props.length; i++) {
            Prop p = props[i];
            double value = st.current.get(p);
            int level = Judges.judge(p.key(), value);
            int grade = Judges.judgeGrade(p.key(), level);
            r.set(1 + i, ItemBuilder.item(statMats[i],
                    gradeColor(grade) + "§l" + p.displayName() + " §f" + fmt(value),
                    List.of("§7当前评级：" + gradeColor(grade) + Judges.judgeDisplay(p.key(), level),
                            "§7本局历史最高：§f" + fmt(st.highest.get(p))), false), null);
        }
        r.set(6, ItemBuilder.item(ended ? Material.APPLE : Material.GOLDEN_APPLE, "§c§l生命 §f" + fmt(st.life),
                List.of(ended ? "§c生命值低于 1，这一世已经结束。" : "§a尚在人间。",
                        "§7事件与天赋可在同一年内改变生命值。"), false), null);

        int logCount = s.logs.size();
        int viewIndex = s.playViewLog;
        if (logCount == 0) {
            viewIndex = -1;
        } else if (viewIndex < 0 || viewIndex >= logCount) {
            viewIndex = logCount - 1;
        }
        if (logCount == 0) {
            r.set(22, ItemBuilder.item(Material.PAPER, "§7人生尚未开始",
                    List.of("§7点击下方「下一年」开启人生。",
                            "§7每推进一岁，命运会自动书写本岁经历。",
                            "§7不需要在聊天框输入任何内容。"), false), null);
        } else {
            GameLog log = s.logs.get(viewIndex);
            List<List<String>> pages = LogPages.build(log, data);
            int page = Math.max(0, Math.min(s.playViewPage, pages.size() - 1));
            s.playViewPage = page;
            List<String> lore = new ArrayList<>();
            lore.add("§8记录 " + (viewIndex + 1) + " / " + logCount + " §8· 第 " + (page + 1) + " / " + pages.size() + " 页");
            lore.add("§8§m                          ");
            lore.addAll(pages.get(page));
            r.set(22, ItemBuilder.item(Material.BOOK,
                    "§e第 " + fmt(log.age()) + " 岁 §8· §7第 " + (page + 1) + "/" + pages.size() + " 页",
                    lore, false), null);

            if (viewIndex > 0) {
                r.set(45, ItemBuilder.item(Material.ARROW, "§7上一条记录",
                        List.of("§7查看第 " + viewIndex + " 条记录。"), false),
                        GuiAction.of(GuiAction.Type.PLAY_PREV_LOG));
            }
            if (viewIndex < logCount - 1) {
                r.set(50, ItemBuilder.item(Material.ARROW, "§7下一条记录",
                        List.of("§7查看第 " + (viewIndex + 2) + " 条记录。"), false),
                        GuiAction.of(GuiAction.Type.PLAY_NEXT_LOG));
            }
            if (page > 0) {
                r.set(46, ItemBuilder.item(Material.SPECTRAL_ARROW, "§7上一页",
                        List.of("§7查看本岁记录的第 " + page + " 页。"), false),
                        GuiAction.of(GuiAction.Type.PLAY_PREV_PAGE));
            }
            if (page < pages.size() - 1) {
                r.set(48, ItemBuilder.item(Material.SPECTRAL_ARROW, "§7下一页",
                        List.of("§7查看本岁记录的第 " + (page + 2) + " 页。"), false),
                        GuiAction.of(GuiAction.Type.PLAY_NEXT_PAGE));
            }
        }

        if (!ended) {
            r.set(47, ItemBuilder.item(Material.CLOCK,
                    s.autoPlay ? "§a自动播放：§e开启" : "§7自动播放：§8关闭",
                    List.of("§7点击切换自动推进下一年。",
                            "§7间隔：每 " + cfg.autoIntervalTicks() + " tick（" + (cfg.autoIntervalTicks() * 50) + " 毫秒）。",
                            "§7关闭界面或人生结束时自动停止。"), s.autoPlay),
                    GuiAction.of(GuiAction.Type.PLAY_AUTO));
            r.set(49, ItemBuilder.item(Material.LIME_CONCRETE, "§a§l下一年",
                    List.of("§7推进一岁，结算本年事件、天赋与成就。",
                            "§7当前：" + (st.current.age() < 0 ? "尚未出生" : fmt(st.current.age()) + " 岁")), true),
                    GuiAction.of(GuiAction.Type.PLAY_NEXT));
        } else {
            r.set(49, ItemBuilder.item(Material.NETHER_STAR, "§6§l人生总结",
                    List.of("§7这一世已经结束。", "§7点击结算成就并查看最终评级。"), true),
                    GuiAction.of(GuiAction.Type.PLAY_SUMMARY));
        }
        r.set(53, ItemBuilder.item(Material.BARRIER, "§c返回主菜单",
                List.of("§7会先确认，当前未结算进度不会被自动计入档案。"), false),
                GuiAction.of(GuiAction.Type.PLAY_MENU));

        if (cfg.clickCooldownMillis() > 0) {
            // 冷却说明只放在物品 Lore 中，实际节流由 PlayerManager 执行
            // （留空占位：避免误以为按钮无效）
        }
        return r;
    }

    public int playLogPageCount(PlayerSession s, int logIndex) {
        if (s.logs == null || logIndex < 0 || logIndex >= s.logs.size()) {
            return 1;
        }
        return LogPages.build(s.logs.get(logIndex), data()).size();
    }

    // ------------------------------------------------------------------
    // 人生总结
    // ------------------------------------------------------------------
    private Rendered renderSummary(PlayerSession s) {
        GameConfig cfg = config();
        GameData data = data();
        GameState st = s.gameState;
        Rendered r = new Rendered("§8ReLife §7· 人生总结", SUMMARY_SIZE);
        if (st == null) {
            return renderErrorText("人生状态缺失，请返回主菜单重新开始。");
        }
        Properties h = st.highest;
        Object[][] judgeDefs = {
                {Prop.CHARM, h.charm(), Material.POPPY, "charm"},
                {Prop.INTELLIGENCE, h.intelligence(), Material.BOOK, "intelligence"},
                {Prop.STRENGTH, h.strength(), Material.GOLDEN_APPLE, "strength"},
                {Prop.MONEY, h.money(), Material.GOLD_INGOT, "money"},
                {Prop.SPIRIT, h.spirit(), Material.CAKE, "spirit"},
                {"age", h.age(), Material.CLOCK, "age"},
                {"summary", s.summaryScore, Material.NETHER_STAR, "summary"}
        };
        for (int i = 0; i < judgeDefs.length; i++) {
            Material mat = (Material) judgeDefs[i][2];
            String key = (String) judgeDefs[i][3];
            double value = ((Number) judgeDefs[i][1]).doubleValue();
            int level = Judges.judge(key, value);
            int grade = Judges.judgeGrade(key, level);
            String display = switch (key) {
                case "age" -> "享年 " + fmt(value) + " 岁";
                case "summary" -> "总评 " + fmt(value);
                default -> Judges.displayName(key) + " " + fmt(value);
            };
            r.set(1 + i, ItemBuilder.item(mat, gradeColor(grade) + "§l" + display,
                    List.of("§7评级：" + gradeColor(grade) + Judges.judgeDisplay(key, level),
                            "§7按本局历史最高属性结算",
                            "§8总评 = floor(五围最高值之和 × 2 + 享年 / 2)"), false), null);
        }

        List<Integer> talents = new ArrayList<>(st.talents);
        int pages = Math.max(1, (talents.size() + SUMMARY_PAGE_SIZE - 1) / SUMMARY_PAGE_SIZE);
        int page = Math.max(0, Math.min(s.uiPage, pages - 1));
        s.uiPage = page;
        int start = page * SUMMARY_PAGE_SIZE;
        for (int i = 0; i < SUMMARY_PAGE_SIZE && start + i < talents.size(); i++) {
            int id = talents.get(start + i);
            Talent t = data.talent(id);
            if (t == null) {
                r.set(SUMMARY_SLOTS[i], ItemBuilder.item(Material.BARRIER, "§c未知天赋 #" + id, null, false), null);
                continue;
            }
            boolean classic = s.mode == Mode.CLASSIC;
            boolean locked = s.summaryLocked.contains(id);
            boolean canLock = classic && cfg.lockLimit() > 0;
            List<String> lore = new ArrayList<>();
            lore.add("§7稀有度：" + gradeColor(t.grade()) + gradeName(t.grade()));
            lore.addAll(wrap("§7", t.description()));
            if (canLock) {
                lore.add(locked ? "§a已锁定 · 点击取消（下辈子仍会抽到）"
                        : "§e点击锁定 · 下辈子十连抽必得");
            } else if (classic) {
                lore.add("§8当前配置 lock-limit=0，无法锁定。");
            } else {
                lore.add("§8名人天赋不可锁定。");
            }
            r.set(SUMMARY_SLOTS[i], ItemBuilder.item(gradeMaterial(t.grade()),
                            (locked ? "§a[锁] " : "") + gradeColor(t.grade()) + t.name(), lore, locked),
                    canLock ? GuiAction.index(GuiAction.Type.SUMMARY_TOGGLE_LOCK, id) : null);
        }
        List<String> lockInfo = new ArrayList<>();
        if (s.mode == Mode.CLASSIC) {
            lockInfo.add("§7本局经典模式可锁定天赋数：§f" + cfg.lockLimit());
            lockInfo.add("§7点击本局天赋进行锁定/取消；下辈子十连抽必得。");
            lockInfo.add("§7结算时若没有选中任何天赋，旧的锁定会被清除。");
        } else {
            lockInfo.add("§7名人模式：本局天赋不可锁定。");
            lockInfo.add("§7结算沿用此前在经典模式留下的锁定设置。");
        }
        lockInfo.add("§8当前已选：" + (s.mode == Mode.CLASSIC ? s.summaryLocked.size() : s.profile.locked.size()) + " 个");
        r.set(38, ItemBuilder.item(Material.BOOK, "§e§l天赋锁定", lockInfo, false), null);

        List<String> achLore = new ArrayList<>();
        achLore.add("§7本局已触发成就：§f" + st.achievements.size() + " §7项");
        int shown = 0;
        for (Integer id : st.achievements) {
            AchievementDef a = data.achievement(id);
            if (a == null) {
                continue;
            }
            if (shown++ >= 6) {
                achLore.add("§8……以及其余 " + (st.achievements.size() - 6) + " 项");
                break;
            }
            achLore.add("§8· " + gradeColor(a.grade()) + a.name() + " §7— " + a.description());
        }
        r.set(40, ItemBuilder.item(Material.PAPER, "§b§l本局成就", achLore, false), null);
        r.set(42, ItemBuilder.item(Material.PAPER, "§7天赋页 §f" + (page + 1) + " §7/ §f" + pages,
                List.of("§7本局共拥有 §f" + talents.size() + " §7个天赋。", "§7翻页查看全部。"), false), null);

        if (page > 0) {
            r.set(45, ItemBuilder.item(Material.ARROW, "§7上一页", List.of("§7查看上一页天赋。"), false),
                    GuiAction.of(GuiAction.Type.SUMMARY_PREV));
        }
        if (page < pages - 1) {
            r.set(53, ItemBuilder.item(Material.ARROW, "§7下一页", List.of("§7查看下一页天赋。"), false),
                    GuiAction.of(GuiAction.Type.SUMMARY_NEXT));
        }
        r.set(49, ItemBuilder.item(Material.LIME_CONCRETE, "§a§l再次重开",
                List.of("§7结算本局：重开次数 +1，合并天赋/事件/成就图鉴。",
                        "§7触发 END 时机成就，然后回到主菜单。",
                        "§7继续前请确认左侧天赋的锁定选择。"), true),
                GuiAction.of(GuiAction.Type.SUMMARY_CONFIRM));
        return r;
    }

    // ------------------------------------------------------------------
    // 成就与统计
    // ------------------------------------------------------------------
    public List<AchievementDef> sortedAchievements(PlayerSession s) {
        List<AchievementDef> list = new ArrayList<>(data().achievementList());
        Map<Integer, Integer> order = new LinkedHashMap<>();
        int idx = 0;
        for (Integer id : s.profile.achievements) {
            order.put(id, idx++);
        }
        list.sort(Comparator
                .comparingInt((AchievementDef a) -> order.containsKey(a.id()) ? 0 : 1)
                .thenComparing((a, b) -> {
                    boolean ca = order.containsKey(a.id());
                    boolean cb = order.containsKey(b.id());
                    if (ca && cb) {
                        return Integer.compare(order.get(b.id()), order.get(a.id()));
                    }
                    if (a.hide() != b.hide()) {
                        return a.hide() ? 1 : -1;
                    }
                    return Integer.compare(b.grade(), a.grade());
                }));
        return list;
    }

    private Rendered renderAchievements(PlayerSession s) {
        GameData data = data();
        Rendered r = new Rendered("§8ReLife §7· 成就与统计", ACHIEVEMENTS_SIZE);
        int times = s.profile.times;
        int achCount = s.profile.achievements.size();
        double eventPct = data.eventList().isEmpty() ? 0 : s.profile.events.size() * 100.0 / data.eventList().size();
        double talentPct = data.talentList().isEmpty() ? 0 : s.profile.talents.size() * 100.0 / data.talentList().size();
        int jTimes = Judges.judge("times", times);
        int gTimes = Judges.judgeGrade("times", jTimes);
        int jAch = Judges.judge("achievements", achCount);
        int gAch = Judges.judgeGrade("achievements", jAch);
        int gEvent = Judges.judgeGradeByValue("event", eventPct);
        int gTalent = Judges.judgeGradeByValue("talent", talentPct);

        r.set(0, ItemBuilder.item(Material.ARROW, "§7返回主菜单", List.of("§8回到主菜单。"), false),
                GuiAction.of(GuiAction.Type.BACK_HOME));
        r.set(2, ItemBuilder.item(Material.CLOCK, gradeColor(gTimes) + "§l轮回统计",
                List.of("§7已重开 §f" + times + " §7次",
                        gradeColor(gTimes) + Judges.timesRateLabel(jTimes),
                        nextThreshold("times", times) < 0 ? "§8紫色概率倍率已达最高档"
                                : "§8下一次紫色概率提升：重开次数达到 " + nextThreshold("times", times)), false), null);
        r.set(4, ItemBuilder.item(Material.NETHER_STAR, gradeColor(gAch) + "§l成就收集",
                List.of("§7已达成 §f" + achCount + " §7/ §f" + data.achievementList().size() + " §7个",
                        gradeColor(gAch) + Judges.achievementRateLabel(jAch),
                        nextThreshold("achievements", achCount) < 0 ? "§8橙色概率倍率已达最高档"
                                : "§8下一次橙色概率提升：成就数达到 " + nextThreshold("achievements", achCount)), false), null);
        r.set(6, ItemBuilder.item(Material.BOOK, gradeColor(gEvent) + "§l事件收集率",
                List.of("§7已触发 §f" + s.profile.events.size() + " §7/ §f" + data.eventList().size() + " §7个事件",
                        "§7收集率：§f" + String.format(Locale.ROOT, "%.2f%%", eventPct)), false), null);
        r.set(8, ItemBuilder.item(Material.EXPERIENCE_BOTTLE, gradeColor(gTalent) + "§l天赋收集率",
                List.of("§7已获得 §f" + s.profile.talents.size() + " §7/ §f" + data.talentList().size() + " §7个天赋",
                        "§7收集率：§f" + String.format(Locale.ROOT, "%.2f%%", talentPct)), false), null);

        List<AchievementDef> sorted = sortedAchievements(s);
        int pages = Math.max(1, (sorted.size() + LIST_PAGE_SIZE - 1) / LIST_PAGE_SIZE);
        int page = Math.max(0, Math.min(s.uiPage, pages - 1));
        s.uiPage = page;
        int start = page * LIST_PAGE_SIZE;
        for (int i = 0; i < LIST_PAGE_SIZE && start + i < sorted.size(); i++) {
            AchievementDef a = sorted.get(start + i);
            boolean collected = s.profile.achievements.contains(a.id());
            boolean hidden = a.hide() && !collected;
            List<String> lore = new ArrayList<>();
            if (hidden) {
                lore.add("§7？？？");
                lore.add("§8隐藏成就，达成后揭晓。");
            } else {
                lore.addAll(wrap("§7", a.description()));
            }
            lore.add("§7稀有度：" + gradeColor(a.grade()) + gradeName(a.grade()));
            lore.add(collected ? "§a已达成" : "§8未达成");
            r.set(LIST36[i], ItemBuilder.item(gradeMaterial(a.grade()),
                    gradeColor(a.grade()) + (hidden ? "???" : a.name()), lore, collected), null);
        }
        if (page > 0) {
            r.set(45, ItemBuilder.item(Material.ARROW, "§7上一页", List.of("§7查看上一页成就。"), false),
                    GuiAction.of(GuiAction.Type.ACH_PREV));
        }
        r.set(49, ItemBuilder.item(Material.PAPER, "§7成就页 §f" + (page + 1) + " §7/ §f" + pages,
                List.of("§7已达成 §f" + achCount + " §7/ §f" + sorted.size(),
                        "§8已达成优先按最近顺序排列；未达成隐藏成就显示为 ???"), false), null);
        if (page < pages - 1) {
            r.set(53, ItemBuilder.item(Material.ARROW, "§7下一页", List.of("§7查看下一页成就。"), false),
                    GuiAction.of(GuiAction.Type.ACH_NEXT));
        }
        return r;
    }

    private static int nextThreshold(String key, int value) {
        int[] arr = switch (key) {
            case "times" -> new int[]{0, 10, 30, 50, 70, 100};
            case "achievements" -> new int[]{0, 10, 30, 50, 70, 100};
            default -> new int[]{0};
        };
        for (int t : arr) {
            if (t > value) {
                return t;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // 感谢名单与人生档案
    // ------------------------------------------------------------------
    private Rendered renderThanks(PlayerSession s) {
        Rendered r = new Rendered("§8ReLife §7· 特别鸣谢", THANKS_SIZE);
        List<SpecialThanks> all = s.thanksOrder;
        if (all == null || all.isEmpty()) {
            all = data().specialThanks();
        }
        int pages = Math.max(1, (all.size() + LIST_PAGE_SIZE - 1) / LIST_PAGE_SIZE);
        int page = Math.max(0, Math.min(s.uiPage, pages - 1));
        s.uiPage = page;
        r.set(0, ItemBuilder.item(Material.ARROW, "§7返回主菜单", List.of("§8回到主菜单。"), false),
                GuiAction.of(GuiAction.Type.BACK_HOME));
        r.set(4, ItemBuilder.item(Material.BOOK, "§d§l特别鸣谢",
                List.of("§7感谢 VickScarlet/remake 原项目与所有支持者。",
                        "§7名单来源：参考仓库的 specialthanks 数据。",
                        "§7共 §f" + all.size() + " §7条致谢（含重复致谢）。",
                        "§8每次打开本页都会随机打乱名单。"), false), null);
        int start = page * LIST_PAGE_SIZE;
        for (int i = 0; i < LIST_PAGE_SIZE && start + i < all.size(); i++) {
            SpecialThanks t = all.get(start + i);
            List<String> lore = new ArrayList<>();
            if (t.comment() != null && !t.comment().isBlank()) {
                lore.addAll(wrap("§7“", t.comment()));
                lore.add("§7”");
            }
            lore.add("§8特别鸣谢 · 第 " + t.group() + " 组");
            r.set(LIST36[i], ItemBuilder.item(Material.PAPER,
                    (t.group() == 1 ? "§6" : "§b") + t.name(), lore, false), null);
        }
        if (page > 0) {
            r.set(45, ItemBuilder.item(Material.ARROW, "§7上一页", null, false),
                    GuiAction.of(GuiAction.Type.THANKS_PREV));
        }
        r.set(49, ItemBuilder.item(Material.PAPER, "§7名单页 §f" + (page + 1) + " §7/ §f" + pages,
                List.of("§7共 §f" + all.size() + " §7条致谢。"), false), null);
        if (page < pages - 1) {
            r.set(53, ItemBuilder.item(Material.ARROW, "§7下一页", null, false),
                    GuiAction.of(GuiAction.Type.THANKS_NEXT));
        }
        return r;
    }

    private Rendered renderHistory(PlayerSession s) {
        GameData data = data();
        Rendered r = new Rendered("§8ReLife §7· 人生档案", HISTORY_SIZE);
        List<LifeRecord> all = s.history == null ? List.of() : s.history;
        int pages = Math.max(1, (all.size() + LIST_PAGE_SIZE - 1) / LIST_PAGE_SIZE);
        int page = Math.max(0, Math.min(s.uiPage, pages - 1));
        s.uiPage = page;
        r.set(0, ItemBuilder.item(Material.ARROW, "§7返回主菜单", List.of("§8回到主菜单。"), false),
                GuiAction.of(GuiAction.Type.BACK_HOME));
        r.set(4, ItemBuilder.item(Material.BOOK, "§e§l人生档案",
                List.of("§7这里保存已经结算的人生摘要。",
                        "§7共 §f" + all.size() + " §7条（上限由 storage.history-limit 控制）。",
                        "§8最新结算的人生排在最前面。"), false), null);
        if (all.isEmpty()) {
            r.set(22, ItemBuilder.item(Material.PAPER, "§7还没有已结算的人生",
                    List.of("§7完成一局游戏并在总结页点击「再次重开」后，",
                            "§7这里会出现第一条人生档案。"), false), null);
            return r;
        }
        int start = page * LIST_PAGE_SIZE;
        for (int i = 0; i < LIST_PAGE_SIZE && start + i < all.size(); i++) {
            LifeRecord rec = all.get(start + i);
            List<String> lore = new ArrayList<>();
            lore.add("§7总评：§f" + fmt(rec.summary()));
            Properties h = rec.highest();
            lore.add("§7最高属性：颜值 §f" + fmt(h.charm()) + " §8· §7智力 §f" + fmt(h.intelligence())
                    + " §8· §7体质 §f" + fmt(h.strength()));
            lore.add("§7　　　　　家境 §f" + fmt(h.money()) + " §8· §7快乐 §f" + fmt(h.spirit()));
            List<String> names = new ArrayList<>();
            for (Integer id : rec.talents()) {
                Talent t = data.talent(id);
                names.add(t == null ? "#" + id : t.name());
            }
            lore.addAll(wrap("§7天赋：§f", labels(names)));
            List<String> achNames = new ArrayList<>();
            for (Integer id : rec.achievements()) {
                AchievementDef a = data.achievement(id);
                achNames.add(a == null ? "#" + id : a.name());
            }
            lore.addAll(wrap("§7本局成就：§f", labels(achNames)));
            lore.add("§8结算时间：" + (rec.finishedAt() == null || rec.finishedAt().isBlank() ? "未知" : rec.finishedAt()));
            r.set(LIST36[i], ItemBuilder.item(Material.CLOCK,
                    "§e第 " + rec.runNumber() + " 次人生 §8· §f享年 " + fmt(rec.age()) + " 岁", lore, false), null);
        }
        if (page > 0) {
            r.set(45, ItemBuilder.item(Material.ARROW, "§7上一页", null, false),
                    GuiAction.of(GuiAction.Type.HISTORY_PREV));
        }
        r.set(49, ItemBuilder.item(Material.PAPER, "§7档案页 §f" + (page + 1) + " §7/ §f" + pages,
                List.of("§7共 §f" + all.size() + " §7条档案。"), false), null);
        if (page < pages - 1) {
            r.set(53, ItemBuilder.item(Material.ARROW, "§7下一页", null, false),
                    GuiAction.of(GuiAction.Type.HISTORY_NEXT));
        }
        return r;
    }

    // ------------------------------------------------------------------
    // 渲染辅助
    // ------------------------------------------------------------------
    public int summaryTalentPages(PlayerSession s) {
        if (s.gameState == null) {
            return 1;
        }
        return Math.max(1, (s.gameState.talents.size() + SUMMARY_PAGE_SIZE - 1) / SUMMARY_PAGE_SIZE);
    }

    public BaseChara currentChara(PlayerSession s) {
        if (s.mode != Mode.CELEBRITY) {
            return null;
        }
        if ("unique".equals(s.charaSelectedType)) {
            return s.uniqueChara;
        }
        if ("character".equals(s.charaSelectedType) && s.charaSelectedId != null) {
            CharacterDef c = data().character(s.charaSelectedId);
            return c == null ? null : c.toBase();
        }
        return null;
    }

    private static List<String> wrap(String prefixColor, String text) {
        if (text == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String line : TextWrap.wrap(text, 34)) {
            out.add(prefixColor + line);
        }
        return out;
    }

    private static String labels(List<String> names) {
        if (names.isEmpty()) {
            return "无";
        }
        return String.join("、", names);
    }

    private static String pickRangeText(GameConfig cfg) {
        return cfg.minTalentPicks() == cfg.maxTalentPicks()
                ? Integer.toString(cfg.minTalentPicks())
                : cfg.minTalentPicks() + "~" + cfg.maxTalentPicks();
    }

    public static String gradeColor(int grade) {
        return LogPages.gradeColor(grade);
    }

    public static String gradeName(int grade) {
        return switch (grade) {
            case 1 -> "蓝色";
            case 2 -> "紫色";
            case 3 -> "橙色";
            default -> "白色";
        };
    }

    public static Material gradeMaterial(int grade) {
        return switch (grade) {
            case 1 -> Material.LAPIS_LAZULI;
            case 2 -> Material.AMETHYST_SHARD;
            case 3 -> Material.BLAZE_POWDER;
            default -> Material.PAPER;
        };
    }

    private static Material propMaterial(Prop p) {
        return switch (p) {
            case CHARM -> Material.POPPY;
            case INTELLIGENCE -> Material.BOOK;
            case STRENGTH -> Material.GOLDEN_APPLE;
            case MONEY -> Material.GOLD_INGOT;
            case SPIRIT -> Material.CAKE;
        };
    }

    public static String fmt(double value) {
        if (!Double.isFinite(value)) {
            return "NaN";
        }
        if (value == 0.0) {
            return "0";
        }
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        try {
            return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ex) {
            return Double.toString(value);
        }
    }

    public static String signed(int value) {
        return value > 0 ? "+" + value : Integer.toString(value);
    }

    private GameData data() {
        return plugin.gameData();
    }

    private GameConfig config() {
        return plugin.gameConfig();
    }
}
