package me.minecavern.projects.model;

import org.bukkit.configuration.ConfigurationSection;

public class SchematicVersion {
    private final int version;
    private final String historyFileName;
    private final String sha256;
    private final String uploadedBy;
    private final String timestamp;
    private final int blockTypes;
    private final int totalBlocks;
    private boolean approved;

    public SchematicVersion(int version, String historyFileName, String sha256, String uploadedBy,
                            String timestamp, int blockTypes, int totalBlocks, boolean approved) {
        this.version = version;
        this.historyFileName = historyFileName;
        this.sha256 = sha256;
        this.uploadedBy = uploadedBy;
        this.timestamp = timestamp;
        this.blockTypes = blockTypes;
        this.totalBlocks = totalBlocks;
        this.approved = approved;
    }

    public int getVersion() { return version; }
    public String getHistoryFileName() { return historyFileName; }
    public String getSha256() { return sha256; }
    public String getShortHash() { return sha256 != null && sha256.length() > 10 ? sha256.substring(0, 10) : String.valueOf(sha256); }
    public String getUploadedBy() { return uploadedBy; }
    public String getTimestamp() { return timestamp; }
    public int getBlockTypes() { return blockTypes; }
    public int getTotalBlocks() { return totalBlocks; }
    public boolean isApproved() { return approved; }
    public void setApproved(boolean approved) { this.approved = approved; }

    public void saveTo(ConfigurationSection sec) {
        sec.set("file", historyFileName);
        sec.set("sha256", sha256);
        sec.set("uploaded-by", uploadedBy);
        sec.set("timestamp", timestamp);
        sec.set("block-types", blockTypes);
        sec.set("total-blocks", totalBlocks);
        sec.set("approved", approved);
    }

    public static SchematicVersion loadFrom(int version, ConfigurationSection sec) {
        if (sec == null) return null;
        return new SchematicVersion(
                version,
                sec.getString("file", "v" + version + ".litematic"),
                sec.getString("sha256", ""),
                sec.getString("uploaded-by", "Server"),
                sec.getString("timestamp", ""),
                sec.getInt("block-types", 0),
                sec.getInt("total-blocks", 0),
                sec.getBoolean("approved", true)
        );
    }
}
