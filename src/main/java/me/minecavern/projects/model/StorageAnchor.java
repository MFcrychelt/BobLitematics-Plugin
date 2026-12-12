package me.minecavern.projects.model;

import org.bukkit.block.BlockFace;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class StorageAnchor {
    public enum AnchorMode {
        SINGLE, ROW, ROW_LEFT, ROW_RIGHT, WALL, MANUAL
    }

    private final String anchorId;
    private String categoryId;
    private final String worldName;
    private final int anchorX, anchorY, anchorZ;
    private Integer signX, signY, signZ;
    private AnchorMode mode;
    private BlockFace facing;
    private final Set<String> boundCoords = ConcurrentHashMap.newKeySet();

    public StorageAnchor(String anchorId, String categoryId, String worldName,
                         int anchorX, int anchorY, int anchorZ,
                         Integer signX, Integer signY, Integer signZ,
                         AnchorMode mode, BlockFace facing) {
        this.anchorId = anchorId;
        this.categoryId = categoryId;
        this.worldName = worldName;
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.anchorZ = anchorZ;
        this.signX = signX;
        this.signY = signY;
        this.signZ = signZ;
        this.mode = mode != null ? mode : AnchorMode.SINGLE;
        this.facing = facing != null ? facing : BlockFace.NORTH;
    }

    public String getAnchorId() { return anchorId; }
    public String getCategoryId() { return categoryId; }
    public void setCategoryId(String categoryId) { this.categoryId = categoryId; }
    public String getWorldName() { return worldName; }
    public int getAnchorX() { return anchorX; }
    public int getAnchorY() { return anchorY; }
    public int getAnchorZ() { return anchorZ; }
    public Integer getSignX() { return signX; }
    public Integer getSignY() { return signY; }
    public Integer getSignZ() { return signZ; }
    public boolean hasSign() { return signX != null && signY != null && signZ != null; }
    public AnchorMode getMode() { return mode; }
    public void setMode(AnchorMode mode) { this.mode = mode; }
    public BlockFace getFacing() { return facing; }
    public void setFacing(BlockFace facing) { this.facing = facing; }
    public Set<String> getBoundCoords() { return boundCoords; }
}
