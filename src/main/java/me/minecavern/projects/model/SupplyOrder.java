package me.minecavern.projects.model;

import org.bukkit.configuration.ConfigurationSection;

public class SupplyOrder {
    private final String orderId;
    private final String projectId;
    private final String itemKey;
    private final int requiredAmount;
    private int deliveredAmount;
    private final double rewardAmount;
    private final String createdBy;
    private String claimedBy;
    private boolean completed;

    public SupplyOrder(String orderId, String projectId, String itemKey, int requiredAmount,
                       double rewardAmount, String createdBy) {
        this.orderId = orderId;
        this.projectId = projectId;
        this.itemKey = itemKey;
        this.requiredAmount = Math.max(1, requiredAmount);
        this.rewardAmount = Math.max(0.0, rewardAmount);
        this.createdBy = createdBy;
    }

    public String getOrderId() { return orderId; }
    public String getProjectId() { return projectId; }
    public String getItemKey() { return itemKey; }
    public int getRequiredAmount() { return requiredAmount; }
    public int getDeliveredAmount() { return deliveredAmount; }
    public double getRewardAmount() { return rewardAmount; }
    public String getCreatedBy() { return createdBy; }
    public String getClaimedBy() { return claimedBy; }
    public boolean isCompleted() { return completed; }

    public void setClaimedBy(String claimedBy) { this.claimedBy = claimedBy; }
    public void setCompleted(boolean completed) { this.completed = completed; }

    public int getRemaining() { return Math.max(0, requiredAmount - deliveredAmount); }

    public boolean addDelivered(int delta) {
        this.deliveredAmount = Math.max(0, this.deliveredAmount + delta);
        if (this.deliveredAmount >= requiredAmount) {
            this.completed = true;
            return true;
        }
        return false;
    }

    public void saveTo(ConfigurationSection sec) {
        sec.set("project-id", projectId);
        sec.set("item-key", itemKey);
        sec.set("required", requiredAmount);
        sec.set("delivered", deliveredAmount);
        sec.set("reward", rewardAmount);
        sec.set("created-by", createdBy);
        if (claimedBy != null) sec.set("claimed-by", claimedBy);
        sec.set("completed", completed);
    }

    public static SupplyOrder loadFrom(String orderId, ConfigurationSection sec) {
        if (sec == null) return null;
        SupplyOrder o = new SupplyOrder(
                orderId,
                sec.getString("project-id", ""),
                sec.getString("item-key", "vanilla:STONE"),
                sec.getInt("required", 64),
                sec.getDouble("reward", 0.0),
                sec.getString("created-by", "Server")
        );
        o.deliveredAmount = sec.getInt("delivered", 0);
        o.claimedBy = sec.getString("claimed-by");
        o.completed = sec.getBoolean("completed", false);
        return o;
    }
}
