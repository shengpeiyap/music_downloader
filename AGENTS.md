# AGENTS.md — MusicDesk 协作指南

本文件写给在本仓库工作的 AI 编码代理（Claude Code、Codex、Copilot Agent 等），也适合新加入的开发者先读一遍。
目标：不用反复摸索，就能写出符合本项目约定、不会踩旧坑的改动。

## 0. 硬性规则（必须遵守）

1. 每次改动完成都必须创建对应的 git commit，用于追踪和回滚。
2. 每次改动都必须编写或更新相关测试，并在交付前确保所有测试和验证全部通过。
3. `master` 受保护：只能经 PR 合并（squash），且 CI 的 `desktop-and-android-python`、`android-compile` 必须通过。**每个新分支都从最新的 `master` 切出**，不要从已合并的旧分支继续开 PR（#34/#35 就是旧分支合并后把 #33 的改动删了又加回来）。
4. 永远不要提交签名密钥、`releases/` 下的构建产物、下载的音频、个人凭证（`.gitignore` 已挡住，测试也会检查）。

---

## 1. 项目速览

**MusicDesk** 是一套音乐元数据与音频工具：按链接或「作者 - 标题」检索曲目信息，用 yt-dlp / SpotDL 下载，自动内嵌封面与同步歌词，编辑标签、裁剪、转换格式，并带一个本地音乐播放器（播放列表、均衡器、双语歌词）。

| 项 | 值 |
|---|---|
| 当前版本 | 0.5.0（`android/app/build.gradle.kts` 的 `versionName` / `versionCode`） |
| 运行形态 | Windows 桌面（原生窗口）、浏览器、Android |
| 桌面 | Python 3.10+ 本地 HTTP 服务 + pywebview 窗口，PyInstaller 打包为便携版 |
| Android | Java + WebView，Chaquopy 内嵌 Python 3.14，ffmpeg-kit 转码；minSdk 24 / targetSdk 35 / compileSdk 36，仅 arm64-v8a |
| 外部服务 | MusicBrainz、Cover Art Archive、LRCLIB、YouTube Music 歌词（仅电脑端）、Spotify oEmbed、YouTube（yt-dlp） |
| 界面语言 | 源码里是中文，英文由 `i18n.js` 翻译 |

---

## 2. 架构与目录

**现在：一份网页，两个外壳。** 电脑和手机显示的是同一个 `index.html`。**已决定的方向**：手机的播放部分（曲库、播放器、队列、歌词）逐步改成安卓原生界面，用 Java 和系统自带控件，不加依赖；电脑端以及手机的下载、编辑继续用网页。步骤和已定事项见 `docs/android-native-ui.md`。

页面用 `window.AndroidMusic` 是否存在来判断运行环境：

- **电脑 / 浏览器**：页面通过 `fetch('/api/...')` 调用本地 Python 服务。
- **Android**：页面调用 `AndroidMusic.xxx(...)`（Java 的 `@JavascriptInterface`），Java 做完后回调 `window.onAndroidXxx(...)`。
- **手机连接电脑**：手机配对电脑服务后（电脑用 `start_lan.bat` 以局域网模式启动），手机上的相关任务改由电脑处理并回传结果。

```
index.html            # ★ 唯一的界面：页面结构与脚本清单；交互逻辑按功能放在 web/ 下
web/                  # 从 index.html 拆出的文件，普通 <script>/<link> 按顺序加载（不用 ES 模块）
  styles.css          #   全部样式
  desktop_settings.js #   电脑窗口重开后恢复设置（必须最先加载，浏览器和手机上不起作用，见 §3.16）
  android_settings.js #   手机：让网页存储和 App 里的设置文件保持一致（要在读取设置的脚本之前加载，见 §3.17）
  equalizer.js        #   均衡器（在播放器模块之后加载）
  core.js             #   公共 DOM、文案、API 与文件响应工具
  android.js          #   AndroidMusic Promise 桥接
  native_shell.js     #   手机新界面里的网页：只做下载、编辑和相关设置，不带曲库，也不发送队列（见 §3.19）
  download.js         #   在线检索、下载设置、试听、批量下载
  editor.js           #   本地转换、标签编辑、歌词工具与封装
  native_player.js    #   Android 原生播放的遥控层：沿用 <audio> 元件，把操作转给播放进程（在 player.js 之前加载）
  player.js           #   曲库、播放队列、播放器与恢复逻辑
  library_select.js   #   曲库里“下一首播放”和多选（长按或歌曲菜单进入；在 player.js 之后加载）
  find_music.js       #   Android：扫描手机里的音乐，选择哪些文件夹进曲库
  floating_lyrics.js  #   电脑版悬浮歌词：算出当前句，交给 Python 显示（在 player.js 之后加载）
  desktop_shell.js    #   电脑和浏览器的布局：左侧导航、每页都有的底部播放条（见 §3.17，手机上不起作用）
  desktop_download.js #   电脑和浏览器的下载页：一个输入框，选项收进“下载选项”（手机上不起作用）
  desktop_settings_page.js  #   电脑和浏览器的设置页：分组显示（手机上不起作用）
  settings.js         #   Android 配对、设置页逻辑、双语歌词设置与首次使用引导
i18n.js               # 中英翻译：静态文案表 + 动态消息的正则 patterns
library_sort.js       # 曲库排序（页面渲染曲库时直接调用 window.sortLibraryTracks）
default_song_img.png  # 默认封面

launcher.py           # 桌面入口：起服务 + pywebview 窗口（--browser / --port / --lan --token）
app.py                # 桌面兼容入口：服务创建、CLI，以及对 desktop/ 各模块的兼容包装
desktop/              # 桌面服务适配层
  server.py           #   HTTP Handler 与 /api/* 路由；依赖由 app.py 注入
  metadata.py         #   MusicBrainz、Spotify、yt-dlp 元数据查询；app.py 导出兼容包装
  lyrics.py           #   歌词查询：先 LRCLIB，再 YouTube Music；app.py 导出兼容包装
  downloads.py        #   yt-dlp / SpotDL、来源校验、播放列表与 ffmpeg 导出；app.py 导出兼容包装
  tagging.py          #   本地标签读取与封面裁剪；app.py 导出兼容包装
  transcribe.py       #   本地 Whisper 歌词转写（可选，见 §3.13）
  floating_lyrics.py  #   电脑版悬浮歌词窗口（WPF）与它的设置文件（见 §3.16）
  save_folder.py     #   独立窗口的下载保存位置，默认 音乐/MusicDesk（见 §3.17）
  page_settings.py    #   保存桌面窗口里的网页设置（白名单）；由 web/desktop_settings.js 使用
  discord_presence.py #   可选的 Discord 播放状态，通过本机 Discord 桌面版发送
desktop_media.py      # 桌面原生选文件，以及为页面私有提供本地音频
spotdl_launcher.py    # spotdl.exe 的入口：Spotify 列表快速读取、UTF-8 输出和证书路径（见 §3.2、§3.11）
yt_dlp_launcher.py    # yt-dlp.exe 的入口
musicdesk_core/       # ★ 桌面与 Android 共用、不依赖平台的逻辑
  media.py            #   ffmpeg 参数、裁剪时间、导出文件名
  lyrics.py           #   歌词规范化、LRC 解析/平移、describe_embedded_lyrics（歌词存在哪些标签字段）
  lyrics_lookup.py    #   在 LRCLIB 找与实际音频相符的歌词（歌名、歌手、时长、文字、重试）
  metadata.py         #   分享链接解析、「作者 - 标题」拆分、MusicBrainz 查询串
  matching.py         #   按时长从搜索结果里挑出正确的歌曲
  batch.py            #   播放列表解析、批量下载队列（并行、限流降速）与列表读取任务

android/app/src/main/
  assets/             # index.html 等的副本（由 tools/sync_android_assets.py 同步，勿手改）
  java/com/musicdesk/android/
    MainActivity.java     # WebView 生命周期、SAF 文件访问、下载保存；接线 AndroidMusicBridge
    AndroidMusicBridge.java  # window.AndroidMusic 的全部 @JavascriptInterface 方法；持有 MainActivity host 引用
    NativeShell.java      # 手机新界面（测试中，默认关闭）：底部导航、迷你播放器，和播放进程沟通（见 §3.19）
    LibraryScreen.java    # 新界面的曲库：列表、搜索、收藏、最近添加
    PlayerScreen.java     # 新界面的“正在播放”
    SettingsScreen.java   # 新界面的设置：语言、均衡器、打断规则、曲库与权限、更新
    FolderChooser.java    # 选择手机里哪些文件夹进曲库的窗口
    QueuePanel.java       # 新界面的播放列表面板：拖动排序、往下拖收起
    LyricsPanel.java      # 新界面的歌词：跟着歌滚动、译文、点一句跳到那里
    Lyrics.java           # 把歌词拆成一句一句；规则和 web/player.js 相同，不依赖 Android
    SongLyrics.java       # 读取歌曲里的歌词并存下结果（见 §3.19）
    SongDeleter.java      # 删除一首歌的文件：取得许可后才删（见 §3.19）
    ScrollThumb.java      # 曲库右侧可以拖的细滚动条，只在滚动时出现
    Ui.java               # 新界面共用的颜色、尺寸和按钮
    Texts.java            # 按 App 里选的语言取 strings.xml 的文案；通知也用它，因为播放进程看不到 AppSettings 的变化
    Covers.java           # 读取和缓存封面
    LibraryView.java      # 列表里显示哪些歌；不依赖 Android，可用 JUnit 测试
    Playlists.java        # 自建歌单的规则；不依赖 Android，可用 JUnit 测试。PlaylistStore 负责保存，PlaylistDialogs 负责询问
    LyricsTiming.java     # 每首歌的歌词提前或延后多少；不依赖 Android，可用 JUnit 测试。LyricsTimingStore 负责保存
    DragList.java         # 可以用把手拖动排序的列表，队列和歌单共用
    ShownPlayback.java    # 推算播放进度、忽略迟到的状态；不依赖 Android，可用 JUnit 测试
    AppSettings.java      # 收藏、语言、双语歌词、均衡器和打断规则的设置文件；网页和以后的原生界面共用（见 §3.17）
    LibraryStore.java     # 音乐文件夹、曲库缓存和已隐藏的歌曲；整个进程共用一份
    PhoneMusic.java       # 读取系统的音频清单（需要“读取音频”权限）
    PhoneFolders.java     # 哪些文件夹进曲库、路径对照去重；不依赖 Android，可用 JUnit 测试
    LibraryScan.java      # 扫描一个文件夹并判断哪些歌已删除；不依赖 Android，可用 JUnit 测试
    LibraryIndex.java     # 曲库里的歌和隐藏规则；不依赖 Android，可用 JUnit 测试
    DownloadService.java  # 前台下载服务：下载、转码、写标签、通知与取消（见 §3.15）
    DownloadTracker.java  # 下载状态与待保存的成品；不依赖 Android，可用 JUnit 测试
    BatchQueue.java       # 播放列表下载的队列和进度；不依赖 Android，可用 JUnit 测试
    BatchFolder.java      # 批量下载的保存位置：默认 Music/MusicDesk，或用户选的文件夹
    SavedSongs.java       # 找出列表里已经下载过的歌：先查下载记录，再比对文件名；文件已删除的不算
    DownloadProgress.java # Python 回报下载进度的接口
    NativeTools.java      # 桥接和服务共用的 Python / FFmpeg 工具
    AppUpdater.java       # App 内更新：检查、下载新版并交给系统安装（见 §3.8）
    UpdateFile.java       # 哪些安装包可以用、核对校验码；不依赖 Android，可用 JUnit 测试
    LocalMediaRoutes.java # 缓存音频的 https 地址与 Range 解析（见 §3.4）
    MusicPlaybackService.java  # 前台播放通知与媒体按键；原生播放；在独立进程 `:player` 里运行
    NativePlayback.java   # 用安卓自带播放器播放队列，不需要网页
    NativeEqualizer.java  # 原生播放的五段均衡器和限幅器；频段要和 web/equalizer.js 的 EQ_BANDS 一致
    Interruptions.java    # 来电、通话和其他声音打断时怎么处理；不依赖 Android，可用 JUnit 测试
    SleepTimer.java       # 睡眠计时：到点或播完这首就停、最后 10 秒渐弱；不依赖 Android，可用 JUnit 测试
    CallWatcher.java      # 有“电话”权限时得知响铃和通话，不读取号码
    PlaybackStore.java    # 网页和播放进程共用的队列与状态文件；两者不在同一进程，不能用静态变量沟通。每个文件只有一方写，另一方用 peek() 读
    PlayerLink.java       # 界面给播放进程下命令、读取状态和实际队列；网页桥接和以后的原生界面共用
    PlaybackQueue.java    # 播放顺序与播放模式；不依赖 Android，可用 JUnit 测试
  python/musicdesk_downloader.py  # 手机端 Python：yt-dlp 下载、MusicBrainz、LRCLIB、标签读写
android/ffmpeg-kit-maven/  # 本地 Maven 仓库里的 ffmpeg-kit AAR

tools/page_assets.py  # 找出页面加载的本地脚本和样式；page_source() 供测试读取「页面 + 脚本」全文
tools/sync_android_assets.py  # 把页面及其加载的文件复制到 Android assets（--check 只检查）
build_windows.bat     # 便携版打包（PyInstaller → dist/MusicDesk-portable.zip）
THIRD_PARTY_NOTICES.txt # 内置组件的许可证与源码地址；随两个安装包发布，页面“开源许可证”也显示它
package_portable.py   # 打 ZIP，并把 Deno/Node/QuickJS 放进包里（yt-dlp 需要 JS 运行时）
start.bat / start_lan.bat  # 源码方式启动（自动建 .venv）
test_app.py           # 桌面与跨端测试（含对页面、Java 源码的结构检查）
tests/                # Node 回归测试（i18n、Android 界面门控等）和批量队列测试
android/app/src/test/ # Android 的 Python 测试与 Java 单元测试
docs/images/          # README 的截图；只用自制的示例歌曲，不放真实曲库和封面
docs/design-notes.md  # 各项约定背后的原因、实测数据和踩过的坑
docs/android-native-ui.md  # 手机原生界面的设计、已定事项和分步计划
docs/mockups/         # 界面示意图，不打包
docs/architecture-plan.md  # 拆分大文件的约束和剩余步骤
docs/release-notes/   # 各版本发行说明
.github/workflows/    # ci.yml：每个 PR 跑全部测试；release.yml：打包、签名、核对证书、起草 Release
```

---

## 3. 必须遵守的约定

这里只写规则和一句话的原因。排查经过、实测数据写进 `docs/design-notes.md`，不要堆在这里：每个代理开工都要读完本文件。

### 3.1 只改根目录的网页文件，再同步到 Android

`index.html`、`web/` 下的文件、`i18n.js`、`library_sort.js`、`default_song_img.png` 以根目录为准。改完运行 `python tools/sync_android_assets.py`，测试和 CI 会用 `--check` 确认两份一致。

同步列表由 `tools/page_assets.py` 从 `index.html` 的 `<script src>` / `<link rel="stylesheet">` 自动得出，新文件不用手动登记。

### 3.2 页面新引用的文件，必须加进便携版打包

便携版只从包内目录提供文件，漏打包就是 404。`library_sort.js` 曾经漏打，导致电脑端曲库列表无法显示（v0.2.0 受影响）。

- **新文件放进 `web/`**：整个文件夹已经用 `--add-data "web;web"` 打包，也会自动同步到 Android，不需要改其他地方。
- **放在根目录的新文件**：要在 `build_windows.bat` 里加一条 `--add-data "文件名;."`。
- 测试 `test_every_local_page_asset_is_bundled_in_the_portable_build` 会检查这两种情况；CI 的 release 构建还会检查便携版 ZIP 里真的有这些文件。
- `MusicDesk.spec` 是自动生成的，已被忽略，不要改它。
- 包内的 FFmpeg 不叫 `ffmpeg.exe`，下载工具在 PATH 里找不到它：调用时一定要用 `ffmpeg_args()` 指明位置。开发者的电脑通常装了 FFmpeg，看不出问题，所以便携版要在**没有 FFmpeg、路径带中文**的环境里实际下载一次。
- `yt-dlp` 和 `spotdl` 用 `--onedir` 打包，不要改回 `--onefile`：单文件每次启动都要先解压约 5 秒。

**测试读页面要用 `page_source()`**（Python，`tools/page_assets.py`）或 `readPage()`（Node，`tests/lib/page_source.js`）。它们会返回 `index.html` 加上它加载的全部脚本，代码搬到 `web/` 之后测试仍然找得到。

### 3.3 文案写中文，英文走 i18n.js

- **固定文案**：加进 `i18n.js` 的翻译表。
- **运行时拼出来的句子**（带文件名、数字等）：在 `patterns` 里加正则。
- **页面翻译器不处理的区域**（歌词、曲目列表、aria/title）：用 `ui()` / `.ui-text`。

每条新的动态消息都要在 `tests/test_i18n_dynamic_copy.js` 里加样例，确认英文模式下没有残留中文。

**手机 Java / Python 报给页面的提示**也要进 `i18n.js`，通知和短提示放进两份 `strings.xml`；`tests/test_i18n_connection_copy.js` 会找出漏掉英文的。

### 3.4 Android 播放的音频必须走 https 媒体地址，不能用 file://

WebView 把 `file://` 媒体视为跨域，接上 Web Audio（均衡器）后会**静音**。所以缓存音频由 `MainActivity.serveCachedAudio` 通过 `https://appassets.androidplatform.net/musicdesk-audio/<文件>` 提供（带 CORS 头），页面用 `setPlayerSource()` 设置 `crossOrigin="anonymous"`。

**Range 的坑**：WebView 会自己把返回的流跳到 Range 起点。所以要交出**整个文件**的流，只在终点处截断（`BoundedInputStream(range[1] + 1)`），并返回 206 和 `Content-Range`。自己再跳一次会导致偏移翻倍、拖动进度条失败。

### 3.5 下载时的歌词按「实际下载到的音频」匹配

MusicBrainz 常把日文歌名给成英文译名（アイドル → "Idol"），而英文版歌曲也叫 "Idol"，只按歌名查 LRCLIB 会拿到英文歌词。

手机下载时，页面发 `lookup_lyrics: true`，由 Python 在**下载完成后**调用 `lookup_lyrics(title, artist, duration=…, source_title=视频原标题, source_artist=频道)`。排序依次看：文字系统是否一致（原标题含中日韩文字时优先同类歌词），时长是否在 ±3 秒内，是否带时间戳。**不要把歌词查询挪回下载之前。**

电脑端用同一套规则（`musicdesk_core/lyrics_lookup.py`），由 `find_lyrics_for_audio()` 在下载后调用；检索时先拿到的歌词只按歌名找，仅在下载后查询失败时才沿用。只有歌名相同、歌手不同的歌词，必须时长相符才能用。

电脑端在 LRCLIB 没有合适的同步歌词时改查 YouTube Music（`ytmusicapi`）。它不是正式接口，只能当后备，失败不能影响下载；`ytmusicapi` 要在需要时才 import，便携版主程序要带 `--collect-all ytmusicapi`。

### 3.6 读歌词要看隐藏字段

mutagen 的 easy 接口看不到 ID3 的 USLT/SYLT。读歌词用 `_read_embedded_lyrics()`，列出字段用 `describe_embedded_lyrics()`。编辑页的格式提示（如「内嵌歌词：ID3 USLT + ID3 SYLT · 带时间戳」）依赖后者。

### 3.7 可选步骤失败不能拖垮主任务

歌词、封面、候选列表都是锦上添花：失败时给提示或留空，音频照常下载和保存。

### 3.8 安全边界

- 局域网模式一定要有配对令牌：
  - `start_lan.bat`（即 `app.py --lan`）每次启动会自动生成一个一次性令牌。
  - 自定义的 `--token` 至少 24 位；便携版的 `MusicDesk.exe --lan` 必须显式提供 `--token`。
- 本机请求视为可信，但 `Origin: null` 除外。
- 下载来源和封面地址先经过 `validate_download_source()` / `validate_thumbnail_url()` 校验。
- App 内更新只用本仓库 GitHub Release 里的 APK（认 `music_downloader` 和计划改成的 `MusicDesk` 两个名字，改名步骤见 `docs/design-notes.md`），安装前核对 SHA-256、包名和签名，任何一项不符就删掉。网页只能说“开始”，不能传入下载地址。
- 日志、Issue、提交里不要写真实账号、Cookie、token。

### 3.9 外部服务的礼貌

MusicBrainz 每秒最多 1 次请求（手机端用 `_MB_LOCK` 节流）。LRCLIB 和 YouTube 都可能临时失败，界面要给出可读的原因（`friendlyMessage`）。

### 3.10 批量下载

- 过期时间从任务**完成**（`finished`）算起，不能从开始算：200 首可能跑一小时以上。
- 同时下载 1–3 首，默认 1；Spotify 歌单首选 spotdl 时最多 2。上限定得低是因为瓶颈在 YouTube 限流，不要调高。
- 403/429 抛 `ThrottledError`：连续 2 次就降为 1 首，受影响的歌最后重试一次。普通失败不降速也不重试。`fetch_media_stream` 先让另一个引擎试过，全部失败才上报限流。
- Spotify 曲目按时长核对：第一条搜索结果差 10 秒以内就用它，否则才往后找标题也对得上的；不要只凭时长换歌。下载后仍不符的照常保存，并在页面提示试听。
- 成品放进任务文件夹必须用 `batch.move_into()`，否则同名歌曲会互相覆盖。
- 打包时每写入一首就删掉原文件；电脑端用普通链接下载 ZIP，不要用 `blob()`。

### 3.11 Spotify 播放列表/专辑

- 用 `spotdl` 自带的客户端，**不要**改成让用户填 Spotify 凭据。
- 先用 `spotdl_launcher.py --musicdesk-list` 一次读完，失败再退回 `spotdl save`。这段代码必须留在启动器里：便携版只有 `spotdl.exe` 里有这些库。
- 升级 `spotdl` 后要实际读一次歌单，确认日志里没有「快速读取 Spotify 列表失败」。
- 读列表必须是后台任务 + 轮询（`ListingJob`/`ListingManager`），退回慢方法时同步请求一定会超时。
- 打包 `spotdl.exe` 要带 `--collect-all ytmusicapi`，并实际跑一次 `save`；只测 `--version` 发现不了缺文件。

### 3.12 yt-dlp 必须跟得上 YouTube

下载时好时坏地报 403、日志里有 `challenge solving failed` 时，先提高 `requirements.txt` 里 `yt-dlp[default]` 的下限，不要先怀疑 Deno。`start.bat` 会自动重装依赖；便携版要重新发版。

手机端的版本锁在 `android/app/build.gradle.kts`，Dependabot 不会更新它。提高电脑端下限时要一起改，`yt-dlp-ejs` 用该版 yt-dlp 的 `[default]` 指定的版本。

### 3.13 AI 歌词转写（仅桌面端）

- `desktop/transcribe.py` 里的 `faster_whisper` 只能在方法内部 import，不能放在模块顶层。
- `requirements.txt` 里的 `av` 要保持 `<19`，否则转写会全部失败。
- 模型用 `small`，首次使用时联网下载，不打进便携版。
- 结果只是草稿，提示用户校对的文案要保留。

### 3.14 网页更新不能被浏览器缓存拖住

页面文件一律带 `Cache-Control: no-cache`；发 `index.html` 时由 `render_page()` 给本地脚本和样式加 `?v=内容版本号`，且首页从不回 304。源文件里不要手写版本号。

### 3.15 手机端下载在前台服务里跑

- 下载状态属于 `DownloadTracker`（进程级），不属于 `MainActivity`。不要把下载放回 Activity 的线程池：界面一销毁就会中断。
- 系统不允许在后台弹出保存窗口：App 不在前台时只发通知，回到前台后才由 `onDownloadChanged()` 打开保存窗口。
- 成品先移到 `files/native-download/` 并记下来，保存或取消后才删除；放在缓存目录可能被系统清掉。
- 唤醒锁必须带时限；取消要一直传到 yt-dlp 的进度回调。
- 批量下载一次一首，默认直接写入 `Music/MusicDesk`（Android 10 起，不需要权限），或用户用“更改”选的文件夹，不弹保存窗口。单首失败不影响其他歌；文件夹写不进去则整批中断，因为后面的歌也会失败。
- 批量清单写在 `files/batch-download.properties`，每一步都更新：App 被系统结束后，由系统重启服务或下次打开 App 时接着下载。取消时立刻删掉；完成或中断后要留到页面显示过结果才删。写入保存文件夹之前先记下新文件，重启后删掉可能只写了一半的那个。
- 手机读 Spotify 列表用官方嵌入页（`open.spotify.com/embed/…`），最多前 100 首；页面结构不是正式接口，解析失败要给出可读的原因。单曲读它自己的页面（电脑和手机共用 `parse_spotify_track_page`，不能假装成浏览器，否则拿到的是空页面）。歌曲再去 YouTube 按时长挑选。
- 手机上遇到 403 要用同一个客户端重新取链接再试，不要换客户端：手机没有 JS 运行时，其他客户端只会报 403、DRM 或没有格式，还会盖住真正的原因。
- 先启动 Python 的可能是桥接，也可能是服务，一律通过 `NativeTools.downloader()`。

### 3.16 桌面窗口与悬浮歌词

- `DesktopMediaBridge` 上不给页面用的属性一律以下划线开头。pywebview 会遍历所有公开属性，公开的窗口对象曾让它陷入递归，页面一直拿不到接口。
- 桌面窗口每次用随机端口，又是隐私模式，网页存储不保留。页面照常读写 `localStorage`，白名单里的键由 Python 存到 `%LOCALAPPDATA%/MusicDesk/page-settings.json`，下次在页面脚本运行前放回去。
- 新增 `localStorage` 键时要加进 `desktop/page_settings.py` 的 `KEYS`，否则重开窗口就会丢；不该保存的写进测试的例外表。配对令牌（`musicdesk-api-config`）不能加。
- 保存的设置只发给桌面窗口（地址里带一次性口令），不要改成对所有访问者都发：收藏里有本机文件路径。
- 悬浮歌词用 WPF 画：第二个 pywebview 窗口的背景不会透明。WPF 只在显示时才加载，事件处理都要经过 `_guarded()`，漏出的异常会让整个程序退出。
- 安装包里有 GPL 组件（mutagen、FFmpeg、x264、pykakasi），整包按 GPL 3 发布；源码仍是 MIT。增减依赖时更新 `THIRD_PARTY_NOTICES.txt`（只用 ASCII，页面“开源许可证”也显示它），改 ffmpeg 构建时重新核对它启用了哪些库。
- 便携版必须带 `MusicDesk.exe.config`（`package_portable.py` 放进去）。没有它，从浏览器下载的便携版打不开窗口；本机打包的没有下载标记，试不出来，要给 EXE 以外的文件加上标记再测（EXE 带标记时 Windows 会先弹出确认框）。
- 只有桌面窗口（`launcher.py`、便携版）有悬浮歌词；`start.bat` 用浏览器打开，没有。

### 3.17 电脑版布局

- 设计和后续步骤见 `docs/desktop-ui.md`。电脑和浏览器的页面有 `body.desktop-app`，手机有 `body.android-app`，两者不会同时出现。
- 曲库还没读完时，列表空着不代表没有歌：先带 `is-loading`，读完由 `markLibraryReady()` 拿掉，才显示“先放些音乐进来”。
- 下载页的电脑版布局在 `web/desktop_download.js`，同样只移动现有的选项。默认下载工具（界面写“自动”）就是 yt-dlp 优先，失败时后端再换 SpotDL。
- 独立窗口下载的歌由 Python 直接存进保存文件夹（`desktop/save_folder.py`，默认 `音乐/MusicDesk`）并加入曲库；歌单逐首保存，不打包 ZIP，每存好一首就通知页面，页面不用轮询。浏览器和手机连电脑时仍把文件传回去。
- 请求里的 `save_to_library` 只接受本机，而且必须开着独立窗口。
- 设置页在电脑上分组显示（`web/desktop_settings_page.js`）：每张设置卡片都要写 `data-group`，否则电脑上看不到；手机仍是一整页。
- 选择文件夹是**加入**曲库，不会换掉原有的歌；要清空用“设置 → 通用 → 清空曲库”。
- 播放按钮只有一套：`web/desktop_shell.js` 把播放器原有的按钮移进底部播放条，不要另做一套。
- 只给电脑用的样式都要以 `body.desktop-app`、`.player-bar` 或 `.bar-` 开头，否则会改到手机界面；`tests/test_desktop_shell.js` 会检查。

### 3.18 手机曲库

- 扫描手机里的音乐只用系统清单（MediaStore），用户同意后才启用。没勾选的文件夹连同以后新建的子文件夹都不出现。同一文件在清单和手动添加的文件夹里地址不同，要按路径去重，并保留**先知道的那个地址**：收藏和队列靠它对应。
- “没扫描到”不等于“已删除”。权限失效、读取失败、还在加载、扫描中断或超过 5000 首时，都不能从曲库移除歌曲；判断集中在 `LibraryScan`。
- “从曲库隐藏”只记在 App 里，不动文件，可以在设置里恢复。真正删除文件是另一个功能（见 `docs/android-native-ui.md`），必须先确认并写明歌名。
- “最近添加”按歌第一次进曲库的日期（`added`）算，重新扫描、改标签或换一种地址都要保留它。第一次读一个文件夹时用文件日期，否则全部旧歌都会变成新的。
- 曲库文件 `musicdesk-library-index.json` 的格式要能读旧版本。歌曲属于哪个文件夹由地址开头判断，不另存字段；只有系统清单里的歌多存一个 `path`。

### 3.17 手机的收藏和共用设置

- 以 App 的文件 `musicdesk-settings.json` 为准，网页存储里留一份相同的。网页照常读写 `localStorage`，由 `web/android_settings.js` 负责同步。
- 原生界面也要用的新设置，把键名加进 `AppSettings.KEYS`；只给下载和编辑用的留在网页。配对令牌 `musicdesk-api-config` 永远不能加进去。
- 只有界面进程可以使用 `AppSettings`；播放进程继续读自己的 `equalizer.json` 和 `interruptions.json`。

### 3.19 手机新界面（测试中）

- 开关在设置页，正式版也有，默认关闭；它建立在原生播放之上，用旧播放方式时不出现。设计和剩余步骤见 `docs/android-native-ui.md`。
- 打开时，只有 `NativeShell` 可以向播放进程发送队列。网页靠 `inNativeShell` 判断，不恢复曲库、不收歌曲，否则会用自己的旧队列盖掉正在播放的队列。
- 网页样式里用 `dvh` 时，前面要先写一条同样的 `vh`：网页引擎早于 Chrome 108 的手机会丢掉 `dvh` 的规则，整页就不能滑动。
- 新界面支持到 Android 7（API 24）。用到更新的系统接口时，运行 `gradlew lintDebug` 看 `NewApi`，并确认每一处都有版本判断；已有的 16 处都判断过。
- 新界面没能打开（例如启动时出错）时，下次启动自动用回旧界面：开关在 App 里面，否则用户没有办法关掉。见 `NativeShell.opening()`。
- 播放进程可能随时被系统结束而来不及通知。超过 15 秒没有消息就重新读状态文件，不能一直推算进度。
- 只听歌时不创建 WebView：`MainActivity.createPage()` 只在第一次打开下载、编辑或“电脑连接、AI 歌词和帮助”时调用，所以用 `webView` 前都要先判断是否为 null。
- 已经有原生设置的网页卡片加 `native-setting` 类，在新界面里隐藏；其余的仍在网页里，从设置页最下面进入。已加载的网页有自己的一份设置：原生这边改了语言或译文，要用 `tellPage()` 告诉它；均衡器和打断规则在新界面里网页一律不发送，否则会用旧值盖掉。
- 均衡器预设在 `NativeEqualizer.PRESETS` 和 `web/equalizer.js` 各有一份，测试会比对。
- 更新失败的原因用文案编号（`UpdateFile.Problem`），不要直接写句子：原生界面要按语言显示，网页拿到的是中文再翻译。
- 文案写在 `res/values/strings.xml`（中文）和 `res/values-en/strings.xml`，两边名称一致；Java 里不写中文文案。语言按 App 内的选择，不跟随系统。
- 改动正在播放的队列要用 `PlayerLink` 的 `moveSong`、`playNext`、`removeSongs`，由播放进程自己改：界面读到的队列可能已经过时，整个盖回去会丢掉刚换的歌。
- 只有 `SongDeleter` 会删除曲库里的文件，一次一首，而且必须先经过写明歌名的确认。没有许可、选错文件夹或中途重启都不删。不要在多选里加“删除文件”。
- 放歌时离开 20 秒，App 会自己结束界面进程来省内存（`closePageIfUnneeded()`）。这里不能用 `finish()`：那样系统会丢掉保存的位置。测试时要真的等过这 20 秒，只用 `adb shell am kill` 测不到。
- 锁屏听歌时系统也可能结束界面而音乐继续，所以回来要停在离开时的地方：新增页面状态时，也要加进 `NativeShell.save()` / `restore()`。
- 整页背景不要用 `setClickable(true)` 挡点击：按空白处会让进度条等子控件一起显示按下状态。用会吃掉触摸的 `OnTouchListener`。
- 歌词怎么拆句、哪一句是译文，网页和手机各写了一份。改规则时两边一起改，并在 `tests/lyrics_samples.txt` 加样例，两边的测试都读它。
- 歌词只在打开歌词页时才读：要复制整首歌并启动 Python，很占内存。结果按歌曲地址和修改时间存在缓存里。
- 不要用系统的 `setFastScrollEnabled`：它看不见时也会抢走右侧边缘的点击，每首歌的菜单按钮就按不到。用 `ScrollThumb`。
- 搜索、筛选、进度推算等规则放在不依赖 Android 的类里并配 JUnit 测试；画面类只负责显示。

---

## 4. 验证

交付前在仓库根目录跑完下面这些。CI（`ci.yml`）在每个 PR 上也会全部跑一遍；动了打包相关文件时，`release.yml` 还会在 PR 上做一次不签名的完整打包：

```powershell
python -m unittest test_app -v
python -m unittest discover -s android/app/src/test/python -v
python tests/test_batch_queue.py
python tools/sync_android_assets.py --check
node tests/test_android_search_fallback.js   # tests/ 下 25 个 .js 都要跑，见 CONTRIBUTING.md
cd android; .\gradlew.bat testDebugUnitTest assembleDebug
```

改了界面或 Android 行为时，还要在真机上验证，并在 PR 里写清楚测了什么、没测什么。

**真机调试经验：**

- **无线 adb**：`%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`。在 Git Bash 里要先 `export MSYS_NO_PATHCONV=1`，否则 `/sdcard/...` 会被改写成 Windows 路径。
- **调试版可用 Chrome DevTools 协议**：`adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>`，即可读取和操作页面状态。
- **输入中文环境的手机**：`adb shell input text` 会被拼音输入法吞字，输入后按一次回车（keyevent 66）让原文上屏。
- **调试版的包名是 `com.musicdesk.android.debug`**，可以和正式版并存，数据互不影响。不要为了测试卸载正式版，那会清空 App 数据。

---

## 5. 发版流程

版本号规则：界面或功能的大更新升第二位（0.2.0 → 0.3.0），修复更新升第三位。

1. 从最新 `master` 切 `release/vX.Y.Z` 分支：改 `versionName`，`versionCode` +1，写 `docs/release-notes/vX.Y.Z.md`，开 PR 合并。
2. 在合并后的 `master` 上打标签并推送：`git tag -a vX.Y.Z -m "MusicDesk vX.Y.Z"`，然后 `git push origin vX.Y.Z`。
3. `release.yml` 自动完成：
   - 检查标签与 `versionName` 一致。
   - 打包便携版，检查包内文件和内置工具。
   - 用 Actions 密钥签名 APK，并核对证书：`CN=Yap Sheng Pei`，SHA-256 `5a826e425ba008a81add2f0fa861811c25e664aea31056da4a2d86c007553b9b`。证书不符就让 CI 失败，因为证书一变，用户就无法覆盖升级。
   - 创建**草稿** Release：附上两个文件，说明取自发行说明文件，末尾附 SHA-256。
4. 作者检查草稿（可以下载便携版冒烟测试：`MusicDesk.exe --port 8765`），确认后点发布，并设为 Latest。

签名所需的四个 Actions 密钥（`MUSICDESK_KEYSTORE_BASE64` / `MUSICDESK_KEYSTORE_PASSWORD` / `MUSICDESK_KEY_ALIAS` / `MUSICDESK_KEY_PASSWORD`）只由作者设置，**代理不输入签名密码**。本地出正式签名包：导出 `MUSICDESK_KEYSTORE_FILE` 等四个环境变量后再运行 `assembleRelease`；不设置时得到的是 `app-release-unsigned.apk`。

## 6. 代理工作方式

- **动手前**：先读同类代码再写；涉及签名、局域网鉴权、下载来源校验的改动，先说明方案并等用户确认。
- **改动中**：保持改动聚焦，不顺手重构；不引入新依赖或新框架，确实需要时先征得同意。注释用英文，写清楚**为什么**（沿用现有代码风格）。
- **交付时**：说明测了什么、没测什么（尤其是没能在真机或打包后验证的部分），以及对兼容性的影响。

---

## 7. 已知限制与风险

| 事项 | 说明 |
|---|---|
| 均衡器削波 | 「低音」等加强预设在响亮的歌曲上峰值会超过 1.0，可考虑加前置衰减 |
| 手机息屏播放 | 均衡器走 Web Audio，已在真机验证息屏 26 秒正常；不同厂商的系统可能不同 |
| 外部接口变化 | YouTube 的机器人验证、LRCLIB / MusicBrainz 的数据质量都会变，以实际结果为准 |
| 单文件过大 | `web/player.js`、`MainActivity.java`、`AndroidMusicBridge.java` 仍偏大；拆分约束和剩余步骤见 `docs/architecture-plan.md` |
