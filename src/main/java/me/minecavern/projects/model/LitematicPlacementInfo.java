package me.minecavern.projects.model;

import org.bukkit.configuration.ConfigurationSection;

public class LitematicPlacementInfo {
    private final String fileName;
    private final String worldName;
    private final int originX, originY, originZ;
    private final String rotation;
    private final String mirror;

    // Синхронизируемое состояние отображения по слоям (Litematica LayerRange)
    private String layerMode = "ALL";       // ALL, SINGLE_LAYER, ALL_BELOW, ALL_ABOVE, LAYER_RANGE
    private String layerAxis = "Y";         // X, Y, Z
    private int layerSingle = 0;
    private int layerBelow = 0;
    private int layerAbove = 0;
    private int layerRangeMin = 0;
    private int layerRangeMax = 0;

    public LitematicPlacementInfo(String fileName, String worldName, int originX, int originY, int originZ,
                                  String rotation, String mirror) {
        this.fileName = fileName;
        this.worldName = worldName;
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.rotation = rotation != null ? rotation : "NONE";
        this.mirror = mirror != null ? mirror : "NONE";
    }

    public void setLayerState(String mode, String axis, int single, int below, int above, int rangeMin, int rangeMax) {
        this.layerMode = (mode != null && !mode.isBlank()) ? mode : "ALL";
        this.layerAxis = (axis != null && !axis.isBlank()) ? axis : "Y";
        this.layerSingle = single;
        this.layerBelow = below;
        this.layerAbove = above;
        this.layerRangeMin = rangeMin;
        this.layerRangeMax = rangeMax;
    }

    public LitematicPlacementInfo shifted(int dx, int dy, int dz) {
        LitematicPlacementInfo copy = new LitematicPlacementInfo(
                fileName, worldName, originX + dx, originY + dy, originZ + dz, rotation, mirror);
        copy.setLayerState(layerMode, layerAxis, layerSingle + dy, layerBelow + dy, layerAbove + dy,
                layerRangeMin + dy, layerRangeMax + dy);
        return copy;
    }

    public String getFileName() { return fileName; }
    public String getWorldName() { return worldName; }
    public int getOriginX() { return originX; }
    public int getOriginY() { return originY; }
    public int getOriginZ() { return originZ; }
    public String getRotation() { return rotation; }
    public String getMirror() { return mirror; }

    public String getLayerMode() { return layerMode; }
    public String getLayerAxis() { return layerAxis; }
    public int getLayerSingle() { return layerSingle; }
    public int getLayerBelow() { return layerBelow; }
    public int getLayerAbove() { return layerAbove; }
    public int getLayerRangeMin() { return layerRangeMin; }
    public int getLayerRangeMax() { return layerRangeMax; }

    public void saveTo(ConfigurationSection sec) {
        sec.set("file", fileName);
        sec.set("world", worldName);
        sec.set("originX", originX); sec.set("originY", originY); sec.set("originZ", originZ);
        sec.set("rotation", rotation); sec.set("mirror", mirror);
        sec.set("layer.mode", layerMode);
        sec.set("layer.axis", layerAxis);
        sec.set("layer.single", layerSingle);
        sec.set("layer.below", layerBelow);
        sec.set("layer.above", layerAbove);
        sec.set("layer.rangeMin", layerRangeMin);
        sec.set("layer.rangeMax", layerRangeMax);
    }

    public static LitematicPlacementInfo loadFrom(ConfigurationSection sec) {
        if (sec == null || !sec.contains("file")) return null;
        LitematicPlacementInfo info = new LitematicPlacementInfo(
                sec.getString("file"), sec.getString("world", "world_new"),
                sec.getInt("originX"), sec.getInt("originY"), sec.getInt("originZ"),
                sec.getString("rotation", "NONE"), sec.getString("mirror", "NONE")
        );
        info.setLayerState(
                sec.getString("layer.mode", "ALL"),
                sec.getString("layer.axis", "Y"),
                sec.getInt("layer.single", 0),
                sec.getInt("layer.below", 0),
                sec.getInt("layer.above", 0),
                sec.getInt("layer.rangeMin", 0),
                sec.getInt("layer.rangeMax", 0)
        );
        return info;
    }
}
