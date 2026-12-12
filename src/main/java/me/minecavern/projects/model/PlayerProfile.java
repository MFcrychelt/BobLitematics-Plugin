package me.minecavern.projects.model;

import java.util.UUID;

/**
 * Профиль игрока с 3 ветками специализаций (Снабженец, Каменщик, Декоратор) и вкладом в алмазах.
 */
public class PlayerProfile {
    private final UUID uuid;
    private String lastKnownName;
    private long supplierXp;
    private long masonXp;
    private long decoratorXp;
    private double totalDiamondImpact;
    private int earnedOrdersCount;

    public PlayerProfile(UUID uuid, String lastKnownName) {
        this.uuid = uuid;
        this.lastKnownName = lastKnownName != null ? lastKnownName : "Player";
    }

    public UUID getUuid() { return uuid; }
    public String getLastKnownName() { return lastKnownName; }
    public void setLastKnownName(String name) { if (name != null) this.lastKnownName = name; }

    public long getSupplierXp() { return supplierXp; }
    public void setSupplierXp(long xp) { this.supplierXp = Math.max(0, xp); }
    public void addSupplierXp(long delta) { if (delta > 0) this.supplierXp += delta; }

    public long getMasonXp() { return masonXp; }
    public void setMasonXp(long xp) { this.masonXp = Math.max(0, xp); }
    public void addMasonXp(long delta) { if (delta > 0) this.masonXp += delta; }

    public long getDecoratorXp() { return decoratorXp; }
    public void setDecoratorXp(long xp) { this.decoratorXp = Math.max(0, xp); }
    public void addDecoratorXp(long delta) { if (delta > 0) this.decoratorXp += delta; }

    public double getTotalDiamondImpact() { return totalDiamondImpact; }
    public void setTotalDiamondImpact(double v) { this.totalDiamondImpact = Math.max(0.0, v); }
    public void addDiamondImpact(double delta) { if (delta > 0 && Double.isFinite(delta)) this.totalDiamondImpact += delta; }

    public int getEarnedOrdersCount() { return earnedOrdersCount; }
    public void setEarnedOrdersCount(int c) { this.earnedOrdersCount = Math.max(0, c); }
    public void incrementEarnedOrders() { this.earnedOrdersCount++; }

    public int getSupplierLevel() { return xpToLevel(supplierXp); }
    public int getMasonLevel() { return xpToLevel(masonXp); }
    public int getDecoratorLevel() { return xpToLevel(decoratorXp); }

    public static int xpToLevel(long xp) {
        // Плавная прогрессия от Ур. 1 до Ур. 10 (100, 300, 700, 1400, 2500, 4200, 6800, 10500, 16000)
        long[] thresholds = {0, 100, 300, 700, 1400, 2500, 4200, 6800, 10500, 16000};
        int lvl = 1;
        for (int i = 1; i < thresholds.length; i++) {
            if (xp >= thresholds[i]) lvl = i + 1;
        }
        return lvl;
    }

    public static long nextLevelXp(int currentLevel) {
        long[] thresholds = {0, 100, 300, 700, 1400, 2500, 4200, 6800, 10500, 16000};
        if (currentLevel >= thresholds.length) return thresholds[thresholds.length - 1];
        return thresholds[Math.max(1, currentLevel)];
    }
}
