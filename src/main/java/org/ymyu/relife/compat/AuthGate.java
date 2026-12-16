package org.ymyu.relife.compat;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 可选登录插件联动：仅当服务器安装并启用了 AuthMe 时，才通过其公开 API v3 的
 * {@code isAuthenticated(Player)} 检查登录状态；未安装 AuthMe 时完全不影响正常游玩。
 * 这样未完成登录的离线玩家无法打开/继续 ReLife 界面，且本插件不强制依赖任何登录插件。
 */
public final class AuthGate {
    private final Logger log;
    private volatile boolean enabled = true;
    private volatile Plugin cachedPlugin;
    private volatile Object apiInstance;
    private volatile Method isAuthenticated;
    private volatile boolean warnedResolveFailure;

    public AuthGate(Logger log) {
        this.log = log;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** @return true 表示允许打开/继续界面；AuthMe 存在但认证状态无法确认时按未登录处理。 */
    public boolean isAllowed(Player player) {
        if (!enabled || player == null) {
            return true;
        }
        Plugin authMe;
        try {
            authMe = Bukkit.getPluginManager().getPlugin("AuthMe");
        } catch (RuntimeException | LinkageError ex) {
            warnResolveFailure(ex);
            return false;
        }
        if (authMe == null || !authMe.isEnabled()) {
            return true;
        }
        try {
            ensureResolved(authMe);
            Object result = isAuthenticated.invoke(apiInstance, player);
            return result instanceof Boolean authenticated && authenticated;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            if (cachedPlugin != authMe || apiInstance == null) {
                cachedPlugin = null;
                apiInstance = null;
                isAuthenticated = null;
            }
            warnResolveFailure(ex);
            return false;
        }
    }

    private void ensureResolved(Plugin authMe) throws ReflectiveOperationException {
        if (cachedPlugin == authMe && apiInstance != null && isAuthenticated != null) {
            return;
        }
        synchronized (this) {
            if (cachedPlugin == authMe && apiInstance != null && isAuthenticated != null) {
                return;
            }
            ClassLoader loader = authMe.getClass().getClassLoader();
            Class<?> apiClass = Class.forName("fr.xephi.authme.api.v3.AuthMeApi", true, loader);
            Object instance = apiClass.getMethod("getInstance").invoke(null);
            if (instance == null) {
                throw new IllegalStateException("AuthMeApi.getInstance() 返回 null");
            }
            Method method = apiClass.getMethod("isAuthenticated", Player.class);
            this.apiInstance = instance;
            this.isAuthenticated = method;
            this.cachedPlugin = authMe;
            this.warnedResolveFailure = false;
        }
    }

    private void warnResolveFailure(Throwable cause) {
        if (!warnedResolveFailure) {
            warnedResolveFailure = true;
            log.log(Level.WARNING, "已检测到 AuthMe，但读取其公开 API v3 失败；为满足未登录玩家不得开始游戏的要求，将按未认证处理。"
                    + "如使用其它登录插件或不需要此联动，可在 config.yml 设置 auth.respect-authme: false 并依赖登录插件自身拦截 /relife 命令。", cause);
        }
    }
}
