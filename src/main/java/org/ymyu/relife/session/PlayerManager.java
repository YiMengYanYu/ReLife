package org.ymyu.relife.session;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.ymyu.relife.ReLife;
import org.ymyu.relife.engine.AllocationRules;
import org.ymyu.relife.engine.AchievementDef;
import org.ymyu.relife.engine.BaseChara;
import org.ymyu.relife.engine.CharacterDef;
import org.ymyu.relife.engine.GameConfig;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.engine.GameEngine;
import org.ymyu.relife.engine.GameLog;
import org.ymyu.relife.engine.GameState;
import org.ymyu.relife.engine.LifeRecord;
import org.ymyu.relife.engine.NoEventException;
import org.ymyu.relife.engine.PickResult;
import org.ymyu.relife.engine.ProfileState;
import org.ymyu.relife.engine.Prop;
import org.ymyu.relife.engine.Rng;
import org.ymyu.relife.engine.Talent;
import org.ymyu.relife.gui.GameGui;
import org.ymyu.relife.gui.GuiAction;
import org.ymyu.relife.gui.GuiHolder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * 应用服务层：在主线程串行处理所有 GUI 动作、会话状态迁移、防连点、自动推进与持久化触发。
 * 规则计算全部委托给独立 GameEngine，本类不重新实现条件/数值规则。
 */
public final class PlayerManager {
    private static final DateTimeFormatter RECORD_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final ReLife plugin;
    private final PlayerStore store;
    private final GameGui gui;
    private final Map<UUID, PlayerSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> autoTasks = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> loading = ConcurrentHashMap.newKeySet();
    private final Rng rng = Rng.system();
    private volatile boolean shuttingDown;
    private final java.util.concurrent.atomic.LongAdder actionCount = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder actionNanos = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.AtomicLong actionMaxNanos = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.LongAdder autoCount = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder autoNanos = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.AtomicLong autoMaxNanos = new java.util.concurrent.atomic.AtomicLong();

    /** 一次按钮动作对状态的影响级别，用于避免无变化的界面刷新与多余落盘。 */
    private enum Outcome { NONE, VIEW, STATE }

    public PlayerManager(ReLife plugin, PlayerStore store, GameGui gui) {
        this.plugin = plugin;
        this.store = store;
        this.gui = gui;
    }

    // ------------------------------------------------------------------
    // 打开 / 加载 / 关闭
    // ------------------------------------------------------------------
    public void open(Player player) {
        if (shuttingDown) {
            return;
        }
        if (!plugin.authGate().isAllowed(player)) {
            player.sendMessage("§c[ReLife] §7请先完成服务器登录验证，再使用 /relife。");
            return;
        }
        if (!plugin.isGameReady()) {
            player.sendMessage("§e[ReLife] §7游戏数据尚未加载完成或加载失败，请稍后再试或查看控制台日志。");
            return;
        }
        UUID uuid = player.getUniqueId();
        PlayerSession existing = sessions.get(uuid);
        if (existing != null) {
            gui.open(player, existing);
            return;
        }
        if (!loading.add(uuid)) {
            player.sendMessage("§e[ReLife] §7正在读取你的存档，请稍候……");
            return;
        }
        store.loadAsync(uuid).whenComplete((outcome, error) -> {
            try {
                plugin.getServer().getScheduler().runTask(plugin, () -> onLoaded(player, uuid, outcome, error));
            } catch (RuntimeException ex) {
                loading.remove(uuid);
            }
        });
    }

    private void onLoaded(Player player, UUID uuid, PlayerStore.LoadOutcome outcome, Throwable error) {
        loading.remove(uuid);
        if (shuttingDown || !plugin.isEnabled() || !plugin.isGameReady()) {
            return;
        }
        if (!player.isOnline()) {
            return;
        }
        if (sessions.containsKey(uuid)) {
            gui.open(player, sessions.get(uuid));
            return;
        }
        SavedPlayer dto;
        String warning = null;
        if (error != null || outcome == null) {
            plugin.getLogger().log(Level.SEVERE, "读取玩家存档失败: " + uuid, error);
            dto = new SavedPlayer();
            warning = "读取存档时发生异常，已创建新的本地档案";
        } else {
            dto = outcome.data();
            warning = outcome.warning();
        }
        PlayerSession session;
        try {
            session = SaveMapper.fromDto(uuid, dto, plugin.gameData());
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.SEVERE, "存档内容无法转换，使用新档案: " + uuid, ex);
            session = new PlayerSession(uuid);
            warning = "存档内容异常，已使用新档案";
        }
        sessions.put(uuid, session);
        if (warning != null) {
            player.sendMessage("§c[ReLife] §7" + warning);
        }
        gui.open(player, session);
    }

    /** 标记状态已变化，并异步提交最新快照。 */
    private void save(PlayerSession s) {
        if (!shuttingDown) {
            store.saveAsync(s.uuid, SaveMapper.toDto(s));
        }
    }

    private void refresh(Player player, PlayerSession s) {
        gui.open(player, s);
    }

    private void message(Player player, String text) {
        player.sendMessage("§e[ReLife] §7" + text);
    }

    private void notifyAchievements(Player player, List<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (Integer id : ids) {
            AchievementDef a = plugin.gameData().achievement(id);
            names.add(a == null ? "#" + id : a.name());
        }
        player.sendMessage("§6[成就达成] §f" + String.join("§7、§f", names));
    }

    // ------------------------------------------------------------------
    // 防连点与按钮分发
    // ------------------------------------------------------------------
    public void handleGuiClick(Player player, GuiHolder holder, int rawSlot) {
        if (shuttingDown || holder == null || !holder.active() || !holder.owner().equals(player.getUniqueId())) {
            return;
        }
        PlayerSession s = sessions.get(player.getUniqueId());
        if (s == null) {
            return;
        }
        if (!plugin.authGate().isAllowed(player)) {
            cancelAuto(s.uuid);
            s.autoPlay = false;
            gui.closeInventory(player);
            message(player, "登录验证状态已失效，ReLife 已暂停并关闭界面。请重新登录后再使用 /relife。");
            save(s);
            return;
        }
        GuiHolder current = gui.currentHolder(player);
        if (current != holder) {
            return;
        }
        int size = holder.getInventory() == null ? 0 : holder.getInventory().getSize();
        if (rawSlot < 0 || rawSlot >= size) {
            return;
        }
        GuiAction action = holder.actionAt(rawSlot);
        if (action == null) {
            return;
        }
        long now = System.nanoTime();
        long cooldownNanos = Math.max(0, plugin.gameConfig().clickCooldownMillis()) * 1_000_000L;
        if (sessionCooldownActive(s, now, cooldownNanos)) {
            return;
        }
        s.lastClickNanos = now;
        long actionStart = System.nanoTime();
        Outcome outcome = Outcome.NONE;
        try {
            outcome = perform(player, s, action);
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.SEVERE, "处理 GUI 动作失败: " + action, ex);
            message(player, "操作出现异常，本次操作已中止；状态保持在上一次成功结算处。");
            outcome = Outcome.VIEW;
        }
        if (!shuttingDown && player.isOnline() && sessions.get(player.getUniqueId()) == s) {
            if (outcome != Outcome.NONE) {
                try {
                    refresh(player, s);
                } catch (RuntimeException ex) {
                    plugin.getLogger().log(Level.SEVERE, "刷新界面失败", ex);
                }
            }
            if (outcome == Outcome.STATE) {
                save(s);
            }
        }
        recordTiming(actionCount, actionNanos, actionMaxNanos, System.nanoTime() - actionStart);
    }

    private boolean sessionCooldownActive(PlayerSession s, long now, long cooldownNanos) {
        return cooldownNanos > 0 && s.lastClickNanos != 0 && now - s.lastClickNanos < cooldownNanos;
    }

    private static void recordTiming(java.util.concurrent.atomic.LongAdder count, java.util.concurrent.atomic.LongAdder total,
                                     java.util.concurrent.atomic.AtomicLong max, long nanos) {
        count.increment();
        total.add(nanos);
        max.accumulateAndGet(nanos, Math::max);
    }

    /** 状态命令用性能摘要：仅记录已通过校验/冷却并实际处理的按钮动作与自动推进年份。 */
    public String metricsSummary() {
        long a = actionCount.sum();
        long au = autoCount.sum();
        return "按钮动作 " + a + " 次，平均 " + millis(actionNanos.sum(), a) + " ms，最大 " + nanosToMillis(actionMaxNanos.get())
                + " ms；自动推进 " + au + " 次，平均 " + millis(autoNanos.sum(), au) + " ms，最大 " + nanosToMillis(autoMaxNanos.get()) + " ms";
    }

    private static String millis(long nanos, long count) {
        return count <= 0 ? "0.000" : String.format(java.util.Locale.ROOT, "%.3f", nanos / 1_000_000.0 / count);
    }

    private static String nanosToMillis(long nanos) {
        return String.format(java.util.Locale.ROOT, "%.3f", nanos / 1_000_000.0);
    }

    /** 玩家主动关闭界面：暂停自动推进并保存；不丢失任何进度。 */
    public void handleGuiClosed(Player player, GuiHolder holder) {
        if (shuttingDown || holder == null || !holder.owner().equals(player.getUniqueId())) {
            return;
        }
        PlayerSession s = sessions.get(player.getUniqueId());
        if (s == null) {
            return;
        }
        if (s.phase == Phase.PLAY) {
            cancelAuto(s.uuid);
            s.autoPlay = false;
            s.confirmKind = null;
            message(player, "界面已关闭，人生已暂停。输入 /relife 可继续当前进度。");
        }
        save(s);
    }

    // ------------------------------------------------------------------
    // 动作实现
    // ------------------------------------------------------------------
    private Outcome perform(Player player, PlayerSession s, GuiAction a) {
        GameConfig cfg = plugin.gameConfig();
        GameData data = plugin.gameData();
        GameEngine engine = plugin.engine();
        return switch (a.type()) {
            case HOME_START -> {
                if (s.phase != Phase.HOME) yield Outcome.NONE;
                s.clearRun();
                if (s.profile.times >= cfg.modeUnlockRuns()) {
                    s.phase = Phase.MODE;
                } else {
                    s.mode = Mode.CLASSIC;
                    s.phase = Phase.PICK;
                }
                yield Outcome.STATE;
            }
            case HOME_ACHIEVEMENTS -> {
                if (s.phase != Phase.HOME || !s.isFeaturesUnlocked(cfg.featuresUnlockRuns())) yield Outcome.NONE;
                s.phase = Phase.ACHIEVEMENTS;
                s.uiPage = 0;
                yield Outcome.VIEW;
            }
            case HOME_THANKS -> {
                if (s.phase != Phase.HOME || !s.isFeaturesUnlocked(cfg.featuresUnlockRuns())) yield Outcome.NONE;
                s.phase = Phase.THANKS;
                s.uiPage = 0;
                s.thanksOrder = shuffledThanks(data);
                yield Outcome.VIEW;
            }
            case HOME_HISTORY -> {
                if (s.phase != Phase.HOME || !s.isFeaturesUnlocked(cfg.featuresUnlockRuns())) yield Outcome.NONE;
                s.phase = Phase.HISTORY;
                s.uiPage = 0;
                yield Outcome.VIEW;
            }
            case BACK_HOME -> {
                if (!(s.phase == Phase.MODE || s.phase == Phase.ACHIEVEMENTS
                        || s.phase == Phase.THANKS || s.phase == Phase.HISTORY)) yield Outcome.NONE;
                s.clearRun();
                s.phase = Phase.HOME;
                yield Outcome.STATE;
            }
            case MODE_CLASSIC -> {
                if (s.phase != Phase.MODE) yield Outcome.NONE;
                s.clearRun();
                s.mode = Mode.CLASSIC;
                s.phase = Phase.PICK;
                yield Outcome.STATE;
            }
            case MODE_CELEBRITY -> {
                if (s.phase != Phase.MODE) yield Outcome.NONE;
                prepareChara(s, cfg, engine, data);
                yield Outcome.STATE;
            }
            case CHARA_SELECT -> state(selectChara(s, a.index(), cfg, engine, data));
            case CHARA_REROLL -> {
                if (!rerollChara(player, s, cfg, engine)) yield Outcome.NONE;
                yield Outcome.STATE;
            }
            case CHARA_START -> state(startChara(player, s, cfg, engine, data));
            case CHARA_BACK -> {
                if (s.phase != Phase.CHARA) yield Outcome.NONE;
                s.clearRun();
                s.phase = (s.profile.times >= cfg.modeUnlockRuns())
                        ? Phase.MODE : Phase.HOME;
                yield Outcome.STATE;
            }
            case PICK_DRAW -> {
                if (s.phase != Phase.PICK || s.mode != Mode.CLASSIC || !s.pulledTalents.isEmpty()) yield Outcome.NONE;
                s.pulledTalents = engine.pullTalents(s.profile, cfg, rng);
                s.pickedOrder = new ArrayList<>();
                yield Outcome.STATE;
            }
            case PICK_TALENT -> state(toggleTalent(player, s, a.index(), engine, data, cfg));
            case PICK_CONFIRM -> state(confirmPick(player, s, cfg, engine));
            case PICK_BACK -> {
                if ((s.phase == Phase.PICK || s.phase == Phase.ALLOC) && s.confirmKind == null) {
                    s.confirmKind = "ABANDON";
                    yield Outcome.VIEW;
                }
                yield Outcome.NONE;
            }
            case ALLOC_CHANGE -> state(changeAllocation(player, s, a, cfg));
            case ALLOC_RANDOM -> state(randomAllocation(player, s, cfg));
            case ALLOC_START -> state(startClassicOrCelebrity(player, s, cfg, engine));
            case ALLOC_BACK -> {
                if (s.phase != Phase.ALLOC) yield Outcome.NONE;
                s.phase = s.mode == Mode.CELEBRITY ? Phase.CHARA : Phase.PICK;
                s.pickResult = null;
                s.allocation = AllocationRules.zeroAllocation();
                yield Outcome.STATE;
            }
            case PLAY_NEXT -> {
                if (s.phase != Phase.PLAY || s.gameState == null || s.gameState.life < 1) yield Outcome.NONE;
                boolean changed = advanceOneYear(player, s);
                if (s.phase == Phase.PLAY && s.autoPlay && s.gameState != null && s.gameState.life >= 1) {
                    cancelAuto(s.uuid);
                    scheduleAuto(player, s);
                }
                yield state(changed);
            }
            case PLAY_AUTO -> view(toggleAuto(player, s));
            case PLAY_SUMMARY -> {
                if (!enterSummary(player, s, engine)) yield Outcome.NONE;
                yield Outcome.STATE;
            }
            case PLAY_PREV_LOG -> view(moveViewedLog(s, -1));
            case PLAY_NEXT_LOG -> view(moveViewedLog(s, 1));
            case PLAY_PREV_PAGE -> view(movePlayPage(s, -1));
            case PLAY_NEXT_PAGE -> view(movePlayPage(s, 1));
            case PLAY_MENU -> {
                if (s.phase != Phase.PLAY) yield Outcome.NONE;
                cancelAuto(s.uuid);
                s.autoPlay = false;
                s.confirmKind = "ABANDON";
                yield Outcome.VIEW;
            }
            case SUMMARY_TOGGLE_LOCK -> state(toggleLock(player, s, a.index(), cfg));
            case SUMMARY_PREV -> {
                if (s.phase != Phase.SUMMARY) yield Outcome.NONE;
                int old = s.uiPage;
                s.uiPage = Math.max(0, s.uiPage - 1);
                yield view(s.uiPage != old);
            }
            case SUMMARY_NEXT -> {
                if (s.phase != Phase.SUMMARY) yield Outcome.NONE;
                int old = s.uiPage;
                s.uiPage = Math.min(gui.summaryTalentPages(s) - 1, s.uiPage + 1);
                yield view(s.uiPage != old);
            }
            case SUMMARY_CONFIRM -> {
                if (!confirmEnd(player, s, cfg, engine)) yield Outcome.NONE;
                yield Outcome.STATE;
            }
            case ACH_PREV -> view(moveListPage(s, -1, "achievements", data));
            case ACH_NEXT -> view(moveListPage(s, 1, "achievements", data));
            case THANKS_PREV -> view(moveListPage(s, -1, "thanks", data));
            case THANKS_NEXT -> view(moveListPage(s, 1, "thanks", data));
            case HISTORY_PREV -> view(moveListPage(s, -1, "history", data));
            case HISTORY_NEXT -> view(moveListPage(s, 1, "history", data));
            case CONFIRM_YES -> {
                if (s.confirmKind == null) yield Outcome.NONE;
                cancelAuto(s.uuid);
                s.autoPlay = false;
                s.clearRun();
                s.phase = Phase.HOME;
                yield Outcome.STATE;
            }
            case CONFIRM_NO -> {
                if (s.confirmKind == null) yield Outcome.NONE;
                s.confirmKind = null;
                yield Outcome.VIEW;
            }
            case ERROR_RETRY -> {
                if (s.phase != Phase.ERROR) yield Outcome.NONE;
                s.errorMessage = null;
                s.phase = Phase.PLAY;
                s.playViewLog = -1;
                s.playViewPage = 0;
                yield Outcome.STATE;
            }
            case ERROR_SUMMARY -> {
                if (s.phase != Phase.ERROR || s.gameState == null) yield Outcome.NONE;
                enterSummaryInternal(player, s, engine);
                yield Outcome.STATE;
            }
            case ERROR_MENU -> {
                if (s.phase != Phase.ERROR || s.confirmKind != null) yield Outcome.NONE;
                s.confirmKind = "ABANDON";
                yield Outcome.VIEW;
            }
        };
    }

    private static Outcome state(boolean changed) {
        return changed ? Outcome.STATE : Outcome.NONE;
    }

    private static Outcome view(boolean changed) {
        return changed ? Outcome.VIEW : Outcome.NONE;
    }

    // ------------------------------------------------------------------
    // 名人模式
    // ------------------------------------------------------------------
    private void prepareChara(PlayerSession s, GameConfig cfg, GameEngine engine, GameData data) {
        s.clearRun();
        s.mode = Mode.CELEBRITY;
        s.phase = Phase.CHARA;
        s.charaTimes = 0;
        s.charaDrawns = new LinkedHashMap<>();
        GameEngine.CharaPullResult first = engine.pullChara(cfg, new GameEngine.CharaPulls(), rng);
        s.charaPulled = new ArrayList<>(first.characters());
        s.charaUniqueAvailable = s.uniqueChara != null;
        s.charaSelectedType = null;
        s.charaSelectedId = null;
    }

    private boolean selectChara(PlayerSession s, int index, GameConfig cfg, GameEngine engine, GameData data) {
        if (s.phase != Phase.CHARA || s.mode != Mode.CELEBRITY) return false;
        if (index == -1) {
            String before = s.charaSelectedType;
            Integer beforeId = s.charaSelectedId;
            boolean generated = false;
            if (s.uniqueChara == null) {
                if (!s.charaUniqueAvailable) return false;
                s.uniqueChara = engine.uniqueGenerate(cfg, rng);
                s.charaUniqueAvailable = true;
                generated = true;
            }
            s.charaSelectedType = "unique";
            s.charaSelectedId = null;
            return generated || !"unique".equals(before) || beforeId != null;
        }
        if (!s.charaPulled.contains(index) || data.character(index) == null) {
            return false;
        }
        boolean changed = !"character".equals(s.charaSelectedType) || !Integer.valueOf(index).equals(s.charaSelectedId);
        s.charaSelectedType = "character";
        s.charaSelectedId = index;
        return changed;
    }

    private boolean rerollChara(Player player, PlayerSession s, GameConfig cfg, GameEngine engine) {
        if (s.phase != Phase.CHARA || s.mode != Mode.CELEBRITY) return false;
        GameEngine.CharaPulls cur = new GameEngine.CharaPulls(s.charaTimes, s.charaDrawns);
        GameEngine.CharaPullResult result = engine.pullChara(cfg, cur, rng);
        s.charaPulled = new ArrayList<>(result.characters());
        s.charaTimes = result.times().times;
        s.charaDrawns = new LinkedHashMap<>(result.times().drawns);
        int threshold = cfg.uniqueLimit() * plugin.gameData().characterList().size();
        s.charaUniqueAvailable = s.uniqueChara != null || s.charaTimes >= threshold;
        s.charaSelectedType = null;
        s.charaSelectedId = null;
        message(player, "已重新抽取 " + s.charaPulled.size() + " 名角色（累计抽取 " + s.charaTimes + " 名）。");
        return true;
    }

    private boolean startChara(Player player, PlayerSession s, GameConfig cfg, GameEngine engine, GameData data) {
        if (s.phase != Phase.CHARA || s.mode != Mode.CELEBRITY) return false;
        BaseChara chara;
        if ("unique".equals(s.charaSelectedType) && s.uniqueChara != null) {
            chara = s.uniqueChara;
        } else if ("character".equals(s.charaSelectedType) && s.charaSelectedId != null
                && s.charaPulled.contains(s.charaSelectedId)) {
            CharacterDef def = data.character(s.charaSelectedId);
            if (def == null) {
                message(player, "所选角色不存在，请重新选择。");
                return false;
            }
            chara = def.toBase();
        } else {
            message(player, "请先点击一张角色卡选择前世，再开始新人生。");
            return false;
        }
        s.pickedOrder = new ArrayList<>(chara.talents());
        s.pickResult = engine.pickTalents(s.pickedOrder, rng);
        s.allocation = AllocationRules.zeroAllocation();
        s.phase = Phase.ALLOC;
        return true;
    }

    // ------------------------------------------------------------------
    // 天赋选择与分配
    // ------------------------------------------------------------------
    private boolean toggleTalent(Player player, PlayerSession s, int id, GameEngine engine, GameData data, GameConfig cfg) {
        if (s.phase != Phase.PICK || s.mode != Mode.CLASSIC) return false;
        if (!s.pulledTalents.contains(id)) return false;
        if (s.pickedOrder.contains(id)) {
            s.pickedOrder.remove(Integer.valueOf(id));
            return true;
        }
        if (s.pickedOrder.size() >= cfg.maxTalentPicks()) {
            message(player, "最多只能选择 " + cfg.maxTalentPicks() + " 个天赋。再次点击已选天赋可以取消。");
            return false;
        }
        Integer conflict = engine.exclude(id, s.pickedOrder);
        if (conflict != null) {
            Talent a = data.talent(id);
            Talent b = data.talent(conflict);
            message(player, "「" + (a == null ? "#" + id : a.name()) + "」与「"
                    + (b == null ? "#" + conflict : b.name()) + "」互斥，无法同时选择。");
            return false;
        }
        s.pickedOrder.add(id);
        return true;
    }

    private boolean confirmPick(Player player, PlayerSession s, GameConfig cfg, GameEngine engine) {
        if (s.phase != Phase.PICK || s.mode != Mode.CLASSIC) return false;
        if (s.pulledTalents.isEmpty()) {
            message(player, "请先进行十连抽。");
            return false;
        }
        int count = s.pickedOrder.size();
        if (count < cfg.minTalentPicks() || count > cfg.maxTalentPicks()) {
            String range = cfg.minTalentPicks() == cfg.maxTalentPicks()
                    ? Integer.toString(cfg.minTalentPicks())
                    : cfg.minTalentPicks() + "~" + cfg.maxTalentPicks();
            message(player, "请选择 " + range + " 个天赋（当前已选 " + count + " 个）。");
            return false;
        }
        s.pickResult = engine.pickTalents(s.pickedOrder, rng);
        s.allocation = AllocationRules.zeroAllocation();
        s.phase = Phase.ALLOC;
        return true;
    }

    private int allocTotal(PlayerSession s, GameConfig cfg) {
        boolean classic = s.mode == Mode.CLASSIC;
        int additional = s.pickResult == null ? 0 : s.pickResult.additionalPoints();
        return (classic ? cfg.basePoints() : 0) + additional;
    }

    private boolean changeAllocation(Player player, PlayerSession s, GuiAction a, GameConfig cfg) {
        if (s.phase != Phase.ALLOC || s.pickResult == null) return false;
        Prop[] props = Prop.values();
        if (a.index() < 0 || a.index() >= props.length) return false;
        Prop prop = props[a.index()];
        if (!AllocationRules.ALLOC_PROPS.contains(prop)) return false;
        boolean classic = s.mode == Mode.CLASSIC;
        int total = allocTotal(s, cfg);
        int limit = AllocationRules.limit(total, classic, cfg.allocationLimit());
        int last = s.allocation.getOrDefault(prop, 0);
        int updated = AllocationRules.adjust(s.allocation, prop, last + a.aux(), total, limit);
        if (updated == last) {
            message(player, "「" + prop.displayName() + "」已无法再这样调整：请检查剩余点数或单项上限。");
            return false;
        }
        return true;
    }

    private boolean randomAllocation(Player player, PlayerSession s, GameConfig cfg) {
        if (s.phase != Phase.ALLOC || s.pickResult == null) return false;
        EnumMap<Prop, Integer> before = new EnumMap<>(s.allocation);
        boolean classic = s.mode == Mode.CLASSIC;
        int total = allocTotal(s, cfg);
        int limit = AllocationRules.limit(total, classic, cfg.allocationLimit());
        EnumMap<Prop, Integer> trial = AllocationRules.zeroAllocation();
        if (!AllocationRules.randomize(trial, total, limit, rng)) {
            message(player, "当前总点数无法在四项属性间合法分配，请返回重选天赋。");
            return false;
        }
        s.allocation = trial;
        return !before.equals(trial);
    }

    private boolean startClassicOrCelebrity(Player player, PlayerSession s, GameConfig cfg, GameEngine engine) {
        if (s.phase != Phase.ALLOC || s.pickResult == null) return false;
        boolean classic = s.mode == Mode.CLASSIC;
        int total = allocTotal(s, cfg);
        int limit = AllocationRules.limit(total, classic, cfg.allocationLimit());
        int remaining = AllocationRules.remaining(total, s.allocation);
        if (!AllocationRules.feasible(total, limit)) {
            message(player, "当前总点数无法在四项属性间分配完，请点击「返回修改天赋」重新选择。");
            return false;
        }
        if (remaining != 0) {
            message(player, "还有 " + remaining + " 点属性点未分配，全部加完才能开始新人生。");
            return false;
        }
        BaseChara chara = gui.currentChara(s);
        if (!classic && chara == null) {
            message(player, "名人角色数据缺失，请返回重新选择角色。");
            return false;
        }
        Map<Prop, Double> initial = AllocationRules.initialProperties(
                s.allocation, total, limit, classic, chara, cfg.initialSpirit());
        GameEngine.StartResult result = engine.start(s.profile, initial, s.pickResult.talents());
        s.gameState = result.state();
        s.logs = new ArrayList<>();
        s.playViewLog = -1;
        s.playViewPage = 0;
        s.uiPage = 0;
        s.confirmKind = null;
        s.phase = Phase.PLAY;
        notifyAchievements(player, result.achievements());
        return true;
    }

    // ------------------------------------------------------------------
    // 人生推进与总结
    // ------------------------------------------------------------------
    private boolean advanceOneYear(Player player, PlayerSession s) {
        if (s.phase != Phase.PLAY || s.gameState == null) return false;
        GameEngine engine = plugin.engine();
        int logIndex = s.logs.size();
        int calendarYear = LocalDate.now().getYear();
        GameEngine.NextResult result;
        try {
            result = engine.next(s.gameState, s.profile, rng);
        } catch (NoEventException ex) {
            cancelAuto(s.uuid);
            s.autoPlay = false;
            s.errorMessage = ex.getMessage();
            s.phase = Phase.ERROR;
            message(player, "命运之书缺了一页：" + ex.getMessage() + "。本次推进已回滚。");
            return true;
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.SEVERE, "推进人生时发生内部错误，已回滚本次推进", ex);
            cancelAuto(s.uuid);
            s.autoPlay = false;
            s.errorMessage = "内部错误：" + ex.getMessage();
            s.phase = Phase.ERROR;
            return true;
        }
        List<String> narratives = engine.buildNarratives(result.events(), logIndex, calendarYear);
        GameLog log = new GameLog(logIndex, result.age(), result.events(), result.talents(),
                result.achievements(), narratives, result.state().current);
        s.gameState = result.state();
        s.logs.add(log);
        s.playViewLog = -1;
        s.playViewPage = 0;
        if (result.end()) {
            cancelAuto(s.uuid);
            s.autoPlay = false;
        }
        notifyAchievements(player, result.achievements());
        return true;
    }

    private boolean enterSummary(Player player, PlayerSession s, GameEngine engine) {
        if (s.phase != Phase.PLAY || s.gameState == null || s.gameState.life >= 1) return false;
        cancelAuto(s.uuid);
        s.autoPlay = false;
        enterSummaryInternal(player, s, engine);
        return true;
    }

    private void enterSummaryInternal(Player player, PlayerSession s, GameEngine engine) {
        GameEngine.SummaryResult result = engine.summary(s.gameState, s.profile);
        s.gameState = result.state();
        s.summaryScore = result.summary();
        s.phase = Phase.SUMMARY;
        s.uiPage = 0;
        s.summaryLocked = new ArrayList<>();
        if (s.mode == Mode.CLASSIC) {
            for (Integer id : s.profile.locked) {
                if (s.gameState.talents.contains(id) && !s.summaryLocked.contains(id)) {
                    s.summaryLocked.add(id);
                }
            }
        }
        notifyAchievements(player, result.achievements());
    }

    private boolean toggleLock(Player player, PlayerSession s, int id, GameConfig cfg) {
        if (s.phase != Phase.SUMMARY || s.mode != Mode.CLASSIC || s.gameState == null) return false;
        if (cfg.lockLimit() <= 0) {
            message(player, "当前配置 lock-limit=0，本局不能锁定天赋。");
            return false;
        }
        if (!s.gameState.talents.contains(id)) return false;
        if (s.summaryLocked.contains(id)) {
            s.summaryLocked.remove(Integer.valueOf(id));
            return true;
        }
        if (cfg.lockLimit() == 1) {
            if (s.summaryLocked.size() == 1 && s.summaryLocked.contains(id)) return false;
            s.summaryLocked.clear();
            s.summaryLocked.add(id);
            return true;
        }
        if (s.summaryLocked.size() >= cfg.lockLimit()) {
            message(player, "最多只能锁定 " + cfg.lockLimit() + " 个天赋；请先取消一个已锁定的天赋。");
            return false;
        }
        s.summaryLocked.add(id);
        return true;
    }

    private boolean confirmEnd(Player player, PlayerSession s, GameConfig cfg, GameEngine engine) {
        if (s.phase != Phase.SUMMARY || s.gameState == null) return false;
        List<Integer> lockedArg = s.mode == Mode.CLASSIC
                ? new ArrayList<>(s.summaryLocked)
                : new ArrayList<>(s.profile.locked);
        GameEngine.EndResult result = engine.end(s.gameState, s.profile, lockedArg);
        ProfileState updated = result.profile();
        s.profile.times = updated.times;
        s.profile.locked = new ArrayList<>(updated.locked);
        s.profile.talents = new LinkedHashSet<>(updated.talents);
        s.profile.events = new LinkedHashSet<>(updated.events);
        s.profile.achievements = new LinkedHashSet<>(updated.achievements);
        s.profile.highest = updated.highest;
        s.profile.lowest = updated.lowest;

        if (cfg.historyLimit() > 0) {
            LinkedHashSet<Integer> allAchievements = new LinkedHashSet<>(s.gameState.achievements);
            allAchievements.addAll(result.achievements());
            LifeRecord record = new LifeRecord(
                    updated.times,
                    s.gameState.highest.age(),
                    s.summaryScore,
                    s.gameState.highest,
                    new ArrayList<>(s.gameState.talents),
                    new ArrayList<>(allAchievements),
                    LocalDateTime.now().format(RECORD_TIME)
            );
            List<LifeRecord> history = new ArrayList<>();
            history.add(record);
            for (LifeRecord old : s.history) {
                if (history.size() >= cfg.historyLimit()) break;
                history.add(old);
            }
            s.history = history;
        }
        notifyAchievements(player, result.achievements());
        s.clearRun();
        s.phase = Phase.HOME;
        return true;
    }

    // ------------------------------------------------------------------
    // 自动播放
    // ------------------------------------------------------------------
    private boolean toggleAuto(Player player, PlayerSession s) {
        if (s.phase != Phase.PLAY || s.gameState == null || s.gameState.life < 1) return false;
        if (s.autoPlay) {
            cancelAuto(s.uuid);
            s.autoPlay = false;
        } else {
            s.autoPlay = true;
            scheduleAuto(player, s);
        }
        return true;
    }

    private void scheduleAuto(Player player, PlayerSession s) {
        if (!plugin.isEnabled() || shuttingDown) return;
        int ticks = Math.max(2, plugin.gameConfig().autoIntervalTicks());
        UUID uuid = player.getUniqueId();
        BukkitTask old = autoTasks.remove(uuid);
        if (old != null) old.cancel();
        try {
            BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> autoStep(uuid), ticks);
            autoTasks.put(uuid, task);
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "无法调度自动播放任务", ex);
            s.autoPlay = false;
        }
    }

    private void autoStep(UUID uuid) {
        autoTasks.remove(uuid);
        if (shuttingDown || !plugin.isEnabled()) return;
        Player player = plugin.getServer().getPlayer(uuid);
        if (player == null || !player.isOnline()) return;
        PlayerSession s = sessions.get(uuid);
        if (s == null) return;
        if (s.phase != Phase.PLAY || !s.autoPlay || s.gameState == null || s.gameState.life < 1) {
            s.autoPlay = false;
            return;
        }
        if (!plugin.authGate().isAllowed(player)) {
            s.autoPlay = false;
            gui.closeInventory(player);
            message(player, "登录验证状态已失效，ReLife 已暂停并关闭界面。请重新登录后再使用 /relife。");
            save(s);
            return;
        }
        GuiHolder holder = gui.currentHolder(player);
        if (holder == null || !holder.active()) {
            s.autoPlay = false;
            return;
        }
        long autoStart = System.nanoTime();
        boolean changed = false;
        try {
            changed = advanceOneYear(player, s);
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.SEVERE, "自动推进失败，已停止自动播放", ex);
            s.autoPlay = false;
            cancelAuto(uuid);
            message(player, "自动播放发生异常，已停止；进度已保存。");
        }
        recordTiming(autoCount, autoNanos, autoMaxNanos, System.nanoTime() - autoStart);
        if (!shuttingDown && player.isOnline() && sessions.get(uuid) == s) {
            if (changed) {
                refresh(player, s);
                save(s);
            }
        }
        if (s.phase == Phase.PLAY && s.autoPlay && s.gameState != null && s.gameState.life >= 1) {
            scheduleAuto(player, s);
        }
    }

    private void cancelAuto(UUID uuid) {
        BukkitTask task = autoTasks.remove(uuid);
        if (task != null) {
            try {
                task.cancel();
            } catch (RuntimeException ignored) {
            }
        }
    }

    // ------------------------------------------------------------------
    // 日志/列表翻页
    // ------------------------------------------------------------------
    private int normalizedViewLog(PlayerSession s) {
        if (s.logs.isEmpty()) return -1;
        if (s.playViewLog < 0 || s.playViewLog >= s.logs.size()) return s.logs.size() - 1;
        return s.playViewLog;
    }

    private boolean moveViewedLog(PlayerSession s, int delta) {
        if (s.phase != Phase.PLAY || s.logs.isEmpty()) return false;
        int view = normalizedViewLog(s) + delta;
        if (view < 0 || view >= s.logs.size()) return false;
        boolean changed = view != normalizedViewLog(s) || s.playViewPage != 0;
        s.playViewLog = view;
        s.playViewPage = 0;
        return changed;
    }

    private boolean movePlayPage(PlayerSession s, int delta) {
        if (s.phase != Phase.PLAY || s.logs.isEmpty()) return false;
        int view = normalizedViewLog(s);
        int oldPage = s.playViewPage;
        s.playViewLog = view;
        int pages = gui.playLogPageCount(s, view);
        s.playViewPage = Math.max(0, Math.min(pages - 1, s.playViewPage + delta));
        return s.playViewPage != oldPage;
    }

    private boolean moveListPage(PlayerSession s, int delta, String kind, GameData data) {
        int total;
        Phase expected;
        switch (kind) {
            case "achievements" -> {
                total = data.achievementList().size();
                expected = Phase.ACHIEVEMENTS;
            }
            case "thanks" -> {
                total = (s.thanksOrder == null || s.thanksOrder.isEmpty())
                        ? data.specialThanks().size() : s.thanksOrder.size();
                expected = Phase.THANKS;
            }
            case "history" -> {
                total = s.history == null ? 0 : s.history.size();
                expected = Phase.HISTORY;
            }
            default -> {
                return false;
            }
        }
        if (s.phase != expected) return false;
        int pages = Math.max(1, (total + GameGui.LIST_PAGE_SIZE - 1) / GameGui.LIST_PAGE_SIZE);
        int old = s.uiPage;
        s.uiPage = Math.max(0, Math.min(pages - 1, s.uiPage + delta));
        return s.uiPage != old;
    }

    private List<org.ymyu.relife.engine.SpecialThanks> shuffledThanks(GameData data) {
        List<org.ymyu.relife.engine.SpecialThanks> g1 = new ArrayList<>();
        List<org.ymyu.relife.engine.SpecialThanks> g2 = new ArrayList<>();
        for (org.ymyu.relife.engine.SpecialThanks t : data.specialThanks()) {
            if (t.group() == 1) g1.add(t);
            else g2.add(t);
        }
        shuffle(g1);
        shuffle(g2);
        List<org.ymyu.relife.engine.SpecialThanks> all = new ArrayList<>(g1.size() + g2.size());
        all.addAll(g1);
        all.addAll(g2);
        return all;
    }

    private <T> void shuffle(List<T> list) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = (int) rng.random(i, 0);
            j = Math.max(0, Math.min(i, j));
            T temp = list.get(i);
            list.set(i, list.get(j));
            list.set(j, temp);
        }
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------
    public void pauseForDisruption(Player player, String reason) {
        if (shuttingDown) return;
        PlayerSession s = sessions.get(player.getUniqueId());
        if (s == null) return;
        GuiHolder holder = gui.currentHolder(player);
        if (holder != null) {
            cancelAuto(s.uuid);
            s.autoPlay = false;
            gui.closeInventory(player);
            message(player, reason + "，ReLife 已暂停。输入 /relife 可继续当前进度。");
        }
        save(s);
    }

    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        cancelAuto(uuid);
        PlayerSession s = sessions.remove(uuid);
        if (s != null) {
            s.autoPlay = false;
            save(s);
        }
    }

    /** 插件卸载/关服：保存所有会话、停止自动任务并清理引用。 */
    public void shutdown() {
        shuttingDown = true;
        for (UUID uuid : new ArrayList<>(autoTasks.keySet())) {
            cancelAuto(uuid);
        }
        for (PlayerSession s : new ArrayList<>(sessions.values())) {
            s.autoPlay = false;
            store.saveAsync(s.uuid, SaveMapper.toDto(s));
        }
        for (UUID uuid : new ArrayList<>(sessions.keySet())) {
            Player p = plugin.getServer().getPlayer(uuid);
            if (p != null && p.isOnline()) {
                GuiHolder holder = gui.currentHolder(p);
                if (holder != null) {
                    holder.deactivate();
                    try {
                        p.closeInventory();
                    } catch (RuntimeException ignored) {
                    }
                }
            }
        }
        sessions.clear();
        loading.clear();
        store.stopAccepting();
    }

    public PlayerSession session(UUID uuid) {
        return sessions.get(uuid);
    }

    public int loadedSessions() {
        return sessions.size();
    }

    public int loadingSessions() {
        return loading.size();
    }

    public int activeAutoTasks() {
        return autoTasks.size();
    }

}
