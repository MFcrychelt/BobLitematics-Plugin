package me.minecavern.projects;

import me.minecavern.projects.model.BarterContract;
import me.minecavern.projects.model.PlayerProfile;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VanillaEconomyTest {

    @Test
    void playerProfileLevelScalingStaysBounded() {
        PlayerProfile profile = new PlayerProfile(UUID.randomUUID(), "Alex");
        assertEquals(1, profile.getSupplierLevel());
        profile.addSupplierXp(100000);
        assertEquals(10, profile.getSupplierLevel());
    }

    @Test
    void barterContractCompletionTracksProgress() {
        BarterContract contract = new BarterContract(
                "bc1", UUID.randomUUID(), "Foreman",
                "vanilla:STONE", 128, null
        );
        assertFalse(contract.isCompleted());
        assertEquals(0, contract.getDeliveredAmount());
        assertEquals(128, contract.getRemaining());
        contract.addDelivered(64);
        assertEquals(64, contract.getRemaining());
        contract.addDelivered(64);
        assertEquals(0, contract.getRemaining());
        contract.setCompleted(true);
        assertTrue(contract.isCompleted());
    }
}
