package org.ymyu.relife.compat;

import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;

import java.lang.reflect.Method;

/**
 * 跨版本读取当前打开容器顶部的公共 API 适配。
 *
 * <p>Spigot 1.21 把 {@code InventoryView} 从 class 改成 interface。用 1.20.1 API 编译的
 * 直接调用（invokevirtual）在 1.21+ 会抛 IncompatibleClassChangeError；反之用新 API 编译的
 * invokeinterface 在 1.20.1 上同样失败。因此这里不直接调用其方法，而是运行期在该对象上查找并
 * 调用公共方法 {@code getTopInventory()}；只涉及 Bukkit 公共 API，不访问任何服务端内部实现。</p>
 */
public final class InventoryCompat {
    private static volatile Method getTopInventory;

    private InventoryCompat() {
    }

    /** 返回玩家当前容器视图顶部的 Inventory；玩家离线、没有视图或反射失败时返回 null。 */
    public static Inventory topInventory(Player player) {
        if (player == null) {
            return null;
        }
        try {
            return topInventory(player.getOpenInventory());
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /** 返回给定 InventoryView 的顶部 Inventory；view 为空或适配失败时返回 null。 */
    public static Inventory topInventory(InventoryView view) {
        if (view == null) {
            return null;
        }
        try {
            Method method = getTopInventory;
            if (method == null) {
                method = findMethod(view);
            }
            Object result = method.invoke(view);
            return result instanceof Inventory inventory ? inventory : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private static Method findMethod(InventoryView view) throws NoSuchMethodException {
        // 从公开类型 InventoryView 上取方法：1.20.1 是 public class，1.21+ 是 public interface；
        // 不对实现类 setAccessible，避免服务端模块/非导出包导致 InaccessibleObjectException。
        Method method = InventoryView.class.getMethod("getTopInventory");
        getTopInventory = method;
        return method;
    }
}
