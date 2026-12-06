package me.minecavern.projects.model;

public class SeasonLeagueEntry {
    private final String playerName;
    private int netBlocks;
    private double fundedAmount;
    private int closedSupplies;

    public SeasonLeagueEntry(String playerName, int netBlocks, double fundedAmount, int closedSupplies) {
        this.playerName = playerName;
        this.netBlocks = Math.max(0, netBlocks);
        this.fundedAmount = Math.max(0.0, fundedAmount);
        this.closedSupplies = Math.max(0, closedSupplies);
    }

    public String getPlayerName() { return playerName; }
    public int getNetBlocks() { return netBlocks; }
    public double getFundedAmount() { return fundedAmount; }
    public int getClosedSupplies() { return closedSupplies; }

    public void addBlocks(int delta) { this.netBlocks = Math.max(0, this.netBlocks + delta); }
    public void addFund(double amount) { this.fundedAmount = Math.max(0.0, this.fundedAmount + amount); }
    public void addSupply() { this.closedSupplies++; }

    public int getTotalScore() {
        return netBlocks + (int) Math.round(fundedAmount * 0.5) + (closedSupplies * 25);
    }

    public String getTierName() {
        int s = getTotalScore();
        if (s >= 5000) return "§dЛегенда";
        if (s >= 2000) return "§bПлатина";
        if (s >= 800) return "§6Золото";
        if (s >= 250) return "§7Серебро";
        return "§cБронза";
    }
}
