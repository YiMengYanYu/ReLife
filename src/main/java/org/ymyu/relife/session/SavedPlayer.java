package org.ymyu.relife.session;

import java.util.ArrayList;
import java.util.List;

/** Gson 存档 DTO。schemaVersion 用于后续迁移与不兼容保护。 */
public final class SavedPlayer {
    public static final int SCHEMA_VERSION = 1;
    public int schemaVersion = SCHEMA_VERSION;
    public ProfileDto profile = new ProfileDto();
    public String phase = Phase.HOME.name();
    public String mode;
    public List<Integer> pulledTalents = new ArrayList<>();
    public List<Integer> pickedOrder = new ArrayList<>();
    public PickDto pickResult;
    public AllocationDto allocation;
    public int charaTimes;
    public List<IntPairDto> charaDrawns = new ArrayList<>();
    public List<Integer> charaPulled = new ArrayList<>();
    public String charaSelectedType;
    public Integer charaSelectedId;
    public boolean charaUniqueAvailable;
    public StateDto state;
    public List<LogDto> logs = new ArrayList<>();
    public double summaryScore;
    public List<Integer> summaryLocked = new ArrayList<>();
    public String errorMessage;
    public BaseCharaDto uniqueChara;
    public List<LifeRecordDto> history = new ArrayList<>();

    public static final class ProfileDto {
        public int times;
        public List<Integer> locked = new ArrayList<>();
        public List<Integer> talents = new ArrayList<>();
        public List<Integer> events = new ArrayList<>();
        public List<Integer> achievements = new ArrayList<>();
        public PropDto highest;
        public PropDto lowest;
    }

    public static final class PropDto {
        public double age;
        public double charm;
        public double intelligence;
        public double strength;
        public double money;
        public double spirit;
    }

    public static final class PickDto {
        public List<Integer> talents = new ArrayList<>();
        public List<ChainDto> chains = new ArrayList<>();
        public List<PointDto> source = new ArrayList<>();
        public int additionalPoints;
    }

    public static final class ChainDto {
        public int original;
        public List<Integer> replacements = new ArrayList<>();
    }

    public static final class PointDto {
        public int talent;
        public int points;
    }

    public static final class AllocationDto {
        public int charm;
        public int intelligence;
        public int strength;
        public int money;
    }

    public static final class StateDto {
        public PropDto current;
        public PropDto highest;
        public PropDto lowest;
        public double life;
        public List<Integer> talents = new ArrayList<>();
        public List<Integer> events = new ArrayList<>();
        public List<Integer> achievements = new ArrayList<>();
        public List<IntPairDto> talentTriggers = new ArrayList<>();
    }

    public static final class IntPairDto {
        public int key;
        public int value;
    }

    public static final class LogDto {
        public int index;
        public double age;
        public List<Integer> eventIds = new ArrayList<>();
        public List<Integer> talentIds = new ArrayList<>();
        public List<Integer> achievementIds = new ArrayList<>();
        public List<String> narratives = new ArrayList<>();
        public PropDto propsAfter;
    }

    public static final class BaseCharaDto {
        public double charm;
        public double intelligence;
        public double strength;
        public double money;
        public List<Integer> talents = new ArrayList<>();
    }

    public static final class LifeRecordDto {
        public int runNumber;
        public double age;
        public double summary;
        public PropDto highest;
        public List<Integer> talents = new ArrayList<>();
        public List<Integer> achievements = new ArrayList<>();
        public String finishedAt;
    }
}
