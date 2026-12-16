package org.ymyu.relife.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 只读的参考游戏数据。Map 保持上游生成文件的顺序，List 顺序对随机权重平局具有意义。
 */
public final class GameData {
    private final Map<Integer, Talent> talents;
    private final List<Talent> talentList;
    private final Map<Integer, CharacterDef> characters;
    private final List<CharacterDef> characterList;
    private final Map<Integer, EventDef> events;
    private final List<EventDef> eventList;
    private final Map<Integer, AgePool> ages;
    private final Map<Integer, AchievementDef> achievements;
    private final List<AchievementDef> achievementList;
    private final List<SpecialThanks> specialThanks;

    public GameData(
            List<Talent> talents,
            List<CharacterDef> characters,
            List<EventDef> events,
            List<AgePool> ages,
            List<AchievementDef> achievements,
            List<SpecialThanks> specialThanks
    ) {
        this.talentList = List.copyOf(talents);
        this.characterList = List.copyOf(characters);
        this.eventList = List.copyOf(events);
        this.achievementList = List.copyOf(achievements);
        this.specialThanks = List.copyOf(specialThanks);

        Map<Integer, Talent> tm = new LinkedHashMap<>();
        for (Talent t : this.talentList) {
            tm.put(t.id(), t);
        }
        this.talents = Collections.unmodifiableMap(tm);

        Map<Integer, CharacterDef> cm = new LinkedHashMap<>();
        for (CharacterDef c : this.characterList) {
            cm.put(c.id(), c);
        }
        this.characters = Collections.unmodifiableMap(cm);

        Map<Integer, EventDef> em = new LinkedHashMap<>();
        for (EventDef e : this.eventList) {
            em.put(e.id(), e);
        }
        this.events = Collections.unmodifiableMap(em);

        Map<Integer, AgePool> am = new LinkedHashMap<>();
        for (AgePool a : ages) {
            am.put(a.age(), a);
        }
        this.ages = Collections.unmodifiableMap(am);

        Map<Integer, AchievementDef> achm = new LinkedHashMap<>();
        for (AchievementDef a : this.achievementList) {
            achm.put(a.id(), a);
        }
        this.achievements = Collections.unmodifiableMap(achm);
    }

    public Map<Integer, Talent> talents() {
        return talents;
    }

    public List<Talent> talentList() {
        return talentList;
    }

    public Map<Integer, CharacterDef> characters() {
        return characters;
    }

    public List<CharacterDef> characterList() {
        return characterList;
    }

    public Map<Integer, EventDef> events() {
        return events;
    }

    public List<EventDef> eventList() {
        return eventList;
    }

    public AgePool age(int age) {
        return ages.get(age);
    }

    public Map<Integer, AgePool> ages() {
        return ages;
    }

    public Map<Integer, AchievementDef> achievements() {
        return achievements;
    }

    public List<AchievementDef> achievementList() {
        return achievementList;
    }

    public List<SpecialThanks> specialThanks() {
        return specialThanks;
    }

    public AchievementDef achievement(int id) {
        return achievements.get(id);
    }

    public Talent talent(int id) {
        return talents.get(id);
    }

    public EventDef event(int id) {
        return events.get(id);
    }

    public CharacterDef character(int id) {
        return characters.get(id);
    }

    public List<AchievementDef> achievementsAt(String opportunity) {
        List<AchievementDef> result = new ArrayList<>();
        for (AchievementDef a : achievementList) {
            if (a.opportunity().equals(opportunity)) {
                result.add(a);
            }
        }
        return result;
    }
}
