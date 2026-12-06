package me.minecavern.projects.model;

import java.time.LocalTime;
import java.util.*;

/**
 * Квест на прогресс стройки в заданном временном окне (например, с 16:00 до 20:00 достичь +25% постройки).
 */
public class ProgressSprintQuest {
    private final String projectId;
    private final String ownerName;
    private final LocalTime startTime;
    private final LocalTime endTime;
    private final double targetDeltaPercent;
    private final int rewardPointsPool;

    private boolean started = false;
    private boolean finished = false;
    private double startBuiltPercent = 0.0;
    private final Map<String, Integer> sprintPlacedBlocks = new HashMap<>(); // lowercase player -> net blocks
    private final Map<String, String> properNames = new HashMap<>();

    public ProgressSprintQuest(String projectId, String ownerName, LocalTime startTime, LocalTime endTime,
                               double targetDeltaPercent, int rewardPointsPool) {
        this.projectId = projectId.toLowerCase(Locale.ROOT);
        this.ownerName = ownerName;
        this.startTime = startTime;
        this.endTime = endTime;
        this.targetDeltaPercent = Math.max(1.0, Math.min(100.0, targetDeltaPercent));
        this.rewardPointsPool = Math.max(50, rewardPointsPool);
    }

    public String getProjectId() { return projectId; }
    public String getOwnerName() { return ownerName; }
    public LocalTime getStartTime() { return startTime; }
    public LocalTime getEndTime() { return endTime; }
    public double getTargetDeltaPercent() { return targetDeltaPercent; }
    public int getRewardPointsPool() { return rewardPointsPool; }
    public boolean isStarted() { return started; }
    public boolean isFinished() { return finished; }
    public double getStartBuiltPercent() { return startBuiltPercent; }

    public void markStarted(double currentBuiltPercent) {
        this.started = true;
        this.startBuiltPercent = currentBuiltPercent;
    }

    public void markFinished() {
        this.finished = true;
    }

    public void recordBlock(String playerName, int delta) {
        if (!started || finished) return;
        String key = playerName.toLowerCase(Locale.ROOT);
        properNames.put(key, playerName);
        sprintPlacedBlocks.merge(key, delta, (a, b) -> Math.max(0, a + b));
    }

    public List<Map.Entry<String, Integer>> getTopSprintBuilders(int limit) {
        return sprintPlacedBlocks.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(limit)
                .map(e -> Map.entry(properNames.getOrDefault(e.getKey(), e.getKey()), e.getValue()))
                .toList();
    }

    public boolean isWithinWindow(LocalTime now) {
        if (!endTime.isBefore(startTime)) {
            return !now.isBefore(startTime) && now.isBefore(endTime);
        }
        // Переход через полночь (например, 22:00 - 02:00)
        return !now.isBefore(startTime) || now.isBefore(endTime);
    }

    public boolean isPastEnd(LocalTime now) {
        if (!endTime.isBefore(startTime)) {
            return !now.isBefore(endTime);
        }
        return !now.isBefore(endTime) && now.isBefore(startTime);
    }
}
