# 漫华阅读器 · 全 Kotlin 重构 & 设计规范（2026-12-29，v1.20）

## 状态：100% Kotlin
`src/com/dsh/manhua/` 下共 43 个 Kotlin 文件、13909 行，**没有 .java 文件**。
构建：`~/apk-builder/build.sh`（Termux）：`aapt2 → kotlinc(全部 kt) → javac(0 文件) → d8(classes + kotlin-stdlib.jar + jsoup.jar + libs/*.jar) → apksigner`。
APK ≈ 1.81 GB（versionName 1.20 / versionCode 23；内嵌 MiniCPM-V 4.7 1B、llama.cpp、Real-ESRGAN x4v3 TFLite 与 libtensorflowlite_jni，仅 arm64）。

## 文件结构
| 文件 | 职责 |
|---|---|
| `Theme.kt` / `UiKit.kt` | 设计系统：色板（随主题/强调色）、深浅阅读器外壳色、圆角/间距 token；控件工厂（text/row/button/smallButton/inputStyle/topBar/indicator/roundBg/outlineBg/readerBar/readerButton/sectionTitle/listRow/divider/emptyState/centeredContent） |
| `MainActivity.kt` | 仅保留状态字段 + 一行转发（Activity 入口） |
| `AppShell.kt` | 生命周期（onCreate/onResume/onPause/onDestroy）、崩溃处理（写应用私有 manhua-crash.txt）、后台更新检查、索引/Cookie 加载、轻小说文库登录 WebView、主题应用、缓存清理、沉浸系统栏、按键（音量/方向键翻章）、返回键、配置变化重排、图源增删排序导入、旧内置源清理与内置源导入迁移（`.builtin-sources-4`）、章节顺序缓存选择性迁移（`.chapter-order-2`） |
| `ShelfScreen.kt` | 漫画书架 / 小说书架（网格、排序/筛选弹窗、搜索历史、⋯菜单） |
| `ShelfLogic.kt` | 长按菜单、筛选 `filterShelf`、排序 `sortShelf`、小说换源 |
| `SearchScreen.kt` / `SearchLogic.kt` | 搜索结果页（漫画/小说）、搜索源选择、多源并发搜索（增量刷新）、结果排序打分 |
| `OpenLogic.kt` | 打开漫画详情（缓存秒开+后台刷新）、打开小说（离线目录缓存）、打开漫画章节（离线图片优先）、打开小说章节 |
| `ComicDetailScreen.kt` / `NovelDetailScreen.kt` / `NovelTocScreen.kt` | 详情页 / 小说详情 / 小说全部章节 |
| `ComicReaderScreen.kt` / `ComicPagerScreen.kt` / `ImageAdapter.kt` | 漫画阅读器（工具栏、点击分区、双指缩放、自动翻页）、`ZoomImageView`、看大图、横屏双页 `dualPager` |
| `MultiSourceClean.kt` | 多源净版：全部自定义源搜索同章→pHash 序列对齐→逐页多数决/质量优先；去广告模式（adMode）用全部源 + 页序兜底、逐页候选聚类后每页一次本地模型选择、多源合成；对齐模式保留两源歧义页模型复核；低/中/高强度、缓存门槛、结果页按图片 URL 记录各自 Referer |
| `PageFusion.kt` | 去广告后的干净页合成：只融合宽高比接近且分块像素差很小的其他源版本，加权平均 + USM 锐化，再调用 `ImageSr` 超分；输出 clean-pages 或失败回退 |
| `ImageSr.kt` | 第二模型 Real-ESRGAN x4v3（TFLite w8a8）；assets 模型复制到 cacheDir、128×128 分块推理、最多 2 倍/最长边 2200、开关与日志 |
| `CleanStore.kt` | 每章对齐/模型状态的持久化（images/refs/summary/review/modelReviewed/modelSummary）；对齐、模型各跳过已完成章节；模型结果写回离线缓存并清理 clean-pages/clean-originals |
| `LocalVision.kt` | 内嵌 MiniCPM-V 1B/llama.cpp 的启动、样张测试、进程与超时管理；调用带 `--jinja`（使用模型自带的非思考模板）；模型权重按 native lib 方式打进 APK |
| `NovelReaderScreen.kt` / `NovelHelpers.kt` | 小说阅读器（竖屏滚动、横屏单页左右翻页、手势、长按菜单、进度条、位置记忆）、插图分块、字体、分页容量、背景色、排版保存 |
| `DialogsScreen.kt` / `ReaderDialogsScreen.kt` | 外观选择、阅读历史、书签、更多菜单、排版、亮度、本章搜索、背景色、睡眠定时 |
| `OfflineLibrary.kt` | 把 `files/data/offline` 按书聚合为封面/已缓存话数/大小，供离线缓存页和模型选择器使用；缺书目录时回退书架信息 |
| `DownloadScreen.kt` / `DownloadLogic.kt` | 离线缓存页（顶部可点开的活动任务、底部已缓存书籍、三枚按钮：多源对齐 / 本地大模型（去广告+画质增强，合并入口）/ 同时下载 N）、下载弹窗、小说离线下载（失败重试+failed.txt+补下）、队列持久化/恢复、整章下载 |
| `StorageScreens.kt` | 缓存/离线统计与清理、书源健康检查、备份/恢复 zip、导出阅读记录/书签、清理孤立正文 |
| `UpdateScreens.kt` | 书架批量检查更新、单本小说检查更新 |
| `ImportScreens.kt` | 链接导入（包子漫画 slug，或完整详情页 URL 命中自定义源后按该源导入；导入后排序并写详情缓存）、粘贴小说链接（多行/简写 id）、同时下载数 |
| `TtsSaveLogic.kt` | 听书朗读/连播、书签跳章、图片长按菜单、保存图片到相册 |
| `AppUtils.kt` | 时间、资产读取、更新频率、章节排序、离线路径、书架判定、进度读写、MD5/网络工具 |
| `Bzmanga.kt` / `Novels.kt` / `Sources.kt` | 包子漫画解析、5 个小说源解析、自定义图源（legado 导入 + CSS 源：bgurl、链接回退、tocUrl 正则改写、tocPost JSON 目录）；花火漫画专用模式（Supabase 搜索、内嵌目录、reader API 分批取图）；toc 输出源站发布顺序字段 `ord` |
| `Store.kt` / `ImageLoader.kt` | 本地数据存储、图片加载缓存 |
| `DownloadStore.kt` | 公共 Download 读写（Android 10+ 走 MediaStore.Downloads，低版本 File）：导出、备份、恢复备份列表 |
| `PageScreens.kt` / `SettingsScreen.kt` | 帮助页、图源管理页、设置页 |

## 平板 / 横屏
- `onConfigurationChanged` → 重算 `cols`（≥720dp 5 列 / ≥600dp 4 列 / 否则 2 列）并按当前页面重排（阅读器走 `pageRerender`）
- 窄屏设置/帮助/图源用 `UiKit.centeredContent(a, sv, 760f)` 宽屏限宽居中
- 小说横屏：**单页左右翻页**（左 1/3 上一页、右 1/3 下一页、中间切上下栏），`novelPageCapacity()` 满宽计算
- 漫画横屏：`ComicPagerScreen.dualPager` 双页（支持日漫 RTL）

## 迁移踩过的 Kotlin 坑（备忘）
- 字符串 `$var中文` 会被当作变量名 → `${var}中文`
- `UiKit.dp(ctx, x)` 要 Float；hex 字面量大时 `.toInt()`
- `GestureDetector.onFling` 第二参非空；`onSingleTapUp` 参数为 `MotionEvent`
- `CLIPBOARD_SERVICE` 要 `android.content.Context.CLIPBOARD_SERVICE`
- lambda 隐式 `it` 会遮蔽外层同名变量
- `val` 不能在 try/catch 两分支分别赋值（改 `val = try{}catch{}` 或 `var`）
- 从 Java 字段改为 Kotlin 属性后：跨文件可变属性失去智能转换（局部变量/`!!`），可空类型需 `?.`；`@JvmField` 供其他 Kotlin 直接字段访问、`@JvmOverloads` 给默认参数生成重载
- Kotlin object 的常量用 `const val` / `@JvmField` 才能被 Java 当静态字段

## 2026-12-27 迁移后修复（v1.1）
- 补 `versionCode=2` / `versionName=1.1`。
- 导出/备份/恢复改用 `MediaStore.Downloads`（API 29+），修 Android 11+ 分区存储 EACCES；恢复改为查询媒体库备份列表，实测能列出并实际恢复。
- 崩溃日志从 Download 改到应用私有 `files/manhua-crash.txt`，设置页读取（旧 Download 文件仍作兼容读取）。
- 清掉 18 个规则加密且多数站点失效的内置 legado 源；`.builtin-sources-2` 启动迁移按名称删除旧内置源，保留用户自定义源。

## 2026-12-27 追加：多图源 + 书架加书（v1.2）
- 升 `versionCode=3` / `versionName=1.2`，APK 1,135,285 B。
- `assets/builtin-sources.json` 加入 3 个可用漫画源：`包子漫画（备用·www）`（www.kukuc.co）、`包子漫画（备用·tw）`（tw.kukuc.co）、`漫画库`（www.manhuaku.com.cn）；启动迁移标记 `.builtin-sources-3`，启动时导入并保留用户自定义源。
- `Sources.kt`：`pick` 支持 `bgurl`；search 支持列表项自身为 `<a>`；toc 支持 `tocUrlFrom/tocUrlTo` 正则改写（把包子的 `/user/page_direct?...` 改写成 `/comic/chapter/...` 直链）与 `tocPost/tocJsonPath/...`（空 POST 取 JSON 完整目录，漫画库用）。
- `ImportScreens.importUrl`：完整 URL 命中 store 里某个源的 base 时，用该源 `detail/toc` 导入并归属该源。
- 实际验证：3 个源搜索/详情/目录/首章图片通过 Node 测试；App 中三部漫画已加入漫画书架（藏书 6 本）：《葬送的芙莉莲》来自 kukuc 源（131 话）、《碧蓝之海》（152 话）和《别当欧尼酱了！》（137 话）来自漫画库；《别当欧尼酱了！》第 01 话在 App 阅读器正常显示图片。
- 注：包子主站（cn.bzmanga.com）当前章节正文页只返回 1 张占位图，已确认这 3 本书不使用主站源；新增可用源正是为此。

## 2026-12-28 章节顺序修复（v1.3）
- 升 `versionCode=4` / `versionName=1.3`，APK 1,135,284 B。`AppUtils.sortChapters` 之前用标题/URL数字排序，会把「番外1」「特别篇3」「1-3卷附贈」按数字塞进主线；导入链接后还漏排序。
- 对照手机上的哔哩哔哩漫画（另开后台屏，包名 `com.bilibili.comic`）：章节按源站原始发布顺序排列，正常章节和番外/特别篇按实际发布位置混排（《碧蓝之海》「番外篇 普通的酒会」在 012、013 之间，「番外篇 测谎仪」在 047、048 之间），不是按标题数字，也不是把番外统一挪到末尾。
- 实现：
  - `Sources.toc` 新增 `ord`：kukuc/备用的 `page_direct` 在 URL 改写前取 `chapter_slot`；`tocPost`（漫画库）用 API 数组原顺序。
  - `Bzmanga.toc` 同样为内置包子漫画章节写 `ord`（取 `chapter_slot`）。
  - `AppUtils.sortChapters` 优先按 `ord` 升序；没有 `ord` 的老源回退旧数字逻辑（v1.4 改为顺序修复，见下）。`AppUtils.urlOrder` 统一解析 URL 顺序号。
  - `ImportScreens.importUrl` 两个分支都先 `sortChapters` 再显示；`AppShell.resetChapterOrderCache` 用 `.chapter-order-1` 标记清一次旧书籍详情缓存（不动书架/离线）。
- 验证：v1.3 安装后漫画库《碧蓝之海》顺序 001…012→番外2→013…；《葬送的芙莉莲》第1话起顺序正确，「1-3卷附贈」在源站第 33 个位置；App 重启后菜单打开书籍会重新拉取带 `ord` 的目录。

## 2026-12-28 参考最早源码完善兜底 + 优化（v1.4）
- 升 `versionCode=5` / `versionName=1.4`，APK 1,135,285 B。查阅 GitHub `CQY118851/manhua-reader` 的最早源码：`Novels.order()` / AI操作说明「章节排序修正（v3，重要）」是不做全局章号排序、只做顺序修复（去重保留原顺序；整体倒序反转；头部最新倒序块移到末尾；章号不足时完全保留原顺序）。
- `AppUtils.sortChapters`：有 `ord` 的源继续按 `ord` 排（备用源/包子 `chapter_slot`，漫画库 API 顺序）；没 `ord` 的源改走新增 `repairChapterOrder`（同上述 v3 顺序修复），不再按章号全局重排。`repairChapterOrder` 复用预编译的 `chapterNum`。
- 优化：`URL_ORDER_PATTERN`/`NAME_NUMBER_PATTERN` 与 `Novels.chapterNo` 的正则预编译；`Sources.toc` 的 `tocUrlFrom` 正则提到循环外；`.chapter-order-2` 迁移只删缺 `ord` 的详情缓存，保留已有顺序号的缓存；`ImportScreens.importUrl` 两个分支导入后即 `saveBook`（排序后的目录写入缓存，书架点开秒开）。
- 验证：备用源《葬送的芙莉莲》、漫画库《碧蓝之海》、内置包子源《异世界叔叔》三类源目录顺序正常；哔哩哔哩漫画对照一致。

## 2026-12-28 多图源章节顺序交叉验证 + 图床修复（v1.5）
- 升 `versionCode=6` / `versionName=1.5`，APK 1,135,284 B。
- 章节顺序交叉验证：漫画库与备用源《碧蓝之海》共同 112 个主章节顺序一致，20 个共同番外的锚点位置全部一致；《别当欧尼酱了》备用源仅 19 条、共同主章节顺序一致；《葬送的芙莉莲》只有备用源完整 131 章，按 `chapter_slot` 顺序；内置包子《异世界叔叔》读取正常。故不再需要按其他源重排，保留 v1.4 规则。
- 图片线路：`s1/s2.bzcdn.net|baozicdn.com/scomic/` 当前网络 TCP 超时；改用 `as.baozimh.com` 线路。新增 `AppUtils.fixImageUrl`，在 `Sources.content`、`Bzmanga.content` 生成 URL 时改写，`ImageLoader.download` 与 `AppUtils.fetchBytes` 兜底改写；已有源立即生效。实测《葬送的芙莉莲》第1话可加载。
- 原图/去广告可行性调查：《碧蓝之海》第001话漫画库 56 张（宽度 450–900 不等，部分带 ACloudMerge.com 第三方水印），备用源 50 张（850×1208 统一，只有官方 bilibili 水印）；备用源《葬送的芙莉莲》第1话前两页是包子漫画推广页和汉化组公告页。结论：现有源均无无水印原图，页数/翻译/分辨率不同，暂不能可靠交叉推算原始无广告图；下一步若做，应以多源章节映射对齐 + 选更干净源 + 剔除广告/公告页为主。

## 2026-12-28 新增图源（v1.6）
- 升 `versionCode=7` / `versionName=1.6`，APK 1,139,380 B（md5 `7e528d7e3a7b89c5ee0d569d52e5a723`）。`.builtin-sources-4` 迁移导入新内置源，旧用户源保留。
- `assets/builtin-sources.json` 从 3 个源增至 5 个：新增「花火漫画」（`web.hanabimanga.com`）与「动漫啦」（`www.dongman.la`）。
  - 花火漫画：`Sources.kt` 增加 `mode=hanabi` 专用分支——搜索走站内 Supabase RPC `search_comics_pgroonga`；详情解析 SSR 页面的 h1/og 信息；目录解析内嵌数据中 `category=normal` 章节，按 `idx` 写 `ord`；正文用 `/api/reader/comic/{id}/chapter-{idx}?from=..&limit=15` 分批拉取全部页。限制：只收普通章节组（《碧蓝之海》从第11回开始）；匿名访问每日 10 章额度，超出 HTTP 429 `ANON_QUOTA_EXCEEDED`。
  - 动漫啦：纯 CSS 规则源，`tocUrlFrom/tocUrlTo` 把章节改成 `/manhua/chapter/{cid}/{ep}/all.html`，`contentList=img.reader-img` 一次读取整话；当前在这三部里只有《葬送的芙莉莲》（22 章）。
- 验证：App 搜索出现两新源；花火《葬送的芙莉莲》145 章（第01话起），动漫啦 22 章；两者第1话均能加载图片。再次对比：花火 39 页/836×1200 WebP、动漫啦 40 页/850×1200，均含汉化组公告页，与旧源同源，仍无更干净原图；花火《碧蓝之海》《别当欧尼酱了！》正文采样因匿名额度耗尽后 429 未完成。

## 2026-12-29 本地视觉模型内嵌 + 多源净版（v1.8）
- 版本：`versionCode=11` / `versionName=1.8`，APK 1,812,994,236 B（md5 `55bd6b22d8237adad88491b0cae1d323`）。仅 arm64；非 debuggable；旧 v1.6 APK 备份 `out/manhua-v1.6-code7.apk`。
- 内嵌模型：`LocalVision.kt` 启动 APK `lib/arm64-v8a` 中的 `libllama_mtmd_cli.so`，模型权重以 `libmcpm_v47_1b_q4km.so`、`libmcpm_v47_mmproj_f16.so` 形式打包。`extractNativeLibs=true` 让系统安装时解压权重；文件本身不是 ELF。设置 →「本地视觉模型（实验）」可运行内置样张；实测误读 bilibili、单张 360px 约 85 秒，暂不用于自动换源决策。
- 速度：Q4 单实例 6 线程约 64–78 秒；Q8_0 单实例 69 秒（未更快）；2 实例各 3 线程 108 秒做 2 张、2 实例各 4 线程 222 秒（争抢/内存压力）；35B-A3B 约需 14.4 GiB，本机 11.5 GB 内存跑不了。
- 多源净版（`MultiSourceClean.kt`）：
  - 阅读器底栏新增「多源」；在线只能低强度，离线缓存后可选中/高强度。强度分别限制最多 3/4/5 源、16/28/40px 像素特征；对当前源与备源全页 pHash 做 DP 对齐，按页多数决（≥3 源）；2 源时不自动切源。候补源覆盖全部自定义源，按用户源顺序取前 N 个已找到的。
  - 结果把每页选中图的 URL 与其来源 Referer 写入 `cleanImageRefs`；`ImageAdapter`/`ComicPagerScreen` 用 `a.imageRef(url)` 取对应 Referer，`OpenLogic.openChapter` 清除。来源搜索匹配标题（简繁近似）和章节名（简化、数字前导零归一）。
  - 实测《碧蓝之海》第001话（当前漫画库 56 页，首屏带 ACloudMerge）：在线低强度替换 48/56 页、缓存后中强度 49/56、高强度 43/56；首屏水印消失，保留官方 bilibili。《葬送的芙莉莲》第2话低强度 0/21（保留当前源）。
  - 限制：共有的公告/推广页不会删；本地视觉模型未参与自动选页；缓存后“时间”是手动再点，未做后台定时；当前 debug/非 debug 模型与未收录备用源策略见说明文件。

## 2026-12-29 NPU/GPU 探测 + 一键净版（v1.9）
- 版本：`versionCode=12` / `versionName=1.9`，APK 1,812,994,236 B（md5 `4cb696b7222af974dff6a696e5813a58`），含 MiniCPM-V 1B + llama.cpp；非 debuggable、仅 arm64。
- 硬件：SM8650（骁龙 8 Gen 3），Adreno 750，Hexagon NPU；系统有 GLES 3.2、OpenCL、Vulkan。模型运行时 `libllama_mtmd_cli.so`（1.2.0）实测 `--list-devices` 为 `Available devices: (none)`、`--device Vulkan0` 为 invalid device，且无 `libggml-vulkan/opencl/hexagon` 与 QNN 库，因此 GPU/NPU 当前不可用于这个 GGUF；GPU 需重编带 Vulkan/OpenCL 的 llama.cpp 并重打包，NPU 需 QNN SDK 与模型转换。
- 加速取舍：当前可用最快为 Q4_K_M + CPU 批量 2 实例 × 3 线程；Q8_0 单实例 69s（Q4 64s），35B-A3B 内存不够。
- 一键净版：阅读器「多源」单击直接开始（默认强度从 `conf.msStrength` 读取，默认“低强度 · 最快”）；未缓存强制低强度；不自动定时。设置页新增“多源净版默认强度”，只保存设置；长按「多源」仍可临时选强度。dev 1.9 实测单击后直接进入对齐指示页并产出“001（净版）”，水印消失；设置选择框三项正常。

## 2026-12-29 离线缓存页重构 + 本地模型接入（v1.10）
- 版本：`versionCode=13` / `versionName=1.10`，APK 1,812,994,237 B（md5 `1d306af1b5719127414040a42c41aa23`）；仍只 arm64。
- `DownloadScreen` 重写：顶部 `activeBox` 只在 `downJobs` 有 running/failed 时显示「有 N 个任务正在进行」并可点选展开；下方两按钮「多源对齐+本地大模型」「同时下载 N」；底部 `cachedBox` 是 `OfflineLibrary.scan` 的结果（封面取本地第一页、书名、已缓存话数、大小、点击进详情）。每 700ms 只刷新活动区；活动数变化时后台重扫缓存区；`cachedBooks` 交接选择器。
- `OfflineLibrary` 扫描 `files/data/offline/<bookHash>/<chapterHash>`，读 meta、书 JSON、书书架回退；没有目录的旧缓存允许用书架书名/链接 + 离线 meta 合成章节上下文，走 `forceCached` 保持高强度与本地页，不因合成 chUrl 被降级。
- 本地模型接入：`MultiSourceClean` 的两源歧义页全部交模型；若没有歧义页，取第一个对齐组≥3 的页面做一次抽查。`reviewWithModel` 生成左 A/右 B 的合成 JPEG，`LocalVision.run` 以 2 个并发×3 线程复核；解析最后明确答案。实测《脑洞学生会》第188话进度页显示「正在本地模型复核 1 页…」、进程 `libllama_mtmd_cli.so` 存在，耗时 258.8 秒、模型答 B；原始输出在 think 后解释里出现多个 A/B，解析改为最后答案后通过样例校验。
- 已知：模型单页约 4 分钟；本页只聚合漫画离线；小说离线仍按小说详情页管理；`同时下载数量`只改漫画的 `downPool`，小说下载固定 4 线程。

## 2026-12-29 固定强度/可调核心/全选/对齐记录（v1.13）
- 版本：`versionCode=16` / `versionName=1.13`，APK 1,813,010,621 B（md5 `5bd854e53f7e004b6f47b208e1f92926`）。
- 去除「多源净版默认强度」设置行与「多源」长按强度选择；缓存对齐固定 HIGH，在线自动 LOW。模型参数固定，仅暴露 CPU 核心数：`LocalVision.configuredCores` 取 `Runtime.availableProcessors()`，默认 `min(6, n)`，`chooseCores` 的选项 1..n（不写死 8）。模型测试用所选线程；`reviewPlan` 单任务 1×N，多任务偶数≥4 用 2×(N/2)，否则 1×N。实机设 2 后子进程参数 `-t 2`，恢复 6。
- `CleanStore`：`files/data/clean/<bookHash>/<chapterKey>.json` 保存 images/refs/summary/ts；`MultiSourceClean.start`/`startBatch` 成功后在后台落盘；`directStart`、缓存选择器单章、`startBatch` 打开时优先读记录，不再重复查源/跑模型。
- `OpenLogic.openChapter`：本地缓存分支有记录 → 直接显示“（净版）”；无记录且 `autoAlign` 为开 → `autoSource` 走 `autoStartCached` 自动对齐；否则显示离线原图。`autoAlign` 默认关，设置行「默认启动多源对齐」切换。
- 全选：书籍选择器首项「全选全部」、章节选择器首项「全选本书」；`startBatch(pairs)` 过滤已有记录，串行调用 `prepareCached` + `compute`（useModel=true），每章写记录，进度页显示第 x/y 章，结束弹成功/跳过/失败统计。dev 1.13 上《碧蓝之海》5 章批量成功通过（无模型时仅验证流程，记录已移出）。
- 其余：`OfflineLibrary` 书本/章节、图源选择器；`DownloadScreen` 在 v1.13 仍为“多源对齐+本地大模型”合并入口，v1.14 拆为两个独立按钮。

## 2026-12-29 多源对齐 / 本地大模型三按钮拆分（v1.14）
- 版本：`versionCode=17` / `versionName=1.14`，APK 1,813,010,623 B（md5 `e81f56f9d43f8f486129f990995604f8`）。
- `DownloadScreen` 三个按钮：`多源对齐` → `openCachedPicker`，`本地大模型` → `openModelPicker`，`同时下载 N` → `pickConcurrency`；三个按钮等宽一行。
- 对齐路径：`compute(useModel=false)` 仍生成 `review` 候选数组（两源歧义页，或一致性足够时抽一页）；`start`/`startBatch` 保存 `CleanStore.saveAligned(...,review)`；`modelReviewed=false`。`OpenLogic` 有记录显示对齐结果；无记录且 `autoAlign` 开则 `autoStartCached` 自动对齐；无记录且关时显示离线原图。阅读器 `directStart` 对齐并保存（仅缓存章节）；缓存页面已对齐选择器显示记录。
- 模型路径：`openModelPicker` 只列已对齐且未复核的章节；`startModelChapter`/`startModelBatch` 调 `applyModelToRecord`，直接读记录里的 `review` A/B 候选，不再查源/对齐；用 `reviewPlan` 与 CPU 核心数；成功后 `CleanStore.saveModelReviewed` 写 `modelReviewed=true/modelSummary` 并更新 images/refs，已复核跳过。
- 全选：多源对齐选择器和模型选择器都提供 `全选全部` 与 `全选本书`；各自过滤已完成阶段。
- 实测：多源对齐《脑洞学生会》第188话：5 源、替换 11/12 页、`no ambiguous pages; sample candidate page=0`，无 llama 进程；本地大模型全选该记录：成功 1 章，llama 子进程 `-t 6`，结束后保存已复核记录。测试后配置 `visionCores=6`、`autoAlign=false`；《脑洞学生会》第188话保留为“已对齐且已复核”。
- 旧版 `start(...,useModel=true)` 合并代码路径保留但新界面不再调用；模型参数、提示词和解析逻辑不变。

## 2026-12-29 多源对齐多线程化（v1.15）
- 版本：`versionCode=18` / `versionName=1.15`，APK 1,813,010,620 B（md5 `83d9631c74c0bc5417f30cebb371bc9d`）。
- `LocalVision` 的 `visionCores` 设置改为“CPU 核心数（对齐/模型）”，对齐与模型共用；设置行元数据同步，默认 `min(6, availableProcessors)`，选项 1..实际核数。
- `findAlternates`（搜源）和 `loadAllSignatures`（图片解码 + pHash 签名）的线程池从固定 4 改为 `configuredCores`。
- `compute` 中：逐源 pHash 序列对齐 `align(curSig, sigs[pi], hashTh)` 用 `alignPool` 并发执行；逐页 group 构建 + `pickMedoid` 作为 `PageChoice` 任务并发执行，再按页面顺序汇合以保证样本页/歧义页/替换计数与原算法一致。`clean` 进度提示会显示线程数。
- 实测《脑洞学生会》第104话：`align plan cores=6 sources=4 pages=13 ms search=3549 sig=4692 map=3 page=33`；5 源、替换 3/13 页。当前 `visionCores=6`、`autoAlign=false`。
- 全选批量的章节循环仍串行，章内阶段多线程。

## 2026-12-29 新源/章节解密/并发批量/目录缓存（v1.16）
- 版本：`versionCode=19` / `versionName=1.16`，APK 1,813,027,004 B（md5 `c158658236656fe97de5321fe0553f8a`）。
- 内置源 `assets/builtin-sources.json` 增为 8 条（包子www/tw、漫画库、花火、动漫啦、G社漫画、包子漫画（baozimh）、动漫嗨）；迁移标记 `.builtin-sources-5`。
- `Sources.kt` 新增 `mode: "gmh"`：`gmhSearch/gmhDetail/gmhToc/gmhContent`，通过详情 HTML 的 `data-mid` 和 `v2.apikk.top` API；`decodeGmhImages` 实现 `J7r…nQ` 章节图混淆串解码，并按 `line` 选择 c-nd2/c-nd3 图床。动漫嗨走普通规则源。
- `findAlternates` 分两阶段：阶段一只解析章节 URL，搜源/目录按 `nm|bookUrl|title` 缓存 30 分钟；阶段二只对 `maxAlt+2` 个候选拉内容。`prewarmTocs` 在批量前预热当前书所有源目录。
- `startBatch` 按书分组；同书章节并发 worker=`min(3, configuredCores)`，每章内部继续用 configuredCores 多线程；`compute` 新增 `curImages` 参数，批量传入每章自己的离线图片，避免全局 currentImages 竞争；`BatchItem` 持有 `PreparedCached+images`。进度显示同时章节数/线程数/完成数；结束后统一弹统计。
- 自测（临时 `SourceSelfTest` 已删除）：搜索 G社 18、baozimh 18、动漫嗨 12 条；动漫嗨 673 话、17 图；同书 3 章并发（异世界叔叔）workers=3 cores=6，26 秒 3/3 完成；G社/baozimh 内容均读取成功，G社进入最终 4 备源多数决，baozimh 因 `MAX_ALT_HIGH=4` 未进入最终多数决；clean 记录 68→71。当前 visionCores=6、autoAlign=false。

## 2026-12-29 缓存覆盖、16线程对齐与更高批量并发（v1.18）
- 版本：`versionCode=21` / `versionName=1.18`，APK 1,813,027,007 B（md5 `c4c563bda4b58be578a1c952a74bafd1`）。
- `CleanStore.saveAligned`/`saveModelReviewed` 在写记录前调用 `applyToCache`：按原离线章节目录枚举页面文件，逐页用最终结果覆盖文件；优先用 imgcache/<bookHash>/md5.bin 中的已缓存图片，缺失才用 `AppUtils.fetchBytes(url,ref,6000,12000)` 下载。覆盖成功后 `images[i]` 改成 `file://` 本地路径；页面数不匹配时跳过并记 `clean-cache.log`。`saveModelReviewed` 复用同一覆盖流程。
- 模型候选保护：`applyToCache(..., preserveReview=true)` 对会被覆盖且候选 A 指向该页的页面，把原图复制到 `files/data/clean-originals/<bookHash>/<chKey>/<页>.jpg` 并把候选 `aUrl` 改为该备份；模型完成后 `clearReviewAndBackups` 删除备份并清空 review。写缓存优先复用 scan 时已下载的图片缓存。
- 旧记录迁移：`migrateExistingCachesAsync` 在 `.clean-cache-v1` 不存在时执行，8 条记录并行；实测 87 条、2953 张最终页全部转本地、剩余 remote=0，`migrate done records=87 pages=31 fail=0`（第二轮已大部分完成），6 张未复核候选原图备份保留。迁移期间模型入口检查 `migrationInProgress()` 提示稍候。
- 线程设置：新增 `alignThreads`（每章对齐线程数，默认 16，1..32）独立于模型 `visionCores`；搜索、签名、序列对齐、逐页筛选全部使用 alignThreads。批量章节 worker 改用 `alignBatchWorkers`（默认 8、上限 16）。全局签名加载 Semaphore(64) 限合并并发，避免 8×16 同时解码爆内存。设置行分拆为“本地模型 CPU 核心数”“每章对齐线程数”“批量并行章节数”。
- 测试：缓存迁移与本地落盘验证通过；锁屏后台的 8章×16线程压力自测因 Activity 被冻结、`isUiTop` 前台检查失败提前结束，未得到测速，正式使用需在前台。

## 2026-12-29 下载页统一清理与小说下载对齐（v1.19）
- 版本：`versionCode=22` / `versionName=1.19`，APK 1,813,027,005 B（md5 `8592646439471167c735eb0f06bdc582`）；v1.18 备份 `out/manhua-v1.18-code21.apk`。
- 新增 `SwipeDeleteRow.kt`（可左滑行容器）：内容卡片盖住右侧 78dp 红色“删除”按钮；横向拖动超过 touchSlop 才拦截，按拖距吸附到 0 或 -deleteWidth；展开后点内容区关闭，点“删除”直接回调；同一时刻只保留一个展开行（WeakReference）。内容卡片用 `translationX` 滑动，纵向滚动交给外层 ScrollView。
- `DownloadScreen` 增加 `CachedNovel` 扫描：`offline-novel/<hash>` 按 `.txt`（排除 failed.txt、长度>20）统计章数和体积，名称/封面取 `novelShelf()` 按 `Store.bookHash(url)` 映射，未收藏显示“未收藏的小说”；与 `OfflineLibrary.scan` 漫画列表一起显示，空态只在两者都为空时出现。背景扫描线程同时填充两个列表；删除时先从内存列表移除并重绘，再后台删除文件和记录，最后重扫一次。
- 删除链：漫画 `deleteComic` 删除 offline/<hash>、imgcache/<hash>、`CleanStore.deleteBook(hash 与 URL hash)`，并清 `ImageLoader` 内存缓存；小说 `deleteNovel` 删除 offline-novel/<hash>。`CleanStore.deleteBook/deleteAll` 删除 clean/<hash>、clean-originals/<hash>（deleteAll 时两棵目录整体删除，保留 `.clean-cache-v1` 迁移标记）。
- 小说下载对齐：`ShelfScreen.showNovel` 顶栏增加“漫画”回到漫画书架，按钮改“链接”，下载按钮直接 `showDownloads()`；菜单新增“清理离线内容”、“下载与缓存”；`DownloadScreen.refreshActive` 增加 `a.novelDlRunning` 任务卡（标题计数、进度、失败数、停止）；`countRunning` 把小说任务算入，结束后触发缓存重扫。
- `DownloadLogic.startNovelDownload`：线程数取 `downloadConcurrency(a)`（1..32）；使用 `AtomicInteger` 计入本任务 done/failed 并在处于当前 `novelDlGeneration` 时写回 `a.novelDlDone/novelDlFailed`；停止后再启动会递增代数，旧线程退出且不会改新任务状态；结束时区分 stopped 与完成 toast。
- 测试：用临时合成缓存验证漫画、小说左滑单删及 clean/clean-originals/imgcache 清理；小说书架进入缓存页并返回正常；自测下载 12 章成功 10 章、失败 2 章写入 failed.txt；调试钩子、临时目录和调试标记已清理；用户原有 87 条 clean 记录、4 本小说、3 本漫画离线数据未变。后台虚拟屏进程在测试中途被回收，活动进度卡未完成视觉复核。

## 2026-12-29 模型去广告 + 多源合成 + Real-ESRGAN（v1.20）
- 版本：`versionCode=23` / `versionName=1.20`，APK 1,817,352,539 B（md5 `565ad77fb77e39d6a2f36a5924cc69d5`）；v1.19 备份 `out/manhua-v1.19-code22.apk`。
- 入口：缓存页不再有独立“去广告”按钮；“本地大模型”按钮 → `openAdCleanPicker`（已缓存漫画章节），按钮下有一行说明；阅读器底栏“多源 | 去广告 | 下一章”。两处确认框都说明多源对齐、模型比较、融合、Real-ESRGAN、前台/插电和“所有源同位置都有广告则无法恢复”。
- 去广告计算（`MultiSourceClean.compute(..., adMode=true)`）：
  - 固定 HIGH / 全部可用源；`maxAlt = orderedSourceNames(a).size`；对齐后若页数相同且多数映射在对角线，对未匹配页做页序兜底。
  - 每页候选按画面聚类（`sameAdPage` = 宽高比差 ≤1.5% 且差异 <1.5），每簇取分辨率最高一版；`adCandidateReps` 去重后，当前版（源 0 或同画面簇） vs 其余簇中像素面积最大者，只调用一次 `reviewCandidateWithModel`（提示词 `VLM_AD_PROMPT`）。
  - 选中源写入 `chosen[page]`；结果构造 images 时仍回退当前源；`PageFusion.synthesize` 以选中版为基准融合其他源，成功则 `images[page]` 换成 clean-pages 本地路径；`review` 留空，`saveModelReviewed` 并写 `modelReviewed=true`。
  - 离线：`saveModelReviewed → applyToCache` 把 images 写回 `data/offline/<bookHash>/<chKey>/<页>.jpg`，再 `cleanupSynthIfSafe` 删除 clean-pages；在线章节保留 clean-pages，`OpenLogic.openChapter` 也读 `CleanStore` 记录。
- 模型运行时修复：`LocalVision.run` 的 llama-mtmd-cli 参数增加 `--jinja`。根目录 MiniCPM-V 4.7 1B GGUF 的模板已关闭思考；llama.cpp 内置模板会强制思考并把答案挤出 256 token。修复后 1B 对广告对比图稳定返回 `B`（图像编码约 2.5 分钟/张）。`TEST_IMAGE_TOKENS=256`。
- 画质模型：`assets/realesrgan_x4v3.tflite` 来自 Qualcomm AI Hub `Real-ESRGAN-General-x4v3` w8a8（1,308,440 B）；输入 `[1,128,128,3] UINT8`（scale 0.003921569），输出 `[1,512,512,3] UINT8`（scale 0.0049721394、zp 25）。`ImageSr.enhance` 分块 128、输出最多 2×/2200、源 >1500 跳过；单块 704ms/8 线程。依赖 `libtensorflowlite_jni.so` 与 `libs/tensorflow-lite-2.16.1.jar`、`tensorflow-lite-api-2.16.1.jar`；build.sh 自动把 `libs/*.jar` 加入编译和 d8。设置 → 本地模型画质增强可开关（`srEnhance`，默认 true）。
- 验证：v1.20 安装后 versionName/versionCode、非 debuggable、native 库与 APK assets 均核对通过，App 进程可启动；模型单页 `out=B` 已实测。完整“选版→融合→超分→写回”端到端未跑完（后台虚拟屏被冻结/锁屏），融合与超分失败均有回退。
