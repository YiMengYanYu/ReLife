package org.ymyu.relife.data;

import org.ymyu.relife.ReLife;
import org.ymyu.relife.engine.DataException;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.engine.GameDataLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.logging.Level;

/** 在 IO 线程执行的启动加载：复制默认数据到插件目录、读取并校验；外部数据无效时回退内置数据。 */
public final class DataService {
    private DataService() {
    }

    public static GameData load(ReLife plugin) throws DataException {
        Path dataDir = plugin.getDataFolder().toPath().resolve("data");
        try {
            Files.createDirectories(dataDir);
            for (String name : GameDataLoader.RESOURCES) {
                Path target = dataDir.resolve(name);
                if (Files.exists(target)) {
                    continue;
                }
                try (InputStream in = plugin.getResource("data/" + name)) {
                    if (in == null) {
                        throw new IOException("JAR 内缺少 data/" + name);
                    }
                    Files.copy(in, target);
                }
            }
        } catch (IOException ex) {
            throw new DataException("无法准备插件数据目录 " + dataDir + ": " + ex.getMessage(), ex);
        }
        Consumer<String> warn = msg -> plugin.getLogger().warning(msg);
        try {
            return GameDataLoader.loadFromDirectory(dataDir, warn);
        } catch (DataException ex) {
            plugin.getLogger().log(Level.SEVERE, "data 目录中的数据校验失败，将回退到 JAR 内置数据: " + ex.getMessage());
            return GameDataLoader.loadBundled(warn);
        }
    }
}
