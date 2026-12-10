# 漫画阅读器 · AI 操作说明

给 AI 助手看的完整操作手册。读完就能代替用户完成图源管理、搜索、下载、清理等全部操作。

## 一、这是什么

- 独立原生 Android 漫画阅读器（纯原生 UI，无 WebView、不依赖任何外部服务）。
- 包名 `com.dsh.manhua`，启动图标「漫画」。
- **没有 HTTP/API 服务**：所有操作通过 adb 屏幕操作完成。
- 数据全部在应用私有目录，卸载即清空。

## 二、AI 怎么操作

前提：无线调试开启，可用 `adb shell`（本机自建 ADB 通道可用）。应用不是 debuggable，**无法** `run-as` 直接读写私有数据。

### 看当前界面
```sh
adb shell uiautomator dump /sdcard/ui.xml && adb shell cat /sdcard/ui.xml
```
或截图 `adb shell screencap -p /sdcard/s.png`。

### 点击 / 输入
```sh
adb shell input tap X Y
adb shell input text "keyword"     # 仅 ASCII；中文用无障碍输入
adb shell input swipe X1 Y1 X2 Y2 200
```

### 启动
```sh
adb shell am start -n com.dsh.manhua/.MainActivity
```

## 三、界面结构

### 书架（启动页，网格卡片）
- 顶部：「书架」标题 + 「清离线」（按书名删除离线内容）+ 「设置」
- 搜索行：输入框 + 「全部源」按钮（切换搜索源）+ 「搜索」按钮
- 内容：2 列网格卡片（封面 3:4 + 书名 + 作者或「读到 第N话 · 时间」）
- 平板自动 4-5 列
- 点卡片 → 详情页

### 详情页
- 顶部：‹ 返回 + 书名
- 头部：封面 118dp + 书名 / 作者 / 标签 / 共 N 章
- 按钮：「开始阅读」（有进度则「继续阅读」）｜「加入书架 / 移出书架」｜「⬇ 离线」
- 章节区：右上「跳到第几话」+「跳转」，上千章可直接定位
- 章节列表：升序；当前章蓝色高亮；已离线章节带 ✓ 标记
- 简介点一下展开 / 收起

### 阅读页
- 顶部：‹ 返回 + 章节名（离线章节显示「（离线）」）+ 上一章 / 下一章
- 底部：上一章 ｜ 当前章/总章数 ｜ 下一章
- 正文：连续滚动图片，边滚边加载，离线章节读本地文件
- 返回键回到详情页（不是书架）

### 设置
- 外观 · 白天 / 夜间 / 跟随系统（切换后立即生效，跟随系统会响应系统夜间模式）
- 图源管理 · N 个（↑↓ 排序、「+ 添加图源」填网址、「导入 JSON」读 legado 文件、删）
- 图片缓存 · N 张 / X MB（可按书清）
- 离线内容 · N 章 / X MB（按书名清）
- 使用帮助 / 关于

## 四、图源的 JSON 格式

内置包子漫画源不可删。自定义源是 JSON，字段（也兼容 legado 命名）：

```json
{
  "name": "源名",
  "base": "https://站点",
  "searchUrl": "https://站点/search?q={key}",
  "list": ".comic-item",
  "nameSel": "h3, .title",
  "authorSel": ".author",
  "coverSel": "img",
  "linkSel": "a@href",
  "bookName": "h1",
  "detailAuthor": ".author",
  "detailCover": "img",
  "intro": ".intro",
  "tocList": ".chapter-list a",
  "tocName": "a",
  "tocUrl": "a@href",
  "contentList": "img",
  "contentImg": "src",
  "ua": "Mozilla/5.0 ...",
  "ref": "https://站点/"
}
```

- 选择器格式：CSS 选择器；`@属性` 取属性（如 `a@href`、`img@data-src`）。
- 只加网址时应用会按通用规则生成，可能需要在网页里微调。
- 批量导入：把 legado 书源 JSON 数组存成文件，应用里「导入 JSON」，或把文件放 `/sdcard/` 后在设置里导入。

## 五、数据位置与清理

- 应用私有目录 `/data/data/com.dsh.manhua/files/`（非 debuggable，AI 不能直接写）
- 子目录：`data/books/`（详情缓存）、`data/imgcache/`（图片缓存）、`data/offline/`（离线章节）
- 清理入口：设置 → 图片缓存 / 离线内容；书架「清离线」；均列表显示书名可单选

## 六、章节排序规则

1. 优先取 URL 里的 `chapter_slot` / `chapterid` / `chapter_id` / `id` 数字，升序。
2. 其次取章节名里的第一个数字，升序。
3. 两者可取的比例不足 80% 时保持原顺序。

## 七、常见操作配方

**打开详情秒开**：有本地缓存的漫画会立即显示，网络结果在后台更新缓存。

**加一本到书架**：书架搜书名 → 点卡片 → 详情页点「加入书架」。
**离线下载某几章**：详情页点「⬇ 离线」→ 多选章节 → 「下载所选」或「全选下载」（后台下载，可继续操作）。
**换搜索源**：书架点「全部源」→ 选单源或「全部图源」。
**调源顺序**：设置 → 图源管理 → 每行 ↑↓。
**导入 legado 源**：设置 → 图源管理 → 「导入 JSON」→ 选文件。
**看帮助**：设置 → 使用帮助（就是本文件）。

### 更新检查
- **启动自动检查**：打开 App 时后台静默比对书架每本书的章节数，不阻塞界面
- **手动刷新**：书架右上「刷新」按钮，检查完弹提示「检查完成：N 本有新章节」
- **新章提示**：有新章节的书，卡片上显示红色「+N 新章」；点进详情章节列表能看到最新进度
- 检查结果写回书架（chapterCount / unread / checkedTs），关掉 App 也不丢

### 下载管理
- 书架顶栏「下载」或 设置 →「下载管理」进入：每个任务一张卡片，显示书名、完成进度条、「3 / 10 章」、状态（下载中/已完成/失败）
- 下载中可点「取消」：已下完的章节保留，未完成的中断
- 顶部「同时 N」可改并发数；也可在 设置 →「同时下载数」改，范围 1-32，数字越大越快越耗流量
- 「全选下载」会先弹确认框（章节多时提示流量），避免误触整本下载
- 下载任务只在本次运行内显示（App 重启后清空），已下载的章节永久保留在离线目录

### 更新提醒与频率
- 章节数行会显示「共 N 章 · 最近更新 11-30」（抓包子页面上的更新日期）
- 检查历史攒够两次后，会显示更新频率估算：「日更」「约2天1章」「周更」等
- 书架里某本书有新章节时：封面右上角红色贴纸「更新 3」，卡片带「+3 新章」，并且**自动排到书架最前面**
- 排序规则：有更新的书永远在前，其余保持原有顺序

## 八、小说功能（v2 新增）

同一个 App 内置小说阅读器，和漫画共用书架页的顶部「漫画 / 小说」分段。

### 书源（4 个内置）
| 源 | 站点 | 搜索 | 备注 |
|---|---|---|---|
| 书趣阁 | www.xshuquge.info | 支持 | 目录一次取全（可上千章），正文一次到位 |
| 笔趣阁 | www.bqg70.com | 部分时段 | 目录走 `index_N.html` 分页；正文是 `dck.ckm('base64')`，已解码 + 合并分页 |
| 新笔趣阁 | www.xbiqug.cc | 支持 | 正文走 `qs_chapter_content.php` 的 base64 JSON 接口，自动翻页合并 |
| 轻小说文库 | www.wenku8.net | 不支持 | 站内搜索被 Cloudflare 挡，只能用「导入链接」粘书页网址 |

### 搜索
- 小说书架搜索框输入书名 → 「搜索」；左侧按钮切源（全部源 / 单源）。
- **全部源**：并发请求全部书源，谁先返回先显示，最后合并，最长等 22 秒。

### 详情页
- 封面 / 书名 / 作者 / `源 · 共 N 章` / 简介 / 「上次读到第 X 章」
- 按钮：开始阅读（有进度则继续阅读）｜加入书架 / 移出书架｜全部章节
- 最近章节：末尾 12 章直点

### 阅读页
- 连续滚动正文，顶部显示章节名，底部：上一章 / A- / A+ / 下一章
- 字号可调，保存在 `conf.novelFont`
- 进度自动写入 `data/novel-progress.json`，回详情页显示「上次读到第 X 章」，按钮变「继续阅读」

### 章节排序（重要）
- 所有源统一走 `Novels.order()`：按 URL 去重 → 解析「第X章」的中文或阿拉伯数字 → 升序
- 无编号章节（楔子/序章/感言/番外）保留在其原位置之后，不会被甩到末尾
- 专门解决了书趣阁目录「先 12 条最新章节倒序、再第一章正序」造成的错乱

### 导入链接
- 小说书架右上「导入链接」，粘贴书籍页网址，按域名判断源：
  - `wenku8.net/book/NNN.htm` → 轻小说文库
  - `bqg70.com/book/NNN/` → 笔趣阁
  - `xbiqug.cc/book/NNN/` → 新笔趣阁
  - `xshuquge.info/book/NNN/` → 书趣阁

### 小说数据
- 小说书架：`data/novels.json`
- 阅读进度：`data/novel-progress.json`
- 当前模式（漫画/小说）：`conf.shelfMode`

## 九、平板横屏双页（v3）

- 判定：屏幕横屏且宽度 ≥ 600dp（平板/手机横屏都满足）
- **小说**：正文按长度二分，左右两栏并排，整体一起滚动
- **漫画**：一次一屏显示左右两张，`FIT_CENTER` 完整显示不裁切
  - 滑动（左右拖 >45dp）或点击屏幕左/右半边翻页
  - 底部中间显示「当前页 / 总页数」
- 转屏即时重绘：`onConfigurationChanged` 调 `pageRerender`，不用回书架
- 竖屏仍为连续滚动列表，行为不变

## 十、正文末尾翻章按钮

- 小说阅读页：正文结束后跟一组「上一章 / 下一章」，首页/末章置灰
- 漫画阅读页：列表底部 footer 同样一组（横屏翻页模式下用底部固定栏）

## 十一、章节排序修正（v3，重要）

- 旧实现按章号全局排序，对《诡秘之主》这种**分部重新编号**的书会把每部第 N 章聚在一起
- 新实现只做「顺序修复」，不做全局排序：
  1. 按 URL 去重，保持原顺序
  2. 整体倒序（递减占比 > 3 倍递增）→ 整体反转
  3. 开头连续递减块（书趣阁「最新 12 章倒序」）→ 反转后移到末尾，并去掉与正文重复的条目
- 阅读进度改为三级定位：章节 URL → 章节名 → 索引，排序变化不再错位

## 十二、离线/缓存通用化（v4）

- 漫画与小说共用同一套入口，互不区分：
  - 书架左上「清离线」：列表同时包含漫画章节与小说，首项「全部离线内容（漫画 + 小说）」
  - 设置页「离线内容 · N 章 / X MB」：漫画 + 小说合计
- **小说离线**：详情页「⬇ 离线」→ 全部 / 只下未下载 / 最近 100 章
  - 存储：`data/offline-novel/<书 hash>/<章 hash>.txt`（首行章节名，空行后正文）
  - 打开章节时优先读本地，缺失才联网
  - 下载串行（单线程，3 次重试），书架顶栏「下载」显示进度，可停止

## 十三、漫画大图查看（v4）

- 竖屏列表点任意图片 → 全屏查看；横屏翻页模式长按进入
- 支持：双指缩放、放大后单指拖动、左右滑动切换上一张/下一张、顶部「原始大小」复位
- 全屏页顶部显示 `当前 / 总数`

## 十四、小说排版（v4）

- 阅读页底部「排版」按钮：
  - 行距：紧凑 1.2 / 标准 1.6 / 宽松 2.0 / 很宽 2.4
  - 左右边距：10 / 18 / 28 / 40 dp
  - 上下边距：6 / 14 / 24 / 36 dp
  - 「恢复默认」一键还原
- 存储：`conf.novelLine`、`conf.novelPadH`、`conf.novelPadV`、`conf.novelFont`
- 双栏（横屏）模式下同样生效

## 十五、全屏沉浸阅读（v5）

- **小说**：点正文任意位置 → 隐藏顶栏/底栏 + 系统状态栏（沉浸式）；再点恢复
- **漫画竖屏**：点图片 → 同样切换；**长按图片** → 大图查看（缩放/滑动切图）
- **漫画横屏翻页**：单击（不滑动）→ 切换栏；左右滑动 → 翻页；长按 → 大图
- 切换页面时自动恢复系统栏（`showPage` 内 `setImmersive(false)`）

## 十六、哔哩轻小说源（v5）

- 源 id `lnv`，站点 `https://www.linovelib.com`
- 书名/作者/封面/简介取 `og:novel:*` meta，正文取 `#TextContent`（旧版为 `#mlfy_main_text`）
- 目录：`/novel/<id>/catalog`，翻页按 `a.next` 或 `catalog?page=N`
- **站内搜索被验证码拦截**，该源只能通过「导入链接」添加（粘贴 `https://www.linovelib.com/novel/1234.html`）

## 十七、其它轻小说源调研结论（v5）

| 站点 | 状态 |
|---|---|
| linovelib 哔哩轻小说 | ✅ 详情/目录/正文可用，搜索需验证 |
| book.sfacg.com SF轻小说 | ❌ 搜索 JS 渲染，无公开 API |
| linovel.net 轻之文库 | ❌ 站内 500 |
| ciyuanji.com 次元姬 | ❌ SPA 渲染，搜索参数加密 |
| 23qb.com 铅笔小说 | ❌ Cloudflare 403 |
| czbooks / novel543 / ttkan | ❌ Cloudflare 403 |
| esjzone.cc | ❌ 连接被拒 |
| qingnovel.com | ❌ Cloudflare 403 |

## 十八、返回键逐级返回（v6）

- `navLevel` 记录当前层级：0=书架、1=详情/设置/搜索/下载、2=阅读页/目录页
- 返回键逻辑：
  - 层级 2 → 回到详情页（小说回小说详情，漫画回漫画详情）
  - 层级 1 → 回到对应书架（小说模式回小说书架）
  - 层级 0 → 退出 App
- `navMode`（comic/novel）保证不会从小说页跳回漫画书架
- 小说目录页（showNovelToc）也登记为层级 2，返回回到书籍详情而不是书架

## 十九、哔哩轻小说解析要点（实测）

- **书籍页 `/novel/<id>.html`**：只有 og:meta（书名/作者/封面/简介），**没有章节列表**
- **目录页 `/novel/<id>/catalog`**：章节全在这里，链接形如 `/novel/<id>/<chid>.html`；卷链接 `vol_*.html` 要过滤掉
- **章节页**：正文在 `#TextContent`（class 同名），内容是 `<p>` 序列；开头有 `div.dag` 广告块和 adsbygoogle `<script>`，必须剥掉
- `htmlToText` 已全局加 `script/style/ins` 剥离，避免脚本 JSON 混进正文
- 注意 `og:novel:read_url` 不是每本都有 → 目录 URL 一律自己拼 `/novel/<id>/catalog`，失败再退回书籍页

## 二十、轻小说文库（wenku8）可用性实测（v7）

- **首页 302，但书籍页 200 可抓**：`https://www.wenku8.net/book/<id>.htm`（24KB，非 CF 验证页）
- **编码是 GBK**：jsoup 需 `response.charset("GBK")`，否则中文乱码；已在 `get()` 里对含 `wenku8` 的 URL 强制 GBK
- **搜索**：`https://www.wenku8.net/modules/article/search.php?searchkey=<GBK 编码关键词>`，结果页有 `/book/<id>.htm` 链接
  - Java 用 `URLEncoder.encode(key, "GBK")` 编码关键词
- **目录页**：书籍页里的 `/novel/<id>/<vol>/index.htm`，章节是 `<n>.htm`
- **正文**：`#content`
- 手机上对应的 App 是 `org.mewx.wenku8`（官方客户端），其收藏列表存在应用私有目录，adb shell（uid 2000）读不到，只能从界面读或让用户手输

## 二十一、哔哩轻小说（linovelib）全库书名索引法

轻小说文库（wenku8）有 Cloudflare/WAF，匿名连续抓取会被 `Access denied`（实测并发 3、间隔 120ms 时成功率仅约 12%），且 `search.php` 用 POST 直接 403。**改用哔哩轻小说做书名检索**：

- 站点：`https://www.linovelib.com/novel/<id>.html`，id 从 1 递增，有效区间约 1–9000（10000 起返回「出现错误」）。
- 页面 `<title>` 形如 `书名_作者作品_文库_哔哩轻小说`，UTF-8，**Node 可直接解码**，不需要 GBK。
- 用 18 并发、每次间隔 40ms 扫 401–9000，约 5.5 分钟拿到 762 本有效书；先扫到 300 本时就能命中「史莱姆」（id=6）。
- 命中结果示例：史莱姆=6、我们不可能成为恋人=2727、败北女角太多了=3095。
- 导入：App「小说书架 → 导入链接」粘贴 `https://www.linovelib.com/novel/<id>.html` → 加入书架 → 「⬇ 离线」。

### 章节解析关键
- 目录页固定为 `/novel/<bid>/catalog`（**不要**依赖 `og:novel:read_url`，部分书缺失会退化成书籍页导致 0 章）。
- 章节链接形如 `/novel/<bid>/<chapter>.html`。
- 连续请求 4 次以上会触发反爬（返回无章节的页面），因此 `tocLnv` 只尝试 `catalog` 和 `read_url` 两次，并在两次之间 sleep 350ms。

### 书架去重坑
- `Novels.info()` 返回的对象**不含 `url`/`sid`**，必须由调用方（`openNovel`）补上，否则所有导入的书 `url` 都是空字符串，`addNovelShelf` 会按 url 去重把它们互相覆盖，书架永远只有一本。

## 二十二、插图（小说配图）—— 2026-12-09 更新

轻小说普遍带扫图插画，之前正文解析直接把 `<img>` 丢掉，等于图全丢。修复要点：

- **懒加载**：源站真实图片在 `data-src`，`src` 是占位 ` /images/sloading.svg`。取值顺序必须是 `data-src` → `src`，并过滤 `sloading` / `.svg`。
- **多图粘连坑**：最初把多张图拼成一行 `［插图］url1［插图］url2…`，解析时整行当成一个 URL，导致全部失效、页面只剩文字。**每张图必须单独一行**。
- **位置**：插图章通常图在前，所以把图片块拼在正文之前返回（`imgs2 + "\n" + out`）。
- **渲染**：正文按 `［插图］` 前缀行切分，交替生成 TextView 与 ImageView（`addNovelBlocks`），平板双栏也走同一函数。
- **离线带图**：下载章节时用 `prefetchNovelImages` 异步预取（2 线程），缓存目录固定 `imgcache/novel_img`，清「图片缓存」时保留该目录。
- **线程安全**：`ImageLoader.bookKey` 是实例字段，4 个下载线程共用会互相覆盖目录；改用新增的 `loadIn(key,…)` / `fetchSyncIn(key,…)` 显式传目录。
- **错误页过滤**：源站对被下架的章节返回「沒有可閱讀的章節 / 审核未通过」，这类文本必须判为空，否则会把错误页存成离线正文。

## 二十三、目录完整性 —— 2026-12-09 更新

- 之前详情页只渲染「最后 12 章」的 TextView，用户看不到完整目录。
- 改为 `ListView` + `BaseAdapter` 虚拟化渲染**全部章节**，标题显示「目录 · 共 N 章」，并用 `novelPosOf` 自动定位到上次阅读位置。
- 搜索时**本地索引必须同步先行**：`doNovelSearch` 里先同步跑 `Novels.search("lnv", key)` 拿到本地命中，再并发跑网络源；否则 4 线程池要先等别人，22 秒 deadline 一到本地结果就丢了。

## 二十四、本轮新增功能（build97，2026-12-09）

- 阅读进度：顶部 `章节名 12/332 · 3%`
- 书签：`Store.toggleBookmark/isBookmarked/bookmarks`，JSON 存 `bookmarks.json`
- 听书：`speakChapter`，系统 TTS，按句切分、单次 ≤3500 字
- 睡眠定时：`sleepTimerDialog`，到点 `moveTaskToBack`
- 检查更新：`checkNovelUpdate`，拉最新目录与本地离线文件比对
- 复制章节链接：ClipboardManager
- 书架排序：`sortShelf`，4 种规则（最近阅读/加入时间/书名/进度）
- 搜索历史：`Store.addSearchHistory/searchHistory/clearSearchHistory`，书架搜索框下方横向 chips
- 数据备份：`backupData`，把书架/进度/书签/配置/图源压成 zip 写到 Download

## 二十五、2026-12-10 大版本：36 项新功能 + 构建提速

### 构建脚本提速（build-apk.mjs）
原脚本用**未压缩 tar** 逐块（3000 字符）base64 传输，一块一次 ADB 连接，一次构建 10–15 分钟且经常传到一半损坏（`tar: Not tar`）。改为：
1. `tar -czf` 打包（体积 −56%）
2. **单次管道**：`cat /sdcard/Download/proj.tgz > /data/local/tmp/proj2.tgz`，再 `run-as com.termux sh -c 'cat /data/local/tmp/proj2.tgz > .../proj.tgz'`
3. Termux 内 `tar xzf` 解包 → `build.sh` → `base64 -w0` 取回

一次完整构建 + 取回 + 安装约 **1 分钟**。脚本固化为 `~/fb.sh`。

### 小说阅读器
- 阅读背景色（跟随主题/护眼米黄/纯黑/纸白），`novelBgColor()/novelFgColor()`
- 亮度调节（窗口级 `screenBrightness`，不动系统设置）
- 本章搜索（列出命中片段）
- 听书连播（`UtteranceProgressListener.onDone` → 自动加载下一章）
- 睡眠定时（`moveTaskToBack`）
- 检查本书更新（拉目录比对，提示补下）
- 复制章节链接
- **横屏真翻页**：`novelPageCapacity()/novelPageText()` 按屏分页，一屏两页，点左/右半屏翻、底部页码、淡入动画；含插图章节退回双栏滚动
- 竖屏左右滑动翻章（`GestureDetector.onFling`）
- 双指缩放调字号（`ScaleGestureDetector`）
- 滚动位置记忆（`sy_<md5>` 存 conf，900ms 防抖）
- 底部细进度条

### 漫画阅读器
- 横屏点侧边翻页（左 1/3 / 右 1/3 / 中间召唤栏）
- **日漫模式**：`comicRtl` 开关，图片左右顺序与翻页方向全部反向
- 双击看大图；长按菜单（看大图/保存这张/保存本话）
- 保存到相册（Android 10+ 走 MediaStore RELATIVE_PATH，旧版走 Pictures 目录 + 运行时权限）
- 自动翻页（每 1.5 秒下滑，到末尾停）
- 顶部滚动百分比、下一屏预加载

### 书架与详情
- 排序（最近阅读/加入时间/书名/进度）+ 筛选（全部/在读/未读/已读完）
- 阅读历史（按书去重，30 条）、书签列表、长按菜单（打开/置顶/移出）
- 搜索历史 chip、来源标签
- 详情页完整目录（ListView 虚拟化 + 目录搜索框 + 已下载 ✓ 标记）
- 「共 N 章 · 已存 M」、上次读到可点击直达、换源

### 通用
- 主题强调色（蓝绿紫橙红）
- 书源健康检查（逐源测可用性与耗时）
- 备份/恢复（zip）、导出书签 TXT、清理孤立离线、清除更新角标
- 小说/漫画/图片缓存分项占用显示、阅读统计、崩溃日志写 Download
- 搜索：本地索引优先、支持作者名、书架优先、回车直接搜

### 已知取舍
- `setTextIsSelectable(true)` 会让 TextView 吞掉点击，导致「点正文隐藏栏」失效，已移除，正文长按复制改为不做
- 含插图的章节在横屏下无法精确分页（图片高度不定），退回双栏滚动

## 二十六、06:00–06:20 追加

- **分享本章**：阅读器 `⋯ → 📤 分享本章`（ACTION_SEND 分享章节名+链接）
- **重置所有阅读设置**：设置里可一键清掉主题/字号/行距/背景色/强调色/漫画方向/排序筛选（书架、书签、离线内容不动）
- **书架统计行**：小说书架「藏书 N 本 · 离线 M 章」，漫画书架「藏书 N 本 · 离线 M 话」
- **每本书独立字号**：`novelFontFor()/setNovelFontFor()`（conf 里存 `bookFonts`，按 bookHash 索引）
- **阅读时长估算**：阅读器标题显示「约 N 分钟」（按 400 字/分钟）
- **更新角标**：小说书架也显示「更新 N」角标
- **后台每 6 小时检查一次书架更新**（`lastUpdateCheck`，只提示不自动下）
- **崩溃日志**：`installCrashHandler` 写 Download/manhua-crash.txt，设置里可查看
- **横屏分页修正**：`novelPageCapacity()` 里 colH 原先把 dp(240) 当 px 减，每页只剩约 100 字；改为 `dp(150)` 并把行距 extra 计入 lineH

### 教训（重要）
- **items / acts 必须严格交替**：设置页曾出现 items 23 个、acts 21 个（两项纯展示没配动作），点击后索引整体错位会点到别的功能。每加一项都要成对补 `acts.add`，改完用脚本验证 `I A I A …` 交替。
- **内部类引用局部变量必须 final**：用 `final long[] szB = new long[2]` 代替两个可变的 long。

## 二十七、06:20 追加

- **正文字体选择**：阅读器「排版」面板顶部可选 默认 / 衬线 / 等宽（`novelFontFamily`，`novelTypeface()` 应用）
- **章节预取限流**：`prefetchPool`（单线程 + 400ms 间隔），避免翻章时同时打多个请求

### 当前代码规模
`MainActivity.java` 约 5550 行，`Novels.java` 约 900 行，`Store.java` 约 356 行。
本轮新增/改动 33 个函数。

## 二十八、06:25 追加

- **主题时段自动**：外观新增「按时段自动（20:00–07:00 夜间）」，存 `theme=auto`，onCreate 时按小时换算
- **阅读时长统计**：`onResume/onPause` 累计，仅在小说阅读器（navMode=novel && navLevel>=2）计，单次 5 秒–6 小时有效；设置里显示「N 章 / M 分钟」
- **批量导入链接**：粘贴框支持多行，每行一个链接/id，逐条 `toc` 校验后加入书架
- **漫画书架长按**：打开 / 移出书架

## 二十九、07:10 追加

### 横屏分页布局修正（重要）
原实现把分页容器 `pageBox` 放进 ScrollView 的 `col` 里（高度 weight=1），又被后面的 `endBar` 挤压。改为：
```java
final boolean[] skipScroll = {false};
if (dual && text.indexOf("［插图］") < 0) {
    ...构建 pageBox...
    page.addView(pageBox, new LayoutParams(-1, 0, 1f));
    skipScroll[0] = true;
}
...
if (!skipScroll[0]) { sv.addView(col); page.addView(sv, ...); }
```
横屏分页时不加 ScrollView、不加 endBar（用点击左右半屏翻页）。

### 07:10 追加功能
- 阅读进度条改为 **SeekBar 可拖动跳转**
- 详情页显示 **约 N 千字**（按离线文件字节 /2600 估算）
- 书架卡片显示 **12/332（4%）** 进度
- **音量键翻章**：小说阅读器里音量下=下一章、上=上一章
- **自动下一章**：滚到正文底部自动进下一章（菜单可开关，默认关）
- **批量导入链接**：粘贴框多行，每行一个链接/id
- **主题时段自动**（20:00–07:00 夜间）
- **阅读时长统计**（onPause 累计）
- **漫画书架长按**管理
- **系统应用设置**入口

## 三十、07:25 收尾

- 设置页显示「本地书名索引 · N 本」（`Novels.lnvIndexSize()`）
- 长按正文：复制本章全文 / 查看字数
- 全部改动已构建并安装，APK 约 426 KB

### 本轮总览（2026-12-09 22:00 → 2026-12-10 08:00）
- 功能：约 50 项（阅读器 14 / 漫画 8 / 书架 8 / 详情 5 / 通用 15）
- 关键修复：插图全链路、横屏真翻页布局、本地索引优先返回、设置页 items/acts 错位、构建脚本提速 10 倍
- 代码：MainActivity 约 5600 行、Novels 约 930 行、Store 约 356 行
