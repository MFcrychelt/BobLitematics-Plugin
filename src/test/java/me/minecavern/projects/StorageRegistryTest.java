package me.minecavern.projects;

import me.minecavern.projects.model.StorageCategory;
import me.minecavern.projects.model.StorageRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StorageRegistryTest {

    @Test
    void coordKeyAndRegistryConstraintsWork() {
        StorageRegistry reg = new StorageRegistry();
        String key = StorageRegistry.coordKey("World", 10, 65, -20);
        assertEquals("world:10:65:-20", key);
        assertFalse(reg.isWhitelistedMode());

        reg.setMaxRowLength(999);
        assertEquals(64, reg.getMaxRowLength());
        reg.setMaxRowLength(1);
        assertEquals(4, reg.getMaxRowLength());
    }

    @Test
    void categoryAllowsWhitelistedItemKey() {
        StorageCategory cat = new StorageCategory("wood", "Дерево", null, false);
        cat.getAllowedItemKeys().add("vanilla:OAK_PLANKS");
        assertTrue(cat.allows("vanilla:OAK_PLANKS", null, false));
        assertFalse(cat.allows("vanilla:DIRT", null, false));
    }
}
