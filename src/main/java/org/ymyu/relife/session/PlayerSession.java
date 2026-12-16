package org.ymyu.relife.session;

import org.ymyu.relife.engine.AllocationRules;
import org.ymyu.relife.engine.BaseChara;
import org.ymyu.relife.engine.GameLog;
import org.ymyu.relife.engine.GameState;
import org.ymyu.relife.engine.LifeRecord;
import org.ymyu.relife.engine.PickResult;
import org.ymyu.relife.engine.ProfileState;
import org.ymyu.relife.engine.Prop;
import org.ymyu.relife.engine.SpecialThanks;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/**
 * 单名玩家的会话模型（纯数据，不含 Bukkit 对象）。所有字段只在服务器主线程读写；
 * 存档快照通过 SaveMapper 在写线程序列化。
 */
public final class  PlayerSession {
    public final UUID uuid;
    public final ProfileState profile = new ProfileState();
    public Phase phase = Phase.HOME;
    public Mode mode;

    // 天赋抽取 / 分配
    public List<Integer> pulledTalents = new ArrayList<>();
    public List<Integer> pickedOrder = new ArrayList<>();
    public PickResult pickResult;
    public EnumMap<Prop, Integer> allocation = AllocationRules.zeroAllocation();

    // 名人模式
    public int charaTimes;
    public LinkedHashMap<Integer, Integer> charaDrawns = new LinkedHashMap<>();
    public List<Integer> charaPulled = new ArrayList<>();
    public String charaSelectedType;
    public Integer charaSelectedId;
    public boolean charaUniqueAvailable;

    // 进行中/已结算的人生
    public GameState gameState;
    public List<GameLog> logs = new ArrayList<>();
    public double summaryScore;
    public List<Integer> summaryLocked = new ArrayList<>();
    public String errorMessage;

    // 跨人生数据
    public BaseChara uniqueChara;
    public List<LifeRecord> history = new ArrayList<>();

    // 纯界面状态（不持久化或按归一化策略处理）
    public String confirmKind;
    public int uiPage;
    public int playViewLog = -1;
    public int playViewPage;
    public boolean autoPlay;
    public List<SpecialThanks> thanksOrder = new ArrayList<>();
    public long lastClickNanos;

    public PlayerSession(UUID uuid) {
        this.uuid = uuid;
    }

    public boolean isFeaturesUnlocked(int unlockRuns) {
        return profile.times >= unlockRuns;
    }

    /** 放弃/完成当前这一轮，保留档案、历史、唯一角色。 */
    public void clearRun() {
        mode = null;
        pulledTalents = new ArrayList<>();
        pickedOrder = new ArrayList<>();
        pickResult = null;
        allocation = AllocationRules.zeroAllocation();
        charaTimes = 0;
        charaDrawns = new LinkedHashMap<>();
        charaPulled = new ArrayList<>();
        charaSelectedType = null;
        charaSelectedId = null;
        charaUniqueAvailable = false;
        gameState = null;
        logs = new ArrayList<>();
        summaryScore = 0;
        summaryLocked = new ArrayList<>();
        errorMessage = null;
        confirmKind = null;
        uiPage = 0;
        playViewLog = -1;
        playViewPage = 0;
        autoPlay = false;
        thanksOrder = new ArrayList<>();
    }

    public boolean hasActiveRun() {
        return phase == Phase.CHARA || phase == Phase.PICK || phase == Phase.ALLOC
                || phase == Phase.PLAY || phase == Phase.SUMMARY || phase == Phase.ERROR;
    }
}
