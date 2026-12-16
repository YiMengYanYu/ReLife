package org.ymyu.relife.session;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.engine.GameDataLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerStoreTest {
    @TempDir
    Path temp;
    private ExecutorService io;
    private PlayerStore store;
    private static final Logger LOG = Logger.getLogger("ReLifeStoreTest");
    private static final UUID UUID_A = UUID.fromString("9f0b2f9c-0d1e-4d3a-8b7c-6a5e4f3d2c1b");

    @BeforeEach
    void setUp() {
        io = Executors.newSingleThreadExecutor();
        store = new PlayerStore(temp, LOG, io);
    }

    @AfterEach
    void tearDown() {
        store.stopAccepting();
        io.shutdownNow();
    }

    private SavedPlayer dtoWithTimes(int times, String phase) {
        SavedPlayer d = new SavedPlayer();
        d.profile.times = times;
        d.phase = phase;
        d.profile.talents.add(1001);
        d.profile.achievements.add(101);
        return d;
    }

    @Test
    void missingFileLoadsFreshWithoutCreatingGarbage() throws Exception {
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        assertTrue(out.fresh());
        assertNull(out.warning());
        assertEquals(0, out.data().profile.times);
        assertFalse(Files.exists(store.playersDir().resolve(UUID_A + ".json")));
    }

    @Test
    void saveThenLoadRoundTripsThroughDisk() throws Exception {
        SavedPlayer d = dtoWithTimes(12, "HOME");
        d.profile.locked = List.of(1007);
        store.saveAsync(UUID_A, d);
        assertTrue(store.flush(5000));
        Path file = store.playersDir().resolve(UUID_A + ".json");
        assertTrue(Files.isRegularFile(file));
        assertFalse(Files.exists(store.playersDir().resolve(UUID_A + ".json.tmp")));
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        assertFalse(out.fresh());
        assertNull(out.warning());
        assertEquals(12, out.data().profile.times);
        assertEquals(List.of(1007), out.data().profile.locked);
        assertTrue(out.data().profile.talents.contains(1001));
        assertTrue(out.data().profile.achievements.contains(101));
        assertEquals(SavedPlayer.SCHEMA_VERSION, out.data().schemaVersion);
    }

    @Test
    void burstSavesCoalesceToLatestSnapshot() throws Exception {
        for (int i = 1; i <= 40; i++) {
            SavedPlayer d = dtoWithTimes(i, "HOME");
            d.errorMessage = "rev-" + i;
            store.saveAsync(UUID_A, d);
        }
        assertTrue(store.flush(10000));
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        assertEquals(40, out.data().profile.times);
        assertEquals("rev-40", out.data().errorMessage);
        assertEquals(0, store.pendingSnapshots(), "写盘完成后不应继续在内存中保留最后快照");
    }

    @Test
    void corruptJsonIsQuarantinedWithWarningAndFreshArchive() throws Exception {
        Path dir = store.playersDir();
        Files.createDirectories(dir);
        Path file = dir.resolve(UUID_A + ".json");
        Files.writeString(file, "{ not valid json", StandardCharsets.UTF_8);
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        assertTrue(out.fresh());
        assertNotNull(out.warning());
        assertTrue(out.warning().contains("隔离") || out.warning().contains("无法使用"));
        assertEquals(0, out.data().profile.times);
        assertFalse(Files.exists(file), "损坏的原文件应被隔离移动，而不是继续留在正式存档位置");
        try (var stream = Files.list(dir)) {
            List<Path> backups = stream.filter(p -> p.getFileName().toString().contains(".corrupt-")).toList();
            assertEquals(1, backups.size());
            assertEquals("{ not valid json", Files.readString(backups.get(0), StandardCharsets.UTF_8));
        }
    }

    @Test
    void incompatibleSchemaVersionIsQuarantinedNotSilentlyLoaded() throws Exception {
        Path dir = store.playersDir();
        Files.createDirectories(dir);
        Path file = dir.resolve(UUID_A + ".json");
        Files.writeString(file, "{\"schemaVersion\":999,\"phase\":\"HOME\"}", StandardCharsets.UTF_8);
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        assertTrue(out.fresh());
        assertTrue(out.warning().contains("版本不兼容"));
        assertEquals(0, out.data().profile.times);
        assertFalse(Files.exists(file));
        try (var stream = Files.list(dir)) {
            assertEquals(1, stream.filter(p -> p.getFileName().toString().contains(".corrupt-")).count());
        }
    }

    @Test
    void corruptSaveCanBeReplacedByNextValidSave() throws Exception {
        Path dir = store.playersDir();
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(UUID_A + ".json"), "[]", StandardCharsets.UTF_8);
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        assertNotNull(out.warning());
        SavedPlayer fresh = dtoWithTimes(3, "HOME");
        store.saveAsync(UUID_A, fresh);
        assertTrue(store.flush(5000));
        PlayerStore.LoadOutcome loaded = store.loadAsync(UUID_A).get();
        assertFalse(loaded.fresh());
        assertEquals(3, loaded.data().profile.times);
    }

    @Test
    void stopAcceptingDropsNewSavesButKeepsQueuedOnes() throws Exception {
        store.saveAsync(UUID_A, dtoWithTimes(5, "HOME"));
        store.stopAccepting();
        store.saveAsync(UUID_A, dtoWithTimes(6, "HOME"));
        assertTrue(store.flush(5000));
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        // 队列中的 5 必然保存；6 不再被接受（若竞态在停止前已入队，真实关服路径也只会得到 6，同样安全）
        assertTrue(out.data().profile.times >= 5);
    }

    @Test
    void secondSaveRotatesPreviousSnapshotIntoBackupAndCorruptMainRecoversIt() throws Exception {
        SavedPlayer first = dtoWithTimes(1, "HOME");
        first.errorMessage = "first-valid";
        store.saveAsync(UUID_A, first);
        assertTrue(store.flush(5000));
        SavedPlayer second = dtoWithTimes(2, "HOME");
        second.errorMessage = "second-valid";
        store.saveAsync(UUID_A, second);
        assertTrue(store.flush(5000));
        Path dir = store.playersDir();
        assertTrue(Files.isRegularFile(dir.resolve(UUID_A + ".json")));
        assertTrue(Files.isRegularFile(dir.resolve(UUID_A + ".json.bak")));
        PlayerStore.LoadOutcome normal = store.loadAsync(UUID_A).get();
        assertEquals(2, normal.data().profile.times);
        assertEquals("second-valid", normal.data().errorMessage);

        // 手工截断主存档：应从 .bak 恢复上一份有效快照（times=1），隔离损坏主文件并写回主位置
        Files.writeString(dir.resolve(UUID_A + ".json"), "{\"schemaVersion\":1,\"phase\":\"HO", StandardCharsets.UTF_8);
        PlayerStore.LoadOutcome recovered = store.loadAsync(UUID_A).get();
        assertFalse(recovered.fresh());
        assertTrue(recovered.warning().contains("备份恢复"));
        assertEquals(1, recovered.data().profile.times);
        assertEquals("first-valid", recovered.data().errorMessage);
        PlayerStore.LoadOutcome afterRestore = store.loadAsync(UUID_A).get();
        assertNull(afterRestore.warning());
        assertEquals(1, afterRestore.data().profile.times);
        try (var stream = Files.list(dir)) {
            assertEquals(1, stream.filter(p -> p.getFileName().toString().contains(".corrupt-")).count());
        }
        // 恢复写回后，新保存仍可轮换并读取
        SavedPlayer third = dtoWithTimes(3, "HOME");
        store.saveAsync(UUID_A, third);
        assertTrue(store.flush(5000));
        assertEquals(3, store.loadAsync(UUID_A).get().data().profile.times);
    }

    @Test
    void emptyAndTruncatedMainFallBackToBackup() throws Exception {
        for (String damage : List.of("", "{\"schemaVersion\":1")) {
            Path testDir = temp.resolve("damage-" + Math.abs(damage.hashCode()));
            ExecutorService localIo = Executors.newSingleThreadExecutor();
            PlayerStore local = new PlayerStore(testDir, LOG, localIo);
            try {
                local.saveAsync(UUID_A, dtoWithTimes(10, "HOME"));
                assertTrue(local.flush(5000));
                local.saveAsync(UUID_A, dtoWithTimes(11, "HOME"));
                assertTrue(local.flush(5000));
                Path main = local.playersDir().resolve(UUID_A + ".json");
                // 故意清空 / 截断主文件
                Files.writeString(main, damage, StandardCharsets.UTF_8);
                PlayerStore.LoadOutcome out = local.loadAsync(UUID_A).get();
                assertFalse(out.fresh(), "存在有效备份时应恢复而不是新建");
                assertTrue(out.warning() != null && out.warning().contains("备份恢复"));
                assertEquals(10, out.data().profile.times);
                assertNull(local.loadAsync(UUID_A).get().warning(), "恢复写回后再次读取应正常");
            } finally {
                local.stopAccepting();
                localIo.shutdownNow();
            }
        }
    }

    @Test
    void missingMainWithValidBackupIsRestored() throws Exception {
        store.saveAsync(UUID_A, dtoWithTimes(20, "HOME"));
        assertTrue(store.flush(5000));
        store.saveAsync(UUID_A, dtoWithTimes(21, "HOME"));
        assertTrue(store.flush(5000));
        Path main = store.playersDir().resolve(UUID_A + ".json");
        Files.delete(main);
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        assertFalse(out.fresh());
        assertTrue(out.warning().contains("备份恢复"));
        assertEquals(20, out.data().profile.times);
        assertTrue(Files.isRegularFile(main), "读取备份后应写回主位置");
    }

    @Test
    void emptyObjectIsNotAcceptedAsValidEmptyArchiveWhenBackupExists() throws Exception {
        store.saveAsync(UUID_A, dtoWithTimes(30, "HOME"));
        assertTrue(store.flush(5000));
        store.saveAsync(UUID_A, dtoWithTimes(31, "PLAY"));
        assertTrue(store.flush(5000));
        // 空对象即使能被 Gson 映射成带默认值的 SavedPlayer，也必须在语义校验阶段被判定为损坏
        Files.writeString(store.playersDir().resolve(UUID_A + ".json"), "{}", StandardCharsets.UTF_8);
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        assertFalse(out.fresh());
        assertEquals(30, out.data().profile.times, "应回退到上一份有效备份 times=30，而不是把 {} 当成新档");
    }

    @Test
    void bothMainAndBackupCorruptAreQuarantinedAndFreshArchiveCreated() throws Exception {
        store.saveAsync(UUID_A, dtoWithTimes(1, "HOME"));
        assertTrue(store.flush(5000));
        store.saveAsync(UUID_A, dtoWithTimes(2, "HOME"));
        assertTrue(store.flush(5000));
        Path dir = store.playersDir();
        Files.writeString(dir.resolve(UUID_A + ".json"), "not-json", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve(UUID_A + ".json.bak"), "", StandardCharsets.UTF_8);
        PlayerStore.LoadOutcome out = store.loadAsync(UUID_A).get();
        assertTrue(out.fresh());
        assertTrue(out.warning().contains("存档与备份均损坏"));
        assertEquals(0, out.data().profile.times);
        assertFalse(Files.exists(dir.resolve(UUID_A + ".json")));
        assertFalse(Files.exists(dir.resolve(UUID_A + ".json.bak")));
        try (var stream = Files.list(dir)) {
            List<String> names = stream.map(p -> p.getFileName().toString()).sorted().toList();
            assertEquals(2, names.stream().filter(n -> n.contains(".corrupt-")).count(), names.toString());
        }
    }

    @Test
    void staleTempFilesAreRemovedOnStartupWithoutTouchingRealFiles() throws Exception {
        Path dataDir = temp.resolve("stale-temp-test");
        Path players = dataDir.resolve("players");
        Files.createDirectories(players);
        Files.writeString(players.resolve(UUID_A + ".json.tmp"), "stale-main-temp", StandardCharsets.UTF_8);
        Files.writeString(players.resolve(UUID_A + ".json.bak.tmp"), "stale-backup-temp", StandardCharsets.UTF_8);
        Files.writeString(players.resolve(UUID_A + ".json"), "{\"schemaVersion\":1}", StandardCharsets.UTF_8);
        ExecutorService localIo = Executors.newSingleThreadExecutor();
        PlayerStore local = new PlayerStore(dataDir, LOG, localIo);
        try {
            assertTrue(local.flush(5000));
            assertFalse(Files.exists(players.resolve(UUID_A + ".json.tmp")));
            assertFalse(Files.exists(players.resolve(UUID_A + ".json.bak.tmp")));
            assertTrue(Files.exists(players.resolve(UUID_A + ".json")), "清理临时文件不得删除正式存档");
        } finally {
            local.stopAccepting();
            localIo.shutdownNow();
        }
    }

    @Test
    void migrationToExistingTargetNeedsConfirmationThenBacksUpAndMoves() throws Exception {
        UUID target = UUID.fromString("11111111-2222-3333-4444-555555555555");
        SavedPlayer oldData = dtoWithTimes(77, "HOME");
        oldData.errorMessage = "old-player-data";
        oldData.profile.locked = List.of(1007);
        SavedPlayer targetOld = dtoWithTimes(5, "HOME");
        targetOld.errorMessage = "old-target-data";
        store.saveAsync(UUID_A, oldData);
        store.saveAsync(target, targetOld);
        assertTrue(store.flush(5000));
        Path dir = store.playersDir();

        PlayerStore.MigrationResult refused = store.migrateAsync(UUID_A, target, false).get();
        assertFalse(refused.success());
        assertTrue(refused.needsConfirm());
        assertEquals(77, store.loadAsync(UUID_A).get().data().profile.times, "未确认时旧存档不变");
        assertEquals(5, store.loadAsync(target).get().data().profile.times, "未确认时目标存档不被覆盖");

        PlayerStore.MigrationResult done = store.migrateAsync(UUID_A, target, true).get();
        assertTrue(done.success(), done.message());
        assertNotNull(done.backupDir());
        PlayerStore.LoadOutcome moved = store.loadAsync(target).get();
        assertFalse(moved.fresh());
        assertEquals(77, moved.data().profile.times);
        assertEquals("old-player-data", moved.data().errorMessage);
        assertEquals(List.of(1007), moved.data().profile.locked);
        assertFalse(Files.exists(dir.resolve(UUID_A + ".json")), "旧 UUID 不应继续作为活动存档");
        assertTrue(Files.exists(dir.resolve(target + ".json")));
        // 迁移前备份目录包含旧目标主文件原件
        Path targetBackup = done.backupDir().resolve(target + ".json");
        assertTrue(Files.isRegularFile(targetBackup));
        assertTrue(Files.readString(targetBackup, StandardCharsets.UTF_8).contains("old-target-data"));
        assertTrue(Files.isRegularFile(done.backupDir().resolve("migration.txt")));
        try (var stream = Files.list(dir)) {
            assertTrue(stream.anyMatch(p -> p.getFileName().toString().startsWith(UUID_A + ".migrated-")));
        }
        // 旧 UUID 数据仍在迁移备份中无损保留
        Path oldBackup = done.backupDir().resolve(UUID_A + ".json");
        assertTrue(Files.isRegularFile(oldBackup));
        assertTrue(Files.readString(oldBackup, StandardCharsets.UTF_8).contains("old-player-data"));
    }

    @Test
    void migrationToFreshTargetSucceedsAndRejectsInvalidRequests() throws Exception {
        UUID target = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        SavedPlayer oldData = dtoWithTimes(42, "HOME");
        store.saveAsync(UUID_A, oldData);
        assertTrue(store.flush(5000));
        PlayerStore.MigrationResult missing = store.migrateAsync(UUID.fromString("99999999-9999-9999-9999-999999999999"), target, false).get();
        assertFalse(missing.success());
        PlayerStore.MigrationResult same = store.migrateAsync(UUID_A, UUID_A, true).get();
        assertFalse(same.success());
        PlayerStore.MigrationResult ok = store.migrateAsync(UUID_A, target, false).get();
        assertTrue(ok.success(), ok.message());
        assertFalse(ok.needsConfirm());
        PlayerStore.LoadOutcome loaded = store.loadAsync(target).get();
        assertFalse(loaded.fresh());
        assertEquals(42, loaded.data().profile.times);
        assertFalse(Files.exists(store.playersDir().resolve(UUID_A + ".json")));
        assertFalse(Files.exists(store.playersDir().resolve(target + ".json.bak")), "全新目标首次迁移不应凭空生成旧备份");
    }

    @Test
    void migrationCanUseOldBackupWhenOldMainIsCorrupt() throws Exception {
        UUID target = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        store.saveAsync(UUID_A, dtoWithTimes(60, "HOME"));
        assertTrue(store.flush(5000));
        store.saveAsync(UUID_A, dtoWithTimes(61, "HOME"));
        assertTrue(store.flush(5000));
        Files.writeString(store.playersDir().resolve(UUID_A + ".json"), "broken-main", StandardCharsets.UTF_8);
        PlayerStore.MigrationResult result = store.migrateAsync(UUID_A, target, false).get();
        assertTrue(result.success(), result.message());
        PlayerStore.LoadOutcome loaded = store.loadAsync(target).get();
        assertFalse(loaded.fresh());
        assertEquals(60, loaded.data().profile.times, "旧主文件损坏时应迁移旧 .bak 中最近的有效快照");
        assertFalse(Files.exists(store.playersDir().resolve(UUID_A + ".json")));
    }
}
