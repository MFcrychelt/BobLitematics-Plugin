package me.minecavern.projects.model;

public class BuilderStat {
    private final String playerName;
    private int placed;
    private int broken;

    public BuilderStat(String playerName, int placed, int broken) {
        this.playerName = playerName;
        this.placed = Math.max(0, placed);
        this.broken = Math.max(0, broken);
    }

    public String getPlayerName() { return playerName; }
    public int getPlaced() { return placed; }
    public int getBroken() { return broken; }

    public int getNetPlaced() {
        return Math.max(0, placed - broken);
    }

    public void addPlaced(int amount) {
        this.placed = Math.max(0, this.placed + amount);
    }

    public void addBroken(int amount) {
        this.broken = Math.max(0, this.broken + amount);
    }
}
