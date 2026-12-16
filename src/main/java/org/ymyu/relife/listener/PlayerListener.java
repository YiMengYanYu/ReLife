package org.ymyu.relife.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.ymyu.relife.ReLife;
import org.ymyu.relife.compat.InventoryCompat;
import org.ymyu.relife.gui.GuiHolder;

/**
 * 仅监听与 ReLife 自身会话相关的事件。GUI 打开时取消一切容器点击/拖拽，防止玩家物品被误移动。
 */
public final class PlayerListener implements Listener {
    private final ReLife plugin;

    public PlayerListener(ReLife plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        Inventory top = InventoryCompat.topInventory(event.getView());
        if (top == null) {
            return;
        }
        if (!(top.getHolder() instanceof GuiHolder holder)) {
            return;
        }
        // 取消所有点击（包括 Shift 点击、数字键、收集光标等），ReLife 菜单绝不会改动玩家背包。
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (!holder.owner().equals(player.getUniqueId())) {
            return;
        }
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0 || rawSlot >= top.getSize()) {
            return;
        }
        try {
            plugin.players().handleGuiClick(player, holder, rawSlot);
        } catch (RuntimeException ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "处理容器点击事件异常（本玩家本次操作已忽略）: " + player.getName(), ex);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        Inventory top = InventoryCompat.topInventory(event.getView());
        if (top != null && top.getHolder() instanceof GuiHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof GuiHolder holder)) {
            return;
        }
        if (!holder.active()) {
            return; // 内部切换界面或插件关闭
        }
        if (event.getPlayer() instanceof Player player) {
            try {
                plugin.players().handleGuiClosed(player, holder);
            } catch (RuntimeException ex) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "处理关闭容器事件异常: " + player.getName(), ex);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        try {
            plugin.players().handleQuit(event.getPlayer());
        } catch (RuntimeException ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "处理玩家退出保存异常: " + event.getPlayer().getName(), ex);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        try {
            plugin.players().pauseForDisruption(event.getEntity(), "你已死亡");
        } catch (RuntimeException ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "处理玩家死亡暂停异常", ex);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        try {
            plugin.players().pauseForDisruption(event.getPlayer(), "你已切换世界");
        } catch (RuntimeException ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "处理切换世界暂停异常", ex);
        }
    }
}
