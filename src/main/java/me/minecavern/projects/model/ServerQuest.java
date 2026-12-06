package me.minecavern.projects.model;

import org.bukkit.Material;
import org.bukkit.boss.BarColor;
import org.bukkit.entity.EntityType;

import java.util.*;

public class ServerQuest {
    private final String id;
    private final String name;
    private final String description;
    private final QuestObjectiveType type;
    private final QuestMode mode;
    private final Material targetMaterial;
    private final EntityType targetEntity;
    private final int goal;
    private final BarColor barColor;
    private final double rewardMoney;
    private final List<String> rewardCommands;

    private int currentProgress = 0;
    private final Map<UUID, Integer> contributions = new HashMap<>();

    public ServerQuest(String id, String name, String description, QuestObjectiveType type, QuestMode mode,
                       Material targetMaterial, EntityType targetEntity, int goal, BarColor barColor,
                       double rewardMoney, List<String> rewardCommands) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.type = type;
        this.mode = mode;
        this.targetMaterial = targetMaterial;
        this.targetEntity = targetEntity;
        this.goal = Math.max(1, goal);
        this.barColor = barColor != null ? barColor : BarColor.YELLOW;
        this.rewardMoney = rewardMoney;
        this.rewardCommands = rewardCommands != null ? rewardCommands : List.of();
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public QuestObjectiveType getType() { return type; }
    public QuestMode getMode() { return mode; }
    public Material getTargetMaterial() { return targetMaterial; }
    public EntityType getTargetEntity() { return targetEntity; }
    public int getGoal() { return goal; }
    public BarColor getBarColor() { return barColor; }
    public double getRewardMoney() { return rewardMoney; }
    public List<String> getRewardCommands() { return rewardCommands; }

    public int getCurrentProgress() { return currentProgress; }
    public Map<UUID, Integer> getContributions() { return contributions; }

    public boolean addProgress(UUID playerId, int amount) {
        if (amount <= 0) return false;
        currentProgress = Math.min(goal, currentProgress + amount);
        contributions.merge(playerId, amount, Integer::sum);
        return currentProgress >= goal;
    }

    public double getRatio() {
        return Math.min(1.0, (double) currentProgress / goal);
    }

    public List<Map.Entry<UUID, Integer>> getTopContributors(int limit) {
        return contributions.entrySet().stream()
                .sorted(Map.Entry.<UUID, Integer>comparingByValue().reversed())
                .limit(limit)
                .toList();
    }
}
