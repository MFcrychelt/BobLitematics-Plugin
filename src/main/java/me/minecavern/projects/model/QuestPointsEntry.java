package me.minecavern.projects.model;

public class QuestPointsEntry {
    private final String playerName;
    private int materialPoints;
    private int progressPoints;

    public QuestPointsEntry(String playerName, int materialPoints, int progressPoints) {
        this.playerName = playerName;
        this.materialPoints = Math.max(0, materialPoints);
        this.progressPoints = Math.max(0, progressPoints);
    }

    public String getPlayerName() { return playerName; }
    public int getMaterialPoints() { return materialPoints; }
    public int getProgressPoints() { return progressPoints; }
    public int getTotalPoints() { return materialPoints + progressPoints; }

    public void addMaterialPoints(int delta) {
        this.materialPoints = Math.max(0, this.materialPoints + delta);
    }

    public void addProgressPoints(int delta) {
        this.progressPoints = Math.max(0, this.progressPoints + delta);
    }
}
