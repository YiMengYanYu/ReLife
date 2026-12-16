# ReLife · 人生重开模拟器（Minecraft 插件）

ReLife 是参考开源项目 [VickScarlet/remake](https://github.com/VickScarlet/remake) 制作的 Minecraft 服务端移植插件，把“抽天赋 → 分属性 → 逐年经历人生 → 总结 → 锁定天赋 → 重开”的完整流程做成原版箱子界面里的小游戏。

- 只安装服务端插件，不需要客户端模组、资源包或额外依赖插件。
- 所有交互在服务端原生 GUI 中完成：主菜单、模式选择、十连抽、天赋选择、属性分配、名人角色、人生轨迹、总结、成就、感谢、人生档案、确认与异常界面。
- 游戏数据、存档、历史与图鉴全部本地保存，不依赖外部服务。
- 玩法数据与文本来自 `VickScarlet/remake`（参考提交 `3308092f68d0dbbfea51f08492fba4fcd4a5df66`），许可证见文末。

## 1. 环境与兼容性

| 项目 | 说明 |
|---|---|
| 插件版本 | `1.0.0` |
| 编译目标 | Spigot API `1.20.1-R0.1-SNAPSHOT`，Java 17 字节码；单 JAR 通用 |
| 服务端 Java | 1.20.1/1.20.4 使用 Java 17；1.20.6–1.21.11 使用 Java 21；26.x 使用 Java 25 |
| 构建 | Gradle `9.3.0` Wrapper + Groovy DSL |
| 客户端 | 对应版本的 Minecraft Java 版（原版协议），无需资源包/模组 |
| 服务端依赖 | 仅 Spigot API（编译期 `compileOnly`，不打进 JAR）；运行时使用服务端自带 Gson |

实际验证范围：

- Paper 完整经典流程（开局、重开、重启、全部界面）：`1.20.1`、`1.20.4`、`1.20.6`、`1.21.1`、`1.21.4`、`26.1.2` 通过；`26.2` 经 ViaBackwards 转换客户端通过。
- Paper `26.3`、`26.4`（Alpha）：经 ViaVersion/ViaBackwards 转换客户端测试，完整流程可走通，个别经转换后的槽位读取检查未通过；建议用对应原版客户端确认显示效果。
- Paper `1.21.11`：已验证启动、数据加载与主界面渲染，自动化客户端点击在该版本未完整跑通，建议用真实客户端复测完整流程。
- Spigot 完整经典流程：`1.20.1`、`1.21.1`、`1.21.11` 通过；Spigot `26.4` 未实测。

核心插件只依赖 Spigot API，不调用 NMS、CraftBukkit 内部类或 Paper 专属 API。兼容处理（`InventoryView` 在 1.21+ 由类改为接口、附魔常量变化、可选 AuthMe API 检测）通过运行期公共 API 完成。

## 2. 安装与构建

### 安装

把 `build/libs/ReLife-1.0.0.jar` 复制到服务端 `plugins/` 目录并重启服务器。控制台出现以下日志表示加载成功：

```text
[ReLife] 数据加载完成：天赋 184 / 名人 100 / 事件 1720 / 年龄池 501 / 成就 165 / 特别鸣谢 1152
```

玩家输入 `/relife` 或 `/rl` 打开界面；普通玩家默认拥有权限。游戏操作全部在 GUI 内点击完成，不使用聊天输入年龄、属性或选项。

### 从源码构建

在项目根目录执行：

```powershell
.\gradlew.bat clean build
```

产物为 `build/libs/ReLife-1.0.0.jar`。需要可用的 JDK 17（也可以按标准 Gradle 方式提供 Java 17 工具链）。测试使用 JUnit 5，共 67 个测试。

构建脚本已处理 Windows + JDK 17 下中文项目路径引起的 `@argfile` 编码问题：检测到非 ASCII 路径时，自动把测试运行时复制到系统临时目录的 ASCII 路径后再运行 JUnit，不影响主编译和 JAR 输出。若 IDEA 曾报依赖解析失败，先点 Gradle 面板 Reload/Sync 再 Build。

若 Gradle 用户缓存损坏（例如断电后出现 `Could not parse POM` 或锁协议错误），可停止 Gradle 后清理对应缓存再构建：

```powershell
.\gradlew.bat --stop
Remove-Item -Recurse -Force "$env:USERPROFILE\.gradle\caches\modules-2\files-2.1\org.junit"
.\gradlew.bat clean build
```

## 3. 玩法流程

### 3.1 主菜单与解锁

- 主菜单包含“立即重开”；完成 1 局后解锁“成就与统计”“感谢”“人生档案”（`game.features-unlock-runs`，默认 1）。
- 前 10 局直接进入经典模式；完成 10 局后“立即重开”先进入模式选择（`game.mode-unlock-runs`，默认 10）。
- 经典模式：十连抽天赋、自由分配属性；名人模式：先抽前世名人，角色自带属性与天赋，再分配额外点数。

### 3.2 经典模式

1. **十连抽**：每局一次，不可重抽。基础权重白 889 / 蓝 100 / 紫 10 / 橙 1。
   - 紫卡倍率 = `1 + judge(已重开次数)`，重开 0/10/30/50/70/100 次时倍率为 1/2/3/4/5/6。
   - 橙卡倍率 = `1 + judge(已达成成就数)`，达成 10/30/50/70/100 个成就时递增。
   - 只抽未拥有的非专属天赋；上局锁定天赋必定出现在本局十连中。
2. **选择天赋**：默认从抽到的 10 个中选 3 个（`min/max-talent-picks`）。选中可再点取消；达到上限或与已选天赋互斥时给出提示。
3. **盲盒结算**：确认时展开 `replacement` 天赋链（按权重列表或稀有度），并累计所有实际获得天赋的 `points`。
4. **分配属性**：总点数 = 基础点数（默认 20）+ 额外点数；四项各 0..单项上限（默认 10），必须全部用完。支持四项 −/+ 与随机分配；“返回修改天赋”保留抽卡结果与已选。
5. **开始新人生**：初始快乐取 `initial-spirit`（默认 5），进入逐年推进。

### 3.3 名人模式

- 每批展示不重复角色（默认 3 名）；“都不是，再抽一批”按权重继续抽取。
- 角色自带四项基础属性与固定天赋；分配页只分配额外点数。
- 累计抽取角色数达到 `unique-limit × 100` 后出现“独一无二的我”：随机生成四项属性与 1..5 个非专属天赋，每名玩家仅生成一次并永久保留。
- 名人模式天赋不可锁定；结算时沿用此前经典模式的锁定设置。

### 3.4 逐年人生

每年按以下顺序结算：

1. 已有天赋按条件与 `max` 触发；
2. 在对应年龄池中从高优先级到低优先级寻找满足条件的事件并按权重抽取；
3. 执行事件满足条件的分支链，结算属性、年龄与生命变化；
4. 触发 `TRAJECTORY` 成就；
5. 生命低于 1 时人生终结，可进入人生总结。

长文本自动折行，每页最多 12 行，可翻页和翻阅上一条/下一条记录。“自动播放”按 `ui.auto-interval-ticks`（默认 10 tick）推进，可随时开关；关闭界面、死亡、切换世界、退出或关服时自动停止。

### 3.5 总结、锁定与重开

- 总结按历史最高值结算：`总评 = floor((颜值 + 智力 + 体质 + 家境 + 快乐) × 2 + 享年 / 2)`，展示各项评级与本局全部天赋。
- 经典模式可在总结页锁定本局已拥有的天赋（默认最多 1 个）；一个都不选时结算会清除旧锁定。
- “再次重开”触发 `END` 成就，重开次数 +1，合并图鉴/成就统计，写入人生档案并返回主菜单。
- 主动关闭窗口只暂停并保存，再次 `/relife` 回到原界面；自动播放不会自动恢复。

### 3.6 成就、感谢与档案

- 共 165 个成就：`START`（7）、`TRAJECTORY`（149）、`SUMMARY`（5）、`END`（4），含隐藏成就；隐藏未达成显示 `???`，每页 36 个。
- 感谢页列出 1152 条致谢并分页显示，每次打开随机打乱各分组顺序。
- 人生档案记录已结算人生的轮次、享年、总评、最高属性、天赋、成就与结算时间；默认保留最近 20 条。

## 4. 命令与权限

| 命令 | 权限 | 默认 | 说明 |
|---|---|---|---|
| `/relife`、`/relife open`、`/rl` | `relife.play` | 所有玩家 | 打开或恢复自己的界面 |
| `/relife help` | `relife.play` | 是 | 命令帮助 |
| `/relife reload` | `relife.admin` | OP | 校验并热重载 `config.yml`；非法配置给警告/修正，YAML 语法错误时保留旧配置；`data/*.json` 只在启动时读取 |
| `/relife status [玩家]` | `relife.admin` | OP | 查看数据、配置、会话、自动任务、待写快照和主线程耗时；带玩家名可查看该玩家阶段与进度 |
| `/relife migrate <旧UUID> <新UUID> [--confirm]` | `relife.admin` | OP | 备份后把旧 UUID 存档迁移到新 UUID；目标已有主档/备份时需追加 `--confirm`；详见“正版与离线模式” |

## 5. 配置

首次启动释放 `plugins/ReLife/config.yml`，默认值与参考实现一致。主要配置：

| 键 | 默认 | 说明 |
|---|---:|---|
| `game.features-unlock-runs` | 1 | 成就/感谢/档案入口解锁所需完成局数，0..100000 |
| `game.min-talent-picks` / `max-talent-picks` | 3 / 3 | 经典模式天赋选择数，1..3，且 min ≤ max |
| `game.talent-pull-count` | 10 | 十连抽张数，1..10，且不小于可选上限 |
| `game.base-points` | 20 | 经典模式基础点数，0..40 |
| `game.allocation-limit` | 10 | 单项属性上限，1..10 |
| `game.initial-spirit` | 5 | 初始快乐，-100..100 |
| `game.lock-limit` | 1 | 每局可锁定天赋数，0..10，且不超过抽卡张数 |
| `game.mode-unlock-runs` | 10 | 解锁模式选择的完成局数，0..100000 |
| `game.chara-pull-count` | 3 | 名人模式每批角色数，1..6 |
| `game.unique-limit` | 10 | 唯一角色阈值 = 本值 × 100 |
| `game.talent-rate-base.white/blue/purple/orange` | 889/100/10/1 | 稀有度权重，不能为负，总和须大于 0；任一非法会回退全部默认权重 |
| `ui.auto-interval-ticks` | 10 | 自动播放间隔，2..200 tick |
| `ui.click-cooldown-millis` | 150 | GUI 点击冷却，0..2000 ms |
| `storage.history-limit` | 20 | 每人保留的人生档案数，0..200（0 不记录） |
| `auth.respect-authme` | true | 安装并启用 AuthMe 时检查登录状态；未安装无副作用 |

非法规格值会被修正/回退并写入中文警告。

## 6. 数据与存档

### 文件布局

```text
plugins/ReLife/
├── config.yml
├── data/
│   ├── talents.json       (184)
│   ├── characters.json    (100)
│   ├── events.json        (1720)
│   ├── ages.json          (501 个年龄事件池)
│   ├── achievements.json  (165)
│   └── specialthanks.json (1152)
├── players/
│   ├── <玩家 UUID>.json
│   ├── <玩家 UUID>.json.bak
│   ├── <玩家 UUID>.corrupt-*.json
│   ├── <玩家 UUID>.bak.corrupt-*.json
│   └── <玩家 UUID>.migrated-*.json(.bak)
└── backup/migrations/<时间>-<旧>-to-<新>/
```

- `data/*.json` 首次启动从 JAR 释放，可修改但需重启生效。文件缺失会从 JAR 补齐；JSON 解析失败或跨文件引用/结构校验失败会记录原因并回退内置数据。
- 玩家存档以服务端 `Player#getUniqueId()` 的 UUID 为文件名，保存 `profile`、进行中的阶段与完整游戏状态、逐年日志、抽卡/分配结果、唯一角色与人生档案。`MODE/HOME` 及进行中阶段会保存；成就/感谢/档案页重启后回主菜单；自动播放与确认浮层不持久化。
- **写入流程**：先写 `<uuid>.json.tmp` 并用 `FileChannel.force(true)` 刷盘；把上一份有效主文件经 `.bak.tmp` 刷盘后原子轮换为 `.json.bak`；再原子替换主文件。写盘在单独 IO 线程完成，主线程只提交不可变快照；同一玩家的连续保存合并，写成功后释放内存中的待写快照。
- **保存节点**：抽卡、选天赋、确认分配、随机分配、开始人生、每年推进/自动推进、锁定、结算、重开、确认放弃、UUID 迁移。纯翻页不写盘。异常强杀最差丢失最后一个尚未落盘的按钮动作或一年自动推进。
- **读取恢复顺序**：主文件 → `.json.bak` → 隔离损坏文件并新建。空文件、截断、乱码、关键字段缺失或 `schemaVersion` 不匹配均按损坏处理；有效备份自动写回主文件。主/备份均损坏时改名为 `.corrupt-*` / `.bak.corrupt-*` 保留，单人损坏不影响其他玩家。启动时清理遗留的 `.json.tmp` / `.json.bak.tmp`。
- **退出与关服**：退出立即保存；死亡或切换世界关闭 GUI、暂停自动播放并保留进度；插件卸载/服务器关闭时取消自动任务、关闭自己的容器、保存所有在线会话并等待 IO 队列落盘。
- **异常分支**：高龄复活后无可用事件时捕获 `NoEventException`，回滚本次推进并显示异常界面，可重试下一年、按当前状态结算或确认放弃。
- **数据备份与恢复**：停服后复制整个 `plugins/ReLife/` 即可备份。恢复时停服替换 `players/<uuid>.json`（或把 `.json.bak` 复制为 `.json`）；`config.yml` 与 `data/*.json` 同样停服替换。UUID 迁移前的原件保存在 `backup/migrations/`，可按文件名复制回 `players/`。

## 7. 正版、离线模式与登录验证

- **统一按服务端 UUID 存档**：使用 `Player#getUniqueId()`，不以玩家名作键、不自行生成 UUID、不调用 Mojang 或外部验证服务。BungeeCord/Velocity 转发到后端的 UUID 同样适用。
- **离线模式**：离线 UUID 由玩家名计算且区分大小写；改名或只改大小写会被视为新玩家。插件不会按名称自动合并或转移存档，避免同名顶号冒领数据。正版与离线模式切换后 UUID 通常变化，旧档保留在原 UUID，使用迁移命令处理。
- **管理员迁移**：`/relife migrate <旧UUID> <新UUID>` 仅 `relife.admin` 可用。仅接受标准 UUID 参数；迁移前自动把旧/目标的当前主档与备份复制并刷盘到 `plugins/ReLife/backup/migrations/<时间>-<旧>-to-<新>/`；目标已有主档或备份时第一次只提示，追加 `--confirm` 才覆盖；目标写入成功后旧活动文件改名归档为 `<旧UUID>.migrated-*.json(.bak)`。旧/新 UUID 玩家在线或对应会话仍在内存中时命令不执行，请先让其退出。
- **登录验证建议**：离线模式本身不防止冒名登录，建议服主安装登录验证插件（例如 AuthMe）。ReLife 提供可选 AuthMe 联动（`auth.respect-authme: true`）：服务器启用 AuthMe 时通过其公开 API 检查 `isAuthenticated(Player)`，未登录或状态无法确认时 `/relife` 不打开，已打开界面在下次点击/自动推进时关闭并暂停；未安装 AuthMe 无影响。使用其它登录插件时，请让它拦截 `/relife` 或认证前不授予 `relife.play`。

## 8. 与原项目的关系及实现差异

1. 参考实现当前没有事件选项界面：事件通过年龄池权重抽取并按条件自动分支；玩家选择集中在选天赋、分配属性、选名人角色与总结锁定。本插件按源码实现。
2. 网页/控制台滚动日志改为箱子 GUI + Lore + 分页（叙事每页 ≤12 行、约 34 列宽折行），内容、顺序与数值保持一致。
3. 网页专属元素（主题切换、SVG 标题、控制台 TUI、云存档适配器等）不移植；参考中的“排行榜”仅提示没有排行榜，本插件没有制作该按钮。
4. 唯一角色抽取计数在本次流程中随存档保留；重抽会清空当前角色选择；生成后的唯一角色永久保留。
5. 新增人生档案、确认放弃与异常界面兜底；确认放弃不会增加重开次数或写入档案。
6. 概率权重、初始点、解锁阈值、自动间隔、点击冷却等可配置，默认值与参考一致。

## 9. 项目结构

```text
ReLife/
├── build.gradle / settings.gradle.kts / gradle.properties / gradlew(.bat) / gradle/wrapper/
├── src/main/java/org/ymyu/relife/
│   ├── ReLife.java                 插件入口、异步数据加载、配置重载、关服
│   ├── engine/                     纯 Java 引擎（无 Bukkit 依赖）
│   ├── session/                    会话、存档 DTO/SaveMapper、PlayerStore、PlayerManager
│   ├── gui/                        箱子 GUI 渲染、动作表、物品构建、日志分页
│   ├── data/                       数据目录准备与回退
│   ├── config/                     配置校验与安全回退
│   ├── command/                    命令与 Tab 补全
│   ├── compat/                     跨版本公共 API 适配与可选 AuthMe 检测
│   └── listener/                   容器点击/拖拽/关闭、退出、死亡、切世界
├── src/main/resources/             plugin.yml、config.yml、data/*.json
├── src/test/                       67 个 JUnit 5 测试与参考金标准
├── build/libs/ReLife-1.0.0.jar     构建产物（未提交时可重新构建）
└── README.md
```

## 10. 常见问题

- **提示游戏数据尚未加载完成？** 数据在后台线程加载，通常启动后 1 秒内就绪；查看控制台是否有 `[ReLife] 数据加载失败`。加载失败不会崩服。
- **改完配置没变化？** 执行 `/relife reload`（需要 OP 或 `relife.admin`）；修改 `data/*.json` 需重启服务器。
- **关闭界面后人生还在吗？** 在。自动播放暂停、进度保存；再次 `/relife` 回到原界面。彻底放弃请在界面中点击返回并在确认页确认。
- **离线模式玩家改名后进度没了？** 离线 UUID 随名字变化，改名/改大小写被视为新玩家；请让原名字玩家登录，或使用管理员迁移命令把旧 UUID 存档迁到新 UUID。
- **玩家重名顶号会丢档吗？** 旧连接退出时会保存并清理会话，新连接从磁盘恢复同一 UUID 存档；请使用登录验证插件降低离线冒名风险。
- **JAR 中包含服务端 API 吗？** 不包含。Spigot API 仅编译期使用，JAR 只含插件类、配置与游戏数据；服务端需提供 Spigot/Paper API 与 Gson。

## 11. 许可与来源声明

本插件的 Java 源码、GUI 设计、存档实现与文档为项目新写；玩法规则、数值、事件文本、天赋描述、名人资料、成就资料与特别鸣谢名单来自开源项目 `VickScarlet/remake`，这些内容仍受其原许可证约束。

- 参考仓库：<https://github.com/VickScarlet/remake>（参考提交 `3308092f68d0dbbfea51f08492fba4fcd4a5df66`）
- 上游数据 `packages/data/src/*.xlsx` 使用其 `v-transform` 工具转换为参考数据后导出为本插件 `data/*.json`；`v-transform` 仅作构建期工具，未包含在插件中。
- Minecraft、Spigot、Paper 的商标与版权归各自权利人所有；Gson 随服务端提供，JUnit 仅用于测试。

上游项目采用 MIT License：

```text
MIT License

Copyright (c) 2021-2026 神戸小鳥 and 神户小德

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
