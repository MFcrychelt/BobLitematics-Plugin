package me.minecavern.projects.model;

import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * Физический бартерный контракт: «Принести N материала → получить физическую награду (напр. 32 Алмаза)».
 */
public class BarterContract {
    private final String id;
    private final UUID creatorUuid;
    private final String creatorName;
    private final String requiredItemKey;
    private final int requiredAmount;
    private int deliveredAmount;
    private final ItemStack rewardItem; // Зарезервированная физическая награда
    private UUID claimerUuid;
    private String claimerName;
    private boolean completed;

    public BarterContract(String id, UUID creatorUuid, String creatorName,
                          String requiredItemKey, int requiredAmount, ItemStack rewardItem) {
        this.id = id;
        this.creatorUuid = creatorUuid;
        this.creatorName = creatorName;
        this.requiredItemKey = requiredItemKey;
        this.requiredAmount = Math.max(1, requiredAmount);
        this.rewardItem = rewardItem != null ? rewardItem.clone() : null;
    }

    public String getId() { return id; }
    public UUID getCreatorUuid() { return creatorUuid; }
    public String getCreatorName() { return creatorName; }
    public String getRequiredItemKey() { return requiredItemKey; }
    public int getRequiredAmount() { return requiredAmount; }
    public int getDeliveredAmount() { return deliveredAmount; }
    public void setDeliveredAmount(int deliveredAmount) { this.deliveredAmount = Math.max(0, deliveredAmount); }
    public void addDelivered(int delta) { this.deliveredAmount = Math.min(requiredAmount, Math.max(0, this.deliveredAmount + delta)); }
    public ItemStack getRewardItem() { return rewardItem != null ? rewardItem.clone() : null; }
    public UUID getClaimerUuid() { return claimerUuid; }
    public String getClaimerName() { return claimerName; }
    public void setClaimer(UUID uuid, String name) { this.claimerUuid = uuid; this.claimerName = name; }
    public boolean isClaimed() { return claimerUuid != null; }
    public boolean isCompleted() { return completed; }
    public void setCompleted(boolean completed) { this.completed = completed; }
    public int getRemaining() { return Math.max(0, requiredAmount - deliveredAmount); }
}
