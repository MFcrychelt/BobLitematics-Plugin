package me.minecavern.projects.listener;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.QuestObjectiveType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerFishEvent;

public class QuestProgressListener implements Listener {
    private final MineCavernProjectsPlugin plugin;

    public QuestProgressListener(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        plugin.getQuestManager().recordProgress(event.getPlayer(), QuestObjectiveType.BLOCK_BREAK, event.getBlock().getType(), null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        plugin.getQuestManager().recordProgress(event.getPlayer(), QuestObjectiveType.BLOCK_PLACE, event.getBlockPlaced().getType(), null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDeath(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null) return;
        plugin.getQuestManager().recordProgress(killer, QuestObjectiveType.MOB_KILL, null, event.getEntityType(), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_FISH) {
            plugin.getQuestManager().recordProgress(event.getPlayer(), QuestObjectiveType.CATCH_FISH, null, null, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getRecipe() == null) return;
        plugin.getQuestManager().recordProgress(player, QuestObjectiveType.CRAFT_ITEM, event.getRecipe().getResult().getType(), null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent event) {
        plugin.getQuestManager().recordProgress(event.getEnchanter(), QuestObjectiveType.ENCHANT_ITEM, event.getItem().getType(), null, 1);
    }
}
