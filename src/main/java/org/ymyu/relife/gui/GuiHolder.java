package org.ymyu.relife.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 用于识别本插件容器，并保存打开时的槽位动作表。 */
public final class GuiHolder implements InventoryHolder {
    private final UUID owner;
    private final Map<Integer, GuiAction> actions;
    private Inventory inventory;
    private boolean active = true;

    public GuiHolder(UUID owner, Map<Integer, GuiAction> actions) {
        this.owner = owner;
        this.actions = new HashMap<>(actions);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    public UUID owner() {
        return owner;
    }

    public GuiAction actionAt(int slot) {
        return actions.get(slot);
    }

    public boolean active() {
        return active;
    }

    public void deactivate() {
        active = false;
    }
}
