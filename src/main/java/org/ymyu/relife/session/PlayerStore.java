package org.ymyu.relife.session;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * 本地 JSON 存档（每名玩家一个文件），所有磁盘 IO 都在专用单线程执行器完成。
 *
 * <p>写入协议：先序列化并写 {@code <uuid>.json.tmp} → {@link FileChannel#force(boolean)} 刷盘 →
 * 把上一份主文件经临时文件刷盘后轮换为 {@code <uuid>.json.bak} → 原子替换主文件。
 * 读取顺序：主文件 → 备份 → 隔离损坏文件并新建。玩家数据彼此独立，单人的损坏不会影响其他玩家。</p>
 *
 * <p>内存只在存在尚未落盘的保存时保留最新快照；写盘成功后立即释放，避免长运行时的滞留增长。</p>
 */
public final class PlayerStore {
    private static final DateTimeFormatter QUARANTINE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final DateTimeFormatter MIGRATION_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final String JSON = ".json";
    private static final String TMP = ".json.tmp";
    private static final String BAK = ".json.bak";
    private static final String BAK_TMP = ".json.bak.tmp";

    private final Path dataFolder;
    private final Path playersDir;
    private final Logger log;
    private final ExecutorService io;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final ConcurrentHashMap<UUID, SavedPlayer> latest = new ConcurrentHashMap<>();
    private final Set<UUID> queued = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicBoolean cleanupScheduled = new AtomicBoolean(false);

    public PlayerStore(Path dataFolder, Logger log, ExecutorService io) {
        this.dataFolder = dataFolder;
        this.playersDir = dataFolder.resolve("players");
        this.log = log;
        this.io = io;
        try {
            io.execute(this::cleanupStaleTemps);
        } catch (RejectedExecutionException ex) {
            log.log(Level.WARNING, "存档 IO 线程已关闭，跳过临时文件清理");
        }
    }

    public record LoadOutcome(SavedPlayer data, boolean fresh, String warning) {
    }

    public record MigrationResult(boolean success, boolean needsConfirm, String message, Path backupDir) {
    }

    private record Candidate(SavedPlayer data, String error) {
        boolean ok() {
            return data != null;
        }
    }

    public Path playersDir() {
        return playersDir;
    }

    public int pendingSnapshots() {
        return latest.size();
    }

    public CompletableFuture<LoadOutcome> loadAsync(UUID uuid) {
        try {
            return CompletableFuture.supplyAsync(() -> load(uuid), io);
        } catch (RejectedExecutionException ex) {
            return CompletableFuture.completedFuture(new LoadOutcome(new SavedPlayer(), true,
                    "存档线程已关闭，未能读取存档"));
        }
    }

    // ------------------------------------------------------------------
    // 读取与备份恢复
    // ------------------------------------------------------------------
    private LoadOutcome load(UUID uuid) {
        Path main = mainPath(uuid);
        Path backup = backupPath(uuid);
        boolean mainExists = Files.exists(main);
        boolean backupExists = Files.exists(backup);
        if (!mainExists && !backupExists) {
            return new LoadOutcome(new SavedPlayer(), true, null);
        }

        Candidate mainCandidate = readCandidate(main, uuid, "主存档");
        if (mainCandidate.ok()) {
            return new LoadOutcome(mainCandidate.data(), false, null);
        }
        if (mainExists) {
            log.log(Level.SEVERE, "玩家存档主文件无效: " + uuid + "（" + mainCandidate.error() + "），尝试从备份恢复");
        }

        Candidate backupCandidate = readCandidate(backup, uuid, "备份存档");
        if (backupCandidate.ok()) {
            if (mainExists) {
                quarantine(main, uuid, "主存档");
            }
            boolean restored = restoreMain(uuid, backupCandidate.data());
            String warning = restored
                    ? "主存档缺失或损坏，已自动从最近一次备份恢复；详情已写入控制台日志"
                    : "主存档缺失或损坏，已读取最近一次备份；写回主存档失败，详情已写入控制台日志";
            if (restored) {
                log.log(Level.WARNING, "玩家存档已从备份恢复: " + uuid + " -> " + main);
            }
            return new LoadOutcome(backupCandidate.data(), false, warning);
        }
        if (mainExists) {
            quarantine(main, uuid, "主存档");
        }
        if (backupExists) {
            log.log(Level.SEVERE, "玩家存档备份同样无效: " + uuid + "（" + backupCandidate.error() + "）");
            quarantine(backup, uuid, "备份存档");
        }
        String warning;
        if (mainExists || backupExists) {
            String reason = mainExists ? mainCandidate.error() : backupCandidate.error();
            warning = "存档与备份均损坏（" + reason + "），已隔离原文件并创建新的本地档案；详情已写入控制台日志";
        } else {
            warning = null;
        }
        return new LoadOutcome(new SavedPlayer(), true, warning);
    }

    private Candidate readCandidate(Path file, UUID uuid, String kind) {
        if (!Files.exists(file)) {
            return new Candidate(null, "文件不存在");
        }
        if (!Files.isRegularFile(file)) {
            return new Candidate(null, "不是普通文件");
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement rootElement = JsonParser.parseReader(reader);
            if (rootElement == null || rootElement.isJsonNull() || !rootElement.isJsonObject()) {
                return new Candidate(null, "顶层不是 JSON 对象");
            }
            JsonObject root = rootElement.getAsJsonObject();
            String schemaError = validateEnvelope(root);
            if (schemaError != null) {
                return new Candidate(null, schemaError);
            }
            SavedPlayer dto = gson.fromJson(root, SavedPlayer.class);
            if (dto == null) {
                return new Candidate(null, "解析结果为空");
            }
            return new Candidate(dto, null);
        } catch (IOException | RuntimeException | LinkageError ex) {
            return new Candidate(null, "读取/解析失败: " + ex.getMessage());
        }
    }

    /**
     * 轻量语义校验：防止空对象/缺字段的文件被 Gson 默认值伪装成有效空档。
     * 不校验具体玩法数值是否平衡，那部分由 SaveMapper 继续防御式清洗。
     */
    private String validateEnvelope(JsonObject root) {
        if (!isIntegral(root.get("schemaVersion"))) {
            return "缺少 schemaVersion 或类型错误";
        }
        int version = root.get("schemaVersion").getAsInt();
        if (version != SavedPlayer.SCHEMA_VERSION) {
            return "存档数据结构版本不兼容：读到 " + version + "，当前支持 " + SavedPlayer.SCHEMA_VERSION;
        }
        JsonElement phaseEl = root.get("phase");
        if (phaseEl == null || !phaseEl.isJsonPrimitive() || !phaseEl.getAsJsonPrimitive().isString()) {
            return "缺少 phase";
        }
        Phase phase;
        try {
            phase = Phase.valueOf(phaseEl.getAsString());
        } catch (IllegalArgumentException ex) {
            return "phase 非法: " + phaseEl.getAsString();
        }
        JsonElement profileEl = root.get("profile");
        if (profileEl == null || !profileEl.isJsonObject()) {
            return "缺少 profile";
        }
        JsonObject profile = profileEl.getAsJsonObject();
        if (!isIntegral(profile.get("times")) || profile.get("times").getAsLong() < 0) {
            return "profile.times 缺失或为负数";
        }
        for (String list : List.of("locked", "talents", "events", "achievements")) {
            if (!isArray(profile.get(list))) {
                return "profile." + list + " 缺失或不是数组";
            }
        }
        String mode = optString(root, "mode");
        switch (phase) {
            case PICK -> {
                if (mode == null) return "PICK 阶段缺少 mode";
            }
            case CHARA -> {
                if (!"CELEBRITY".equals(mode)) return "CHARA 阶段 mode 非 CELEBRITY";
                if (!isArray(root.get("charaPulled")) || root.getAsJsonArray("charaPulled").isEmpty()) {
                    return "CHARA 阶段缺少角色批次";
                }
            }
            case ALLOC -> {
                if (mode == null) return "ALLOC 阶段缺少 mode";
                if (root.get("pickResult") == null || !root.get("pickResult").isJsonObject()) {
                    return "ALLOC 阶段缺少 pickResult";
                }
            }
            case PLAY, SUMMARY, ERROR -> {
                if (mode == null) return phase + " 阶段缺少 mode";
                if (root.get("state") == null || !root.get("state").isJsonObject()) {
                    return phase + " 阶段缺少游戏状态 state";
                }
            }
            default -> {
                // HOME/MODE/ACHIEVEMENTS/THANKS/HISTORY 只需要基本 profile
            }
        }
        return null;
    }

    private static boolean isIntegral(JsonElement el) {
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        try {
            double d = el.getAsDouble();
            return Double.isFinite(d) && d == Math.rint(d);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean isArray(JsonElement el) {
        return el != null && el.isJsonArray();
    }

    private static String optString(JsonObject root, String key) {
        JsonElement el = root.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            return null;
        }
        return el.getAsString();
    }

    /** 将损坏或版本不兼容的文件改名保留；不删除。 */
    private void quarantine(Path file, UUID uuid, String kind) {
        if (!Files.exists(file)) {
            return;
        }
        String prefix = (kind.startsWith("备份") ? uuid + ".bak.corrupt-" : uuid + ".corrupt-");
        Path target = file.resolveSibling(prefix + LocalDateTime.now().format(QUARANTINE_TIME) + JSON);
        int suffix = 1;
        while (Files.exists(target)) {
            target = file.resolveSibling(prefix + LocalDateTime.now().format(QUARANTINE_TIME) + "-" + suffix++ + JSON);
        }
        try {
            Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
            log.log(Level.SEVERE, "损坏的" + kind + "已改名保留: " + target);
        } catch (IOException moveEx) {
            log.log(Level.SEVERE, "隔离损坏" + kind + "失败，保留原文件: " + file, moveEx);
        }
    }

    // ------------------------------------------------------------------
    // 写入：临时文件 → fsync → 备份轮换 → 原子替换
    // ------------------------------------------------------------------
    private Path mainPath(UUID uuid) {
        return playersDir.resolve(uuid + JSON);
    }

    private Path backupPath(UUID uuid) {
        return playersDir.resolve(uuid + BAK);
    }

    public void saveAsync(UUID uuid, SavedPlayer snapshot) {
        if (snapshot == null || !accepting.get()) {
            return;
        }
        latest.put(uuid, snapshot);
        if (!queued.add(uuid)) {
            return;
        }
        try {
            io.execute(() -> drainOne(uuid));
        } catch (RejectedExecutionException ex) {
            queued.remove(uuid);
            log.log(Level.WARNING, "存档线程已关闭，未能保存玩家 " + uuid + " 的进度");
        }
    }

    private void drainOne(UUID uuid) {
        queued.remove(uuid);
        SavedPlayer snapshot = latest.get(uuid);
        if (snapshot == null) {
            return;
        }
        boolean ok = writeSnapshot(uuid, snapshot, true);
        if (ok) {
            // 只有本次写出的正是最新快照时才清理；期间若有更新快照到达，保留给后续保存任务。
            latest.remove(uuid, snapshot);
        }
    }

    /**
     * 写主快照。成功返回 true；失败时旧主文件与旧备份保持原样，并保留 latest 供之后退出/关服时再次尝试。
     */
    private boolean writeSnapshot(UUID uuid, SavedPlayer snapshot, boolean rotateBackup) {
        Path target = mainPath(uuid);
        Path temp = playersDir.resolve(uuid + TMP);
        try {
            Files.createDirectories(playersDir);
            byte[] bytes = gson.toJson(snapshot, SavedPlayer.class).getBytes(StandardCharsets.UTF_8);
            writeDurably(temp, bytes);
            if (rotateBackup && Files.exists(target)) {
                rotateBackup(uuid, target);
            }
            atomicMove(temp, target);
            syncDirectoryBestEffort(playersDir);
            return true;
        } catch (IOException | RuntimeException ex) {
            log.log(Level.SEVERE, "保存玩家存档失败（旧主文件与旧备份保持原样）: " + uuid, ex);
            quietDelete(temp);
            quietDelete(playersDir.resolve(uuid + BAK_TMP));
            return false;
        }
    }

    /** 把上一份主文件经刷盘的临时文件轮换为 .bak；旧 .bak 仅在替换瞬间更新。 */
    private void rotateBackup(UUID uuid, Path target) throws IOException {
        Path backup = backupPath(uuid);
        Path backupTemp = playersDir.resolve(uuid + BAK_TMP);
        Files.copy(target, backupTemp, StandardCopyOption.REPLACE_EXISTING);
        forceFile(backupTemp);
        atomicMove(backupTemp, backup);
        syncDirectoryBestEffort(playersDir);
    }

    /** 备份有效时写回主文件，不改变 .bak（仍作为上一份有效备份）。 */
    private boolean restoreMain(UUID uuid, SavedPlayer data) {
        Path temp = playersDir.resolve(uuid + TMP);
        try {
            Files.createDirectories(playersDir);
            writeDurably(temp, gson.toJson(data, SavedPlayer.class).getBytes(StandardCharsets.UTF_8));
            atomicMove(temp, mainPath(uuid));
            syncDirectoryBestEffort(playersDir);
            return true;
        } catch (IOException | RuntimeException ex) {
            log.log(Level.SEVERE, "从备份写回主存档失败，仍继续使用备份数据: " + uuid, ex);
            quietDelete(temp);
            return false;
        }
    }

    private static void writeDurably(Path file, byte[] bytes) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
    }

    private static void forceFile(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private static void atomicMove(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Windows 上目录 fsync 不总是支持；失败不影响文件原子替换语义。 */
    private void syncDirectoryBestEffort(Path dir) {
        try (FileChannel channel = FileChannel.open(dir, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (IOException | RuntimeException ignored) {
            // 尽力而为
        }
    }

    private static void quietDelete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }

    /** 仅清理本插件命名的临时文件；绝不触碰正式 .json / .bak / 隔离文件。 */
    private void cleanupStaleTemps() {
        if (!cleanupScheduled.compareAndSet(false, true)) {
            return;
        }
        if (!Files.isDirectory(playersDir)) {
            return;
        }
        int removed = 0;
        try (Stream<Path> stream = Files.list(playersDir)) {
            for (Path path : stream.toList()) {
                String name = path.getFileName().toString();
                if (Files.isRegularFile(path) && (name.endsWith(".json.tmp") || name.endsWith(".json.bak.tmp"))) {
                    if (Files.deleteIfExists(path)) {
                        removed++;
                    }
                }
            }
        } catch (IOException | RuntimeException ex) {
            log.log(Level.WARNING, "清理遗留存档临时文件失败: " + playersDir, ex);
        }
        if (removed > 0) {
            log.log(Level.INFO, "已清理 " + removed + " 个上次异常中断遗留的存档临时文件");
        }
    }

    /** 停止接受新保存；已在队列中的写入仍会由执行器完成。 */
    public void stopAccepting() {
        accepting.set(false);
    }

    /**
     * 等待此前已提交的所有读写完成（仅用于测试、关服/重载前的确定性屏障）。
     * 返回 false 表示等待超时或当前线程被中断。
     */
    public boolean flush(long timeoutMillis) {
        try {
            io.submit(() -> { }).get(Math.max(1, timeoutMillis), TimeUnit.MILLISECONDS);
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (TimeoutException ex) {
            return false;
        } catch (ExecutionException ex) {
            log.log(Level.SEVERE, "等待存档 IO 队列时发生异常", ex);
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 正版/离线 UUID 之间的存档迁移（仅管理命令调用；全部文件 IO 在 IO 线程）
    // ------------------------------------------------------------------
    public CompletableFuture<MigrationResult> migrateAsync(UUID oldUuid, UUID newUuid, boolean confirmed) {
        try {
            return CompletableFuture.supplyAsync(() -> migrate(oldUuid, newUuid, confirmed), io);
        } catch (RejectedExecutionException ex) {
            return CompletableFuture.completedFuture(new MigrationResult(false, false, "存档线程已关闭，迁移未执行", null));
        }
    }

    private MigrationResult migrate(UUID oldUuid, UUID newUuid, boolean confirmed) {
        if (oldUuid == null || newUuid == null) {
            return failMigration("旧 UUID 与新 UUID 均不能为空");
        }
        if (oldUuid.equals(newUuid)) {
            return failMigration("旧 UUID 与新 UUID 相同，无需迁移");
        }
        Path oldMain = mainPath(oldUuid);
        Path oldBackup = backupPath(oldUuid);
        Path newMain = mainPath(newUuid);
        Path newBackup = backupPath(newUuid);
        if (!Files.exists(oldMain) && !Files.exists(oldBackup)) {
            return failMigration("旧 UUID " + oldUuid + " 没有可迁移的存档文件");
        }
        Candidate oldCandidate = readCandidate(oldMain, oldUuid, "主存档");
        if (!oldCandidate.ok()) {
            log.log(Level.WARNING, "迁移读取旧主存档失败: " + oldUuid + "（" + oldCandidate.error() + "），尝试旧备份");
            oldCandidate = readCandidate(oldBackup, oldUuid, "备份存档");
        }
        if (!oldCandidate.ok()) {
            return failMigration("旧 UUID 的主存档与备份均无效，未执行迁移: " + oldCandidate.error());
        }
        boolean targetExists = Files.exists(newMain) || Files.exists(newBackup);
        if (targetExists && !confirmed) {
            return new MigrationResult(false, true,
                    "目标 UUID 已有存档/备份。确认覆盖请重新执行并在末尾附加 --confirm", null);
        }

        String stamp = LocalDateTime.now().format(MIGRATION_TIME);
        Path backupDir = dataFolder.resolve("backup").resolve("migrations").resolve(stamp + "-" + oldUuid + "-to-" + newUuid);
        try {
            Files.createDirectories(backupDir);
            boolean anyCopied = false;
            for (Path src : List.of(oldMain, oldBackup, newMain, newBackup)) {
                if (Files.exists(src)) {
                    Path dst = backupDir.resolve(src.getFileName().toString());
                    copyDurably(src, dst);
                    anyCopied = true;
                }
            }
            Path info = backupDir.resolve("migration.txt");
            String infoText = "ReLife 存档 UUID 迁移备份\n"
                    + "time=" + LocalDateTime.now() + "\n"
                    + "oldUuid=" + oldUuid + "\n"
                    + "newUuid=" + newUuid + "\n"
                    + "targetExisted=" + targetExists + "\n"
                    + "sourceValidatedFrom=" + (oldCandidate.data() != null ? "validated" : "unknown") + "\n"
                    + "filesBackedUp=" + anyCopied + "\n";
            writeDurably(info, infoText.getBytes(StandardCharsets.UTF_8));
            syncDirectoryBestEffort(backupDir);

            if (!writeSnapshot(newUuid, oldCandidate.data(), true)) {
                return new MigrationResult(false, false, "写入目标 UUID 存档失败；原存档未被删除，备份目录: " + backupDir, backupDir);
            }

            // 目标已成功落盘后，把旧 UUID 的活动文件改名归档，避免旧 UUID 继续作为有效存档。
            Path migratedMain = oldMain.resolveSibling(oldUuid + ".migrated-" + stamp + JSON);
            Path migratedBackup = oldBackup.resolveSibling(oldUuid + ".migrated-" + stamp + JSON + ".bak");
            boolean archiveOk = true;
            try {
                if (Files.exists(oldMain)) {
                    Files.move(oldMain, migratedMain, StandardCopyOption.REPLACE_EXISTING);
                }
                if (Files.exists(oldBackup)) {
                    Files.move(oldBackup, migratedBackup, StandardCopyOption.REPLACE_EXISTING);
                }
                syncDirectoryBestEffort(playersDir);
            } catch (IOException ex) {
                archiveOk = false;
                log.log(Level.SEVERE, "迁移后旧 UUID 文件归档失败（数据已在目标 UUID 与迁移备份中）: " + oldUuid, ex);
            }
            String msg = "迁移完成: " + oldUuid + " -> " + newUuid + "；迁移前备份: " + backupDir;
            if (!archiveOk) {
                msg += "；旧 UUID 活动文件改名归档未完全成功，请查看控制台并按备份目录手动清理";
            }
            log.log(Level.INFO, msg);
            return new MigrationResult(true, false, msg, backupDir);
        } catch (IOException | RuntimeException ex) {
            log.log(Level.SEVERE, "存档 UUID 迁移失败，原文件未主动改动: " + oldUuid + " -> " + newUuid, ex);
            return new MigrationResult(false, false, "迁移失败: " + ex.getMessage() + "；原存档仍在原 UUID，备份目录: " + backupDir, backupDir);
        }
    }

    private MigrationResult failMigration(String message) {
        return new MigrationResult(false, false, message, null);
    }

    private static void copyDurably(Path from, Path to) throws IOException {
        try (FileChannel in = FileChannel.open(from, StandardOpenOption.READ);
             FileChannel out = FileChannel.open(to, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            long size = in.size();
            long position = 0;
            while (position < size) {
                long transferred = in.transferTo(position, size - position, out);
                if (transferred <= 0) {
                    break;
                }
                position += transferred;
            }
            out.force(true);
        }
    }
}
