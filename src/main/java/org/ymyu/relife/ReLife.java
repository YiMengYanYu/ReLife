package org.ymyu.relife;

import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.ymyu.relife.command.ReLifeCommand;
import org.ymyu.relife.compat.AuthGate;
import org.ymyu.relife.config.ConfigLoader;
import org.ymyu.relife.data.DataService;
import org.ymyu.relife.engine.GameConfig;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.engine.GameEngine;
import org.ymyu.relife.gui.GameGui;
import org.ymyu.relife.listener.PlayerListener;
import org.ymyu.relife.session.PlayerManager;
import org.ymyu.relife.session.PlayerStore;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public final class ReLife extends JavaPlugin {
    private volatile GameConfig gameConfig;
    private volatile GameData gameData;
    private volatile GameEngine engine;
    private volatile String dataFailure;
    private volatile boolean disabling;
    private volatile boolean respectAuthMe = true;
    private AuthGate authGate;
    private ExecutorService io;
    private PlayerStore store;
    private PlayerManager players;
    private GameGui gui;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        gameConfig = ConfigLoader.load(getConfig(), msg -> getLogger().warning(msg));
        respectAuthMe = getConfig().getBoolean("auth.respect-authme", true);
        authGate = new AuthGate(getLogger());
        authGate.setEnabled(respectAuthMe);

        io = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ReLife-IO");
            t.setDaemon(true);
            return t;
        });
        store = new PlayerStore(getDataFolder().toPath(), getLogger(), io);
        gui = new GameGui(this);
        players = new PlayerManager(this, store, gui);

        ReLifeCommand commandExecutor = new ReLifeCommand(this);
        PluginCommand cmd = getCommand("relife");
        if (cmd != null) {
            cmd.setExecutor(commandExecutor);
            cmd.setTabCompleter(commandExecutor);
        } else {
            getLogger().severe("plugin.yml 中缺少 relife 命令定义");
        }
        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);

        getLogger().info("ReLife 正在后台加载游戏数据与校验配置……");
        CompletableFuture.supplyAsync(() -> {
            try {
                return DataService.load(this);
            } catch (Throwable t) {
                throw new CompletionException(t);
            }
        }, io).whenComplete((loaded, error) -> {
            if (error != null) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                dataFailure = cause.getMessage() == null ? cause.toString() : cause.getMessage();
                getLogger().log(Level.SEVERE, "游戏数据加载失败，插件无法进入游戏；请检查 data 文件或重新安装 JAR", cause);
                return;
            }
            try {
                getServer().getScheduler().runTask(this, () -> completeDataLoad(loaded));
            } catch (RuntimeException ex) {
                getLogger().log(Level.FINE, "插件在数据加载完成前已卸载", ex);
            }
        });
    }

    private void completeDataLoad(GameData loaded) {
        if (disabling || !isEnabled() || loaded == null) {
            return;
        }
        GameEngine newEngine = new GameEngine(loaded);
        this.gameData = loaded;
        this.engine = newEngine;
        getLogger().info("ReLife 数据加载完成：天赋 " + loaded.talentList().size()
                + " / 名人 " + loaded.characterList().size()
                + " / 事件 " + loaded.eventList().size()
                + " / 年龄池 " + loaded.ages().size()
                + " / 成就 " + loaded.achievementList().size()
                + " / 特别鸣谢 " + loaded.specialThanks().size());
    }

    @Override
    public void onDisable() {
        disabling = true;
        if (players != null) {
            players.shutdown();
        }
        if (io != null) {
            io.shutdown();
            try {
                if (!io.awaitTermination(10, TimeUnit.SECONDS)) {
                    getLogger().warning("存档写入超时，将强制结束 IO 线程（原子写入保证旧存档不被破坏）");
                    io.shutdownNow();
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                io.shutdownNow();
            }
        }
        getLogger().info("ReLife 已保存全部在线会话并停止。");
    }

    /** 主线程安全重载配置；解析失败时抛出异常且保留内存中的旧配置。 */
    public List<String> reloadGameSettings() throws Exception {
        File file = new File(getDataFolder(), "config.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file);
        List<String> warnings = new ArrayList<>();
        GameConfig parsed = ConfigLoader.load(yaml, warnings::add);
        this.gameConfig = parsed;
        respectAuthMe = yaml.getBoolean("auth.respect-authme", true);
        if (authGate != null) {
            authGate.setEnabled(respectAuthMe);
        }
        for (String w : warnings) {
            getLogger().warning("配置重载: " + w);
        }
        return warnings;
    }

    public GameConfig gameConfig() {
        return gameConfig;
    }

    public GameData gameData() {
        return gameData;
    }

    public GameEngine engine() {
        return engine;
    }

    public GameGui gui() {
        return gui;
    }

    public PlayerManager players() {
        return players;
    }

    public PlayerStore store() {
        return store;
    }

    public boolean isGameReady() {
        return engine != null && gameData != null && !disabling;
    }

    public String dataFailure() {
        return dataFailure;
    }

    public AuthGate authGate() {
        return authGate;
    }

    public boolean respectAuthMe() {
        return respectAuthMe;
    }
}
