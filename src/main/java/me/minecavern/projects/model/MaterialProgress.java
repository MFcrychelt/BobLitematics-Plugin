package me.minecavern.projects.model;

public class MaterialProgress {
    private final String itemKey; // "vanilla:DEEPSLATE" или "craftengine:minecavern:opal"
    private final int required;
    private int inStorage;
    private int placedInZone;

    public MaterialProgress(String itemKey, int required) {
        this.itemKey = itemKey;
        this.required = Math.max(1, required);
    }

    public String getItemKey() { return itemKey; }
    public int getRequired() { return required; }
    public int getInStorage() { return inStorage; }
    public int getPlacedInZone() { return placedInZone; }

    public void setCounts(int inStorage, int placedInZone) {
        this.inStorage = Math.max(0, inStorage);
        this.placedInZone = Math.max(0, placedInZone);
    }

    public int getEffectiveTotal() { return Math.min(required, inStorage + placedInZone); }
    public int getRemainingToGather() { return Math.max(0, required - (inStorage + placedInZone)); }
    public double getPercent() { return Math.min(100.0, (getEffectiveTotal() * 100.0) / required); }
    public boolean isComplete() { return (inStorage + placedInZone) >= required; }
}
