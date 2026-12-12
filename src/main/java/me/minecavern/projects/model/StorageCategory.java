package me.minecavern.projects.model;

import org.bukkit.Material;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class StorageCategory {
    private final String id;
    private String displayName;
    private Material icon;
    private final Set<String> allowedItemKeys = ConcurrentHashMap.newKeySet();
    private boolean allowAllProjectMaterials;

    public StorageCategory(String id, String displayName, Material icon, boolean allowAllProjectMaterials) {
        this.id = id.toLowerCase(Locale.ROOT);
        this.displayName = displayName != null && !displayName.isBlank() ? displayName : id;
        this.icon = icon != null ? icon : Material.CHEST;
        this.allowAllProjectMaterials = allowAllProjectMaterials;
    }

    public String getId() { return id; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public Material getIcon() { return icon != null ? icon : Material.CHEST; }
    public void setIcon(Material icon) { this.icon = icon != null ? icon : Material.CHEST; }
    public Set<String> getAllowedItemKeys() { return allowedItemKeys; }
    public boolean isAllowAllProjectMaterials() { return allowAllProjectMaterials; }
    public void setAllowAllProjectMaterials(boolean allowAllProjectMaterials) { this.allowAllProjectMaterials = allowAllProjectMaterials; }

    public boolean allows(String itemKey, BuildProject project, boolean onlyRequiredInSchematic) {
        if (itemKey == null || itemKey.isBlank()) return false;
        if (allowAllProjectMaterials) {
            if (!onlyRequiredInSchematic || project == null || project.getRequiredItems().isEmpty()) return true;
            return project.getRequiredItems().containsKey(itemKey);
        }
        if (!allowedItemKeys.contains(itemKey)) return false;
        if (onlyRequiredInSchematic && project != null && !project.getRequiredItems().isEmpty()) {
            return project.getRequiredItems().containsKey(itemKey);
        }
        return true;
    }
}
