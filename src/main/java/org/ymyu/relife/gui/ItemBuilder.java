package org.ymyu.relife.gui;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** 原生物品图标 + 名称 + Lore 的轻量构建器，不使用任何资源包/自定义模型数据。 */
public final class ItemBuilder {
    private static volatile Enchantment glowEnchantment;
    private static volatile boolean glowResolved;
    private static final String[] GLOW_FIELD_CANDIDATES = {"UNBREAKING", "LUCK", "SHARPNESS", "DURABILITY"};

    private ItemBuilder() {
    }

    /**
     * 1.21+ 的附魔改为数据驱动注册表，部分旧静态字段（如 LUCK）可能被移除。
     * 只用于视觉高亮，按候选名在运行期取仍存在的公共附魔常量；取不到时不加光效。
     */
    private static Enchantment resolveGlowEnchantment() {
        if (!glowResolved) {
            synchronized (ItemBuilder.class) {
                if (!glowResolved) {
                    for (String name : GLOW_FIELD_CANDIDATES) {
                        try {
                            Field field = Enchantment.class.getField(name);
                            Object value = field.get(null);
                            if (value instanceof Enchantment enchantment) {
                                glowEnchantment = enchantment;
                                break;
                            }
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                            // 尝试下一个候选名
                        }
                    }
                    glowResolved = true;
                }
            }
        }
        return glowEnchantment;
    }

    public static ItemStack item(Material material, String name, List<String> lore, boolean glow) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name == null ? " " : name);
            if (lore != null && !lore.isEmpty()) {
                meta.setLore(new ArrayList<>(lore));
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);
            if (glow) {
                Enchantment glowEnchant = resolveGlowEnchantment();
                if (glowEnchant != null) {
                    try {
                        meta.addEnchant(glowEnchant, 1, true);
                        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
                    } catch (RuntimeException | LinkageError ignored) {
                        // 光效属于装饰，不影响物品名称/Lore/操作
                    }
                }
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public static ItemStack item(Material material, String name) {
        return item(material, name, null, false);
    }
}
