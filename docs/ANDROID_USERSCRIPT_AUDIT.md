# Lexi Android 与油猴脚本审计

审计日期 2026-12-11。基线为 `45422ed` 加审计时工作区已有的 Android 改动。范围覆盖查词与翻译、词库、复习、外部取词入口、备份与坚果云、网页注入和两端布局。依据包括源码、现有测试、README 和设计文档。

Lexi 在手机应用或网页中查词、翻译并管理个人复习进度，两端以 JSON 备份和手动坚果云快照交换数据。按单人、多设备、多标签页使用评估，数据量参考 README 的上限，即 10,000 个词条、每方向 10,000 张卡以及 30,000 条历史。下文的触发场景来自代码推导，布局和性能项附建议测量方式。

## 优先修复

### 01 · P1 · Android 复习旧卡会用完每日新词额度

给 20 张旧卡评分后，即使今天从未引入新词，默认 20 张新词额度也会归零。Android 用最后一次评分时间计数，学习中、重学和长期复习的评分都被纳入。脚本用首条评分日志的 New 状态和学习日计数，暂停出题的反向卡仍保留已用额度。Android 应对齐此规则，覆盖旧卡评分、同日复评、凌晨 4 点切日及反向卡暂停。 [Android 队列](../app/src/main/java/com/lexi/android/core/review/ReviewQueue.kt#L49) · [脚本额度规则](../lexi.user.js#L2268) · [复习设计](REVIEW_DESIGN.md#L38)

### 02 · P1 · 合法备份相加后可以形成无法完整备份的词库

例如本机和导入文件各有 16,000 条不同 ID 的历史，两边独立校验都能通过。Android 的导入将并集直接写入 Room，脚本的文件导入也将并集直接写入存储。合并成 32,000 条后，两端 JSON 导出或同步会碰到 30,000 条上限。先校验最终合并结果的条数和编码体积，再写入，超限时指出具体集合。回归测试应断言超限导入结束后原库无变化。另需让日常增长接近导出上限时有可操作的提示，因为正常查词也可以持续累积历史。 [Android 导入与导出](../app/src/main/java/com/lexi/android/data/LexiDatabase.kt#L75) · [脚本导入](../lexi.user.js#L5575) · [脚本导出](../lexi.user.js#L5550) · [备份约束](../README.md#L79)

### 03 · P1 · Android 导入先整文件读入主线程，再检查大小

选取大文件或缓慢的云盘文档时，文件选择回调启动的 UI 协程会同步打开流并读到结尾。之后 Compose 在计算预览时执行 JSON 解析，解析入口还会分配一份 UTF-8 字节数组用于判断 32 MiB 限制。设备可能先卡顿或耗尽内存。读取时按字节限长并放到 IO 调度器，解析放到后台，保留取消与明确的超限提示。导出流也应在 IO 调度器写入，同时避免重复编码同一份备份。 [文件选择和预览](../app/src/main/java/com/lexi/android/MainActivity.kt#L216) · [大小校验](../app/src/main/java/com/lexi/android/data/SchemaV3.kt#L89) · [WebDAV 已有的限长读取](../app/src/main/java/com/lexi/android/core/sync/NutstoreWebDav.kt#L155)

### 04 · P1 · Android 历史从第 501 个词起可能无法找到

DAO 先按最近查询取 500 组，页面随后才按「最早」「次数」排序和按词筛选。一个在最近 500 组之外的高频词无法通过「次数」或精确词名找到，界面还会显示没有匹配。把筛选和排序放到分页截断之前，在数据库查询中完成；用 501 个词验证最老、最高频及精确搜索。 [历史 SQL](../app/src/main/java/com/lexi/android/data/LexiDatabase.kt#L45) · [页面排序与筛选](../app/src/main/java/com/lexi/android/MainActivity.kt#L694)

### 05 · P1 · Android 生词本的「最近」「最早」实际按到期时间排列

两个先后收藏的词，复习导致到期顺序变化后，「最近收藏」的直观排序会跟着变。「最早」和「到期」走同一排序，均使用 `dueAt`。最近和最早应按 `addedAt` 排列，到期应按 `dueAt` 排列，并将筛选标签明确为收藏时间或到期日。 [生词映射及排序](../app/src/main/java/com/lexi/android/MainActivity.kt#L703)

### 06 · P1 · Android 请求重叠时旧结果可能覆盖新结果

手动查 A 时马上从另一应用分享 B，手动协程和根据请求 ID 启动的协程可以同时运行。A 后完成时仍能更新结果、清空待处理查询和关闭忙碌状态。刷新词条与补中文也会回写当前卡片，需要纳入同一套结果归属检查。用一个当前请求任务取消旧任务，检查结果所属请求再更新界面，并明确哪些完成的查询可写历史。以可控延迟验证 A 晚于 B 返回、旧失败、取消及切页。 [查词完成和外部入口](../app/src/main/java/com/lexi/android/MainActivity.kt#L477) · [词条刷新与中文辅助](../app/src/main/java/com/lexi/android/MainActivity.kt#L561)

### 07 · P1 · Android 可审核的安装范围与设计文档有明显差距

构建配置的 `minSdk = 37` 会拒绝在 API 36 及以下设备安装。设计文档建议 26 并列出 API 29、34 的验证目标，也留了按设备分布重新确认的空间。如果 37 是当前个人设备的明确门槛，写入安装文档。如果希望覆盖设计里的设备，先核对直接调用的系统 API 及依赖最低要求，再定义并验证新的最低版本。 [实际构建配置](../app/build.gradle.kts#L15) · [兼容设计](ANDROID_APP_DESIGN.md#L108)

## 应修复

### 08 · P2 · 两端无变化的同步仍有明显本地写入或序列化成本

Android 即使比较后跳过上传，也会进入本地提交，重新快照、合并并 REPLACE 所有词条、历史、卡片。脚本的差量写入会逐条比较序列化后的新旧记录，避免了无变化时重写存储。Android 可在同一事务内比较实际变化，只批量写新增和更新行，保留现有本地并发检查。用空变更、单条新增和 30,000 条历史测写入行数和耗时。 [Android 同步提交](../app/src/main/java/com/lexi/android/core/sync/NutstoreSyncService.kt#L75) · [Room 全量写入](../app/src/main/java/com/lexi/android/data/LexiDatabase.kt#L81) · [脚本差量写入](../lexi.user.js#L2858)

### 09 · P2 · Android 在主线程重复解码和规划整个复习库存

今日页和复习页获取整批卡片，随后在 UI 协程做规划；每次评分后重新读取和规划。规划内同一卡可解码数次，启用反向卡并计算对应正向卡的延后规则时还有线性查找。在 10,000 张卡附近先测评分到下一张的延迟。最小优化是每轮只解码一次，用词和方向索引关联卡片，并将纯计算移出主线程。 [页面重算](../app/src/main/java/com/lexi/android/MainActivity.kt#L820) · [规划与兄弟卡查找](../app/src/main/java/com/lexi/android/core/review/ReviewQueue.kt#L27)

### 10 · P2 · Android 空复习页不会在下一张短间隔卡到期时更新

只剩一张短间隔学习卡时，评分触发重算后页面可能显示「当前没有可复习卡片」。保持该页并等到到期，现有加载触发器仅依赖数据库实例和设置，没有按到期时间重算。页面应区分真正空库存与稍后到期，显示下一张时间，并在到点或恢复前台时重载。 [Android 加载与空状态](../app/src/main/java/com/lexi/android/MainActivity.kt#L820) · [脚本等待页](../lexi.user.js#L5391)

### 11 · P2 · Android 保存失败的词库删除与撤销缺少局部反馈，撤销还可能覆盖新进度

词库删除或撤销的 UI 协程直接调用仓储。数据库写入异常时缺少该操作的用户反馈；撤销收藏删除时，旧卡快照直接 REPLACE。若用户在同步进行中切到词库并删除收藏，同步又在撤销前把同一词的新进度写回，旧快照可能覆盖新进度。让失败保留当前列表和重试入口，撤销事务检查同键数据，存在新进度时拒绝覆盖或按明确规则处理。 [词库操作](../app/src/main/java/com/lexi/android/MainActivity.kt#L726) · [直接恢复旧卡](../app/src/main/java/com/lexi/android/data/LexiDatabase.kt#L129)

### 12 · P2 · 油猴在输入筛选词时重复读取和分组整份历史

每次 `input` 都重绘，重走 GM 键枚举、逐条读取、按词分组和组内排序。每页只渲染 50 项，读取工作量仍按全库增长。词条详情的足迹也会再次扫描历史。在已打开的词库内复用按数据修订版本计算的历史分组，筛选和翻页只读内存；本页增删或跨标签更新后使缓存失效。用 30,000 条历史记录测输入响应和每次交互的 GM 读取次数。 [GM 读取](../lexi.user.js#L2842) · [分组排序](../lexi.user.js#L2811) · [词库重绘](../lexi.user.js#L5146) · [输入触发](../lexi.user.js#L5207) · [词条足迹](../lexi.user.js#L4812)

### 13 · P2 · 油猴文件导入会重新写入全库，失败后的跨标签视图可能滞后

同步把旧快照传给 `writeLearningData`，文件导入未传，导致导入少量新词也逐条重写现有记录。中途失败的捕获路径直接报错，没有发布数据修订通知；另一个保持打开的标签页可能仍显示旧状态。确认后已有最新本地快照，将其传入差量写入，并在发生部分写入时发布修订通知。给 GM 写入注入中途失败，验证二次导入可恢复且其他标签可刷新。 [写入实现](../lexi.user.js#L2858) · [同步失败通知](../lexi.user.js#L3025) · [文件导入写入](../lexi.user.js#L5581)

### 14 · P2 · 油猴原文高亮在动态网页上可能造成滚动掉帧

保留阅读标记时，观察器监听整页子树内容变化，捕获阶段也监听滚动。更新会遍历祖先并读取计算样式、布局和选区矩形；旧浏览器的矩形高亮还会重建节点。文章侧栏持续更新或快速滚动时，这些更新可能在一帧内多次执行。先将滚动和变更合并到每帧一次，再用动态页面检查回到原文、源节点替换、两种高亮路径和帧耗时。 [布局读取](../lexi.user.js#L3535) · [观察范围](../lexi.user.js#L3577) · [滚动监听](../lexi.user.js#L5971)

### 15 · P2 · Android 评分按钮在窄屏与大字号下空间不足

四个评分按钮在卡片内固定单行等宽分布。按 320 dp 宽、页面水平留白 40 dp、卡内留白 48 dp 和按钮间距 18 dp 计算，每项约 53.5 dp，再扣除内边距后约 41.5 dp。大字号下两个中文字容易换行，评分组还与长答案位于同一个滚动列。为窄宽或大字号提供两行布局，验证按钮可读、可聚焦、长答案下评分和撤销容易找回。建议实测 320/360 dp、字体 1.3×/2×、横屏和 TalkBack。 [页面留白和滚动](../app/src/main/java/com/lexi/android/MainActivity.kt#L311) · [卡片内留白](../app/src/main/java/com/lexi/android/MainActivity.kt#L881) · [评分布局](../app/src/main/java/com/lexi/android/MainActivity.kt#L926)

### 16 · P2 · 油猴移动端主操作的触控面积缺少统一下限

紧凑模式下关闭按钮是 36×36 CSS px，导航最小高度 40 px，词库详情、页脚等部分操作已采用 44 px。键盘出现时面板按可见高度缩小，关闭和返回等动作更需要稳定命中。优先把关闭、返回和评分等关键动作的命中区对齐到现有 44 px 设计，并实测 320 px 宽、横屏、软键盘和浏览器缩放，避免压掉首个可滚动条目。 [紧凑布局与控件尺度](../lexi.user.js#L3307) · [可见视口逻辑](../lexi.user.js#L3480) · [现有浏览器几何断言](../tests/mobile-layout.browser.mjs#L157)

### 17 · P2 · 两端缺少直接锁定共享行为的回归用例

Android 有备份解析、合并、调度、队列和输入的 JVM 测试，脚本覆盖大量模拟 DOM、复习和 WebDAV 场景。两套用例各自使用本端数据生成结果，类似第 01 项的跨端分歧可以同时通过测试。用一份小型共享合成备份验证两端读取、首评额度、字段保留和冲突日志重放。Android 再补文件导入边界、Room 并发提交和外部取词覆盖旧请求三个入口测试。 [Android 队列用例](../app/src/test/java/com/lexi/android/core/review/ReviewQueuePlannerTest.kt) · [Android 备份用例](../app/src/test/java/com/lexi/android/data/BackupCodecTest.kt) · [脚本核心用例](../tests/core.test.cjs) · [脚本 UI 用例](../tests/ui.test.cjs)

## 后续优化

### 18 · P3 · Android 宽屏仅改变导航，长文本仍占满内容区

达到 600 dp 时底栏换为侧栏，查词、复习和设置列仍随窗口拉伸。平板横屏上的长释义容易形成过长行，评分、设置和段落的视觉关系也更松散。给文本型页面设最大阅读宽度并居中，词库继续使用列表所需宽度。优先验证 600 dp 临界宽度和大字号。 [宽屏切换与列宽](../app/src/main/java/com/lexi/android/MainActivity.kt#L279)

### 19 · P3 · Android 系统备份范围应与应用内隐私说明一致

Manifest 允许系统备份，且本次 lint 报告缺少显式的数据提取规则。词库历史可以包含所选上下文，系统备份和换机迁移是否包含这些数据取决于设备及规则。明确要保留和排除的数据，把凭据存储及其密钥生命周期纳入换机测试，并在用户说明里写明系统备份和手动坚果云同步的各自范围。 [应用备份配置](../app/src/main/AndroidManifest.xml#L5) · [同步凭据存储](../app/src/main/java/com/lexi/android/core/sync/SyncCredentialsStore.kt)

## 验证记录

| 检查 | 结果 |
| --- | --- |
| `node --check lexi.user.js` | 通过 |
| `node --test --test-isolation=none tests/core.test.cjs tests/ui.test.cjs` | 207/207 通过。默认进程隔离在当前环境遇到 `spawn EPERM`，改用同进程模式 |
| `gradlew.bat :app:testDebugUnitTest :app:lintDebug --offline` | 构建成功。单测任务命中 Gradle 缓存，现有 XML 合计 14 项通过。Lint 本次完成，0 错误、6 个警告 |

处理顺序建议为新词额度、合并后的备份上限和 Android 文件读取，接着处理历史的可见性、排序及请求竞争。性能调整以大词库下的读取次数、写入行数和交互耗时验收。

本次未运行 Android 真机、模拟器、实际 Tampermonkey 浏览器矩阵或真实坚果云，也未采集性能基准。布局问题按实现和几何约束评估，尚无实机截图。未逐行检查内嵌 FSRS 库、签名发布流程和外部服务实现。
