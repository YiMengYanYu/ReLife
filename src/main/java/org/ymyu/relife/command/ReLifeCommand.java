package org.ymyu.relife.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.ymyu.relife.ReLife;
import org.ymyu.relife.engine.GameConfig;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.session.PlayerSession;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** 仅用于打开 GUI 与服务端管理，不承担任何游戏内操作。 */
public final class ReLifeCommand implements CommandExecutor, TabCompleter {
    private final ReLife plugin;

    public ReLifeCommand(ReLife plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "open" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "open" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§e[ReLife] §7只有玩家可以使用 /relife open 打开图形界面。");
                    return true;
                }
                if (!sender.hasPermission("relife.play")) {
                    sender.sendMessage("§c[ReLife] §7你没有权限使用 ReLife。");
                    return true;
                }
                plugin.players().open(player);
                return true;
            }
            case "reload" -> {
                if (!requireAdmin(sender)) return true;
                try {
                    List<String> warnings = plugin.reloadGameSettings();
                    sender.sendMessage("§a[ReLife] §7config.yml 已重载并生效。");
                    if (warnings.isEmpty()) {
                        sender.sendMessage("§7配置校验通过，没有警告。游戏数据文件只在启动时读取，本次不重载数据。");
                    } else {
                        sender.sendMessage("§e配置已修正/警告 " + warnings.size() + " 项（已保留安全值，详见控制台）：");
                        for (String w : warnings) {
                            sender.sendMessage("§8 - §7" + w);
                        }
                    }
                } catch (Exception ex) {
                    plugin.getLogger().warning("重载 config.yml 失败，保留旧配置: " + ex.getMessage());
                    sender.sendMessage("§c[ReLife] §7重载失败，旧配置保持不变：" + ex.getMessage());
                }
                return true;
            }
            case "status" -> {
                if (!requireAdmin(sender)) return true;
                sendStatus(sender, args.length > 1 ? args[1] : null);
                return true;
            }
            case "migrate" -> {
                handleMigrate(sender, args);
                return true;
            }
            case "help" -> {
                sendHelp(sender);
                return true;
            }
            default -> {
                sendHelp(sender);
                return true;
            }
        }
    }

    private boolean requireAdmin(CommandSender sender) {
        if (!sender.hasPermission("relife.admin")) {
            sender.sendMessage("§c[ReLife] §7你没有权限使用此管理命令（需要 relife.admin）。");
            return false;
        }
        return true;
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage("§d§lReLife §7命令帮助");
        sender.sendMessage("§e/relife §8或 §e/relife open §7- 打开人生重开模拟器界面");
        sender.sendMessage("§e/relife help §7- 查看本帮助");
        if (sender.hasPermission("relife.admin")) {
            sender.sendMessage("§e/relife reload §7- 校验并重载 config.yml（安全保留旧配置）");
            sender.sendMessage("§e/relife status [玩家] §7- 查看数据/会话/配置状态");
            sender.sendMessage("§e/relife migrate <旧UUID> <新UUID> [--confirm] §7- 备份并迁移存档 UUID（目标已有数据需二次确认）");
        }
        sender.sendMessage("§8别名：/rl；所有游戏操作都在图形界面中完成，无需聊天输入。");
    }

    private void handleMigrate(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) return;
        if (args.length < 3 || args.length > 4) {
            sender.sendMessage("§c用法: /relife migrate <旧UUID> <新UUID> [--confirm]");
            return;
        }
        boolean confirm = false;
        if (args.length == 4) {
            if (!args[3].equalsIgnoreCase("--confirm")) {
                sender.sendMessage("§c第 4 个参数只能是 --confirm。");
                return;
            }
            confirm = true;
        }
        UUID oldUuid;
        UUID newUuid;
        try {
            oldUuid = UUID.fromString(args[1]);
            newUuid = UUID.fromString(args[2]);
        } catch (IllegalArgumentException ex) {
            sender.sendMessage("§c旧/新 UUID 格式非法（需要标准 8-4-4-4-12 十六进制 UUID，例如 00000001-0001-0001-0001-000000000001）。");
            return;
        }
        if (oldUuid.equals(newUuid)) {
            sender.sendMessage("§c旧 UUID 与新 UUID 相同，无需迁移。");
            return;
        }
        if (Bukkit.getPlayer(oldUuid) != null || Bukkit.getPlayer(newUuid) != null
                || plugin.players().session(oldUuid) != null || plugin.players().session(newUuid) != null) {
            sender.sendMessage("§c旧/新 UUID 对应玩家在线或会话仍在内存中。请先让其退出服务器，再执行迁移。");
            return;
        }
        sender.sendMessage("§7正在校验旧存档、备份涉及文件并迁移……（目标已有数据时需追加 --confirm）");
        plugin.store().migrateAsync(oldUuid, newUuid, confirm).whenComplete((result, error) -> {
            try {
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (error != null) {
                        plugin.getLogger().warning("存档迁移回调异常: " + error.getMessage());
                        sender.sendMessage("§c[ReLife] §7迁移过程中发生异常，请查看控制台；原存档仍在原 UUID。");
                        return;
                    }
                    if (result == null) {
                        sender.sendMessage("§c[ReLife] §7迁移未返回结果，请查看控制台。");
                    } else if (result.success()) {
                        sender.sendMessage("§a[ReLife] §7" + result.message());
                    } else if (result.needsConfirm()) {
                        sender.sendMessage("§e[ReLife] §7" + result.message());
                    } else {
                        sender.sendMessage("§c[ReLife] §7" + result.message());
                    }
                });
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("无法把迁移结果回传给命令发送者: " + ex.getMessage());
            }
        });
    }

    private void sendStatus(CommandSender sender, String targetName) {
        sender.sendMessage("§d§lReLife §7运行状态");
        sender.sendMessage("§7版本：§f" + plugin.getDescription().getVersion()
                + " §8| §7服务端：§f" + Bukkit.getName() + " " + Bukkit.getVersion());
        GameData data = plugin.gameData();
        if (plugin.isGameReady() && data != null) {
            sender.sendMessage("§a数据：已就绪 §7- 天赋 " + data.talentList().size()
                    + " / 名人 " + data.characterList().size()
                    + " / 事件 " + data.eventList().size()
                    + " / 年龄池 " + data.ages().size()
                    + " / 成就 " + data.achievementList().size()
                    + " / 致谢 " + data.specialThanks().size());
        } else if (plugin.dataFailure() != null) {
            sender.sendMessage("§c数据：加载失败 §7- " + plugin.dataFailure());
        } else {
            sender.sendMessage("§e数据：正在后台加载……");
        }
        GameConfig cfg = plugin.gameConfig();
        if (cfg != null) {
            sender.sendMessage("§7配置：§a已加载 §7- 初始点 " + cfg.basePoints() + " / 单项上限 " + cfg.allocationLimit()
                    + " / 抽 " + cfg.talentPullCount() + " 选 " + cfg.minTalentPicks() + "~" + cfg.maxTalentPicks()
                    + " / 自动间隔 " + cfg.autoIntervalTicks() + "tick / 点击冷却 " + cfg.clickCooldownMillis() + "ms");
        }
        sender.sendMessage("§7会话：已加载 " + plugin.players().loadedSessions()
                + " §8| §7读取中 " + plugin.players().loadingSessions()
                + " §8| §7自动播放任务 " + plugin.players().activeAutoTasks()
                + " §8| §7待写快照 " + plugin.store().pendingSnapshots());
        sender.sendMessage("§7主线程耗时（插件自测，含动作处理+界面刷新+快照提交）：" + plugin.players().metricsSummary());
        if (targetName != null) {
            Player target = Bukkit.getPlayerExact(targetName);
            if (target == null) {
                sender.sendMessage("§c玩家 " + targetName + " 不在线。");
                return;
            }
            PlayerSession s = plugin.players().session(target.getUniqueId());
            if (s == null) {
                sender.sendMessage("§7玩家 " + target.getUniqueId() + " 的会话尚未加载（未打开 /relife）。");
                return;
            }
            sender.sendMessage("§7玩家会话：§f" + target.getName() + " §8| §7阶段 " + s.phase
                    + (s.mode == null ? "" : " / " + s.mode)
                    + " §8| §7重开次数 " + s.profile.times
                    + " §8| §7已拥有天赋 " + s.profile.talents.size()
                    + " §8| §7事件 " + s.profile.events.size()
                    + " §8| §7成就 " + s.profile.achievements.size());
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> options = new ArrayList<>();
            if (sender.hasPermission("relife.play")) {
                options.add("open");
                options.add("help");
            }
            if (sender.hasPermission("relife.admin")) {
                options.add("reload");
                options.add("status");
                options.add("migrate");
            }
            for (String option : options) {
                if (option.startsWith(prefix)) out.add(option);
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("status") && sender.hasPermission("relife.admin")) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(p.getName());
            }
        }
        return out;
    }
}
