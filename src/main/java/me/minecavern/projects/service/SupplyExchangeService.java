package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.SupplyOrder;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.*;

/**
 * Биржа поставок строительных проектов:
 * - Прораб создаёт заявку на материал с наградой из фонда проекта (эскроу).
 * - Игроки берут заявку, приносят материал в сундук склада -> сканер подтверждает и выплачивает награду из фонда!
 */
public class SupplyExchangeService {
    private final MineCavernProjectsPlugin plugin;

    public SupplyExchangeService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    public SupplyOrder createOrder(BuildProject project, Player creator, String itemKey, int amount, double reward) {
        if (reward > 0 && project.getAvailableEscrowForSupply() < reward) {
            creator.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "В свободном фонде проекта недостаточно средств! Доступно: "
                    + (int) project.getAvailableEscrowForSupply() + " (пополните через /bob fund " + project.getId() + " <сумма>).");
            return null;
        }
        String orderId = "S" + (project.getSupplyOrders().size() + 1);
        SupplyOrder order = new SupplyOrder(orderId, project.getId(), itemKey, amount, reward, creator.getName());
        project.getSupplyOrders().put(orderId, order);
        plugin.getProjectManager().saveAll();

        String matName = plugin.getCustomItemService().prettyName(itemKey);
        Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Биржа поставок] " + me.minecavern.projects.util.BobTheme.IVORY + creator.getName()
                + me.minecavern.projects.util.BobTheme.SAND + " заказал " + me.minecavern.projects.util.BobTheme.SAGE + matName + " x" + amount
                + me.minecavern.projects.util.BobTheme.SLATE + " для «" + project.getDisplayName() + "»"
                + (reward > 0 ? me.minecavern.projects.util.BobTheme.EMERALD + " (Награда: " + (int) reward + " опалов)" : "")
                + me.minecavern.projects.util.BobTheme.SLATE + " • /bob supply take " + project.getId() + " " + orderId);
        return order;
    }

    public boolean claimOrder(BuildProject project, Player player, String orderId) {
        SupplyOrder order = project.getSupplyOrders().get(orderId.toUpperCase(Locale.ROOT));
        if (order == null || order.isCompleted()) return false;
        if (order.getClaimedBy() != null && !order.getClaimedBy().equalsIgnoreCase(player.getName())) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Эту заявку уже взял " + order.getClaimedBy() + ".");
            return false;
        }
        order.setClaimedBy(player.getName());
        plugin.getProjectManager().saveAll();
        player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "[Биржа] Вы взяли заявку " + order.getOrderId() + ": "
                + plugin.getCustomItemService().prettyName(order.getItemKey()) + " x" + order.getRemaining()
                + ". Положите ресурсы в сундук склада зоны!");
        return true;
    }

    public boolean cancelOrder(BuildProject project, String orderId) {
        SupplyOrder removed = project.getSupplyOrders().remove(orderId.toUpperCase(Locale.ROOT));
        if (removed == null) return false;
        plugin.getProjectManager().saveAll();
        return true;
    }

    /**
     * Вызывается при закрытии сундука склада, если игрок положил материалы (delta > 0).
     */
    public void onMaterialDeposited(BuildProject project, Player player, String itemKey, int delta) {
        if (delta <= 0) return;
        for (SupplyOrder order : project.getSupplyOrders().values()) {
            if (order.isCompleted()) continue;
            if (!order.getItemKey().equals(itemKey)) continue;
            if (order.getClaimedBy() != null && !order.getClaimedBy().equalsIgnoreCase(player.getName())) continue;

            // Если заявка ничья — автоматически закрепляем за тем, кто принёс
            if (order.getClaimedBy() == null) order.setClaimedBy(player.getName());
            int apply = Math.min(delta, order.getRemaining());
            boolean done = order.addDelivered(apply);
            delta -= apply;

            if (done) {
                payOutOrder(project, order, player);
            } else {
                player.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "[Биржа " + order.getOrderId() + "] Засчитано +" + apply
                        + " (осталось " + order.getRemaining() + ").");
            }
            plugin.getProjectManager().saveAll();
            if (delta <= 0) break;
        }
    }

    private void payOutOrder(BuildProject project, SupplyOrder order, Player player) {
        double reward = order.getRewardAmount();
        if (reward > 0 && plugin.getEconomy() != null) {
            double payable = Math.min(reward, project.getRewardPool());
            if (payable > 0) {
                project.setRewardPool(project.getRewardPool() - payable);
                plugin.getEconomy().depositPlayer(player, payable);
            }
        }
        plugin.getSeasonLeagueService().recordSupplyClosed(player.getName());
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.3f);
        Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.EMERALD + "✔ [Биржа поставок] " + me.minecavern.projects.util.BobTheme.IVORY + player.getName()
                + me.minecavern.projects.util.BobTheme.SLATE + " закрыл поставку " + me.minecavern.projects.util.BobTheme.SAGE + plugin.getCustomItemService().prettyName(order.getItemKey())
                + " x" + order.getRequiredAmount() + me.minecavern.projects.util.BobTheme.SLATE + " для «" + project.getDisplayName() + "»"
                + (reward > 0 ? me.minecavern.projects.util.BobTheme.COPPER + " и получил " + (int) reward + " опалов из фонда!" : "!"));
    }
}
