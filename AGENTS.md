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
| 当前版本 | 0.3.0（`android/app/build.gradle.kts` 的 `versionName` / `versionCode`） |
| 运行形态 | Windows 桌面（原生窗口）、浏览器、Android |
| 桌面 | Python 3.10+ 本地 HTTP 服务 + pywebview 窗口，PyInstaller 打包为便携版 |
| Android | Java + WebView，Chaquopy 内嵌 Python 3.14，ffmpeg-kit 转码；minSdk 24 / targetSdk 35 / compileSdk 36，仅 arm64-v8a |
| 外部服务 | MusicBrainz、Cover Art Archive、LRCLIB、Spotify oEmbed、YouTube（yt-dlp） |
| 界面语言 | 源码里是中文，英文由 `i18n.js` 翻译 |

---

## 2. 架构与目录

**核心设计：一份网页，两个外壳。** 电脑和手机显示的是同一个 `index.html`。页面用 `window.AndroidMusic` 是否存在来判断运行环境：

- **电脑 / 浏览器**：页面通过 `fetch('/api/...')` 调用本地 Python 服务。
- **Android**：页面调用 `AndroidMusic.xxx(...)`（Java 的 `@JavascriptInterface`），Java 做完后回调 `window.onAndroidXxx(...)`。
- **手机连接电脑**：手机配对电脑服务后（电脑用 `start_lan.bat` 以局域网模式启动），手机上的相关任务改由电脑处理并回传结果。

```
index.html            # ★ 唯一的界面：页面结构与脚本清单；交互逻辑按功能放在 web/ 下
web/                  # 从 index.html 拆出的文件，普通 <script>/<link> 按顺序加载（不用 ES 模块）
  styles.css          #   全部样式
  equalizer.js        #   均衡器（在播放器模块之后加载）
  core.js             #   公共 DOM、文案、API 与文件响应工具
  android.js          #   AndroidMusic Promise 桥接
  download.js         #   在线检索、下载设置、试听、批量下载
  editor.js           #   本地转换、标签编辑、歌词工具与封装
  player.js           #   曲库、播放队列、播放器与恢复逻辑
  settings.js         #   Android 配对、设置页逻辑、双语歌词设置与首次使用引导
i18n.js               # 中英翻译：静态文案表 + 动态消息的正则 patterns
library_sort.js       # 曲库排序（页面渲染曲库时直接调用 window.sortLibraryTracks）
default_song_img.png  # 默认封面

launcher.py           # 桌面入口：起服务 + pywebview 窗口（--browser / --port / --lan --token）
app.py                # 桌面兼容入口：服务创建、CLI 与剩余业务函数（按 docs/architecture-plan.md 逐步拆模块）
desktop/              # 桌面服务适配层
  server.py           #   HTTP Handler 与 /api/* 路由；依赖由 app.py 注入
  metadata.py         #   MusicBrainz、Spotify、yt-dlp 元数据查询；app.py 导出兼容包装
  lyrics.py           #   LRCLIB 查询与同步/纯文本歌词回退；app.py 导出兼容包装
  downloads.py        #   yt-dlp / SpotDL、来源校验、播放列表与 ffmpeg 导出；app.py 导出兼容包装
  tagging.py          #   本地标签读取与封面裁剪；app.py 导出兼容包装
desktop_media.py      # 桌面原生选文件，以及为页面私有提供本地音频
musicdesk_core/       # ★ 桌面与 Android 共用、不依赖平台的逻辑
  media.py            #   ffmpeg 参数、裁剪时间、导出文件名
  lyrics.py           #   歌词规范化、LRC 解析/平移、describe_embedded_lyrics（歌词存在哪些标签字段）
  metadata.py         #   分享链接解析、「作者 - 标题」拆分、MusicBrainz 查询串
  batch.py            #   歌单批量下载队列

android/app/src/main/
  assets/             # index.html 等的副本（由 tools/sync_android_assets.py 同步，勿手改）
  java/com/musicdesk/android/
    MainActivity.java     # WebView 生命周期、SAF 文件访问、下载保存、曲库扫描；接线 AndroidMusicBridge
    AndroidMusicBridge.java  # window.AndroidMusic 的全部 29 个 @JavascriptInterface 方法；持有 MainActivity host 引用
    LocalMediaRoutes.java # 缓存音频的 https 地址与 Range 解析（见 §3.4）
    MusicPlaybackService.java  # 前台播放通知与媒体按键
  python/musicdesk_downloader.py  # 手机端 Python：yt-dlp 下载、MusicBrainz、LRCLIB、标签读写
android/ffmpeg-kit-maven/  # 本地 Maven 仓库里的 ffmpeg-kit AAR

tools/page_assets.py  # 找出页面加载的本地脚本和样式；page_source() 供测试读取「页面 + 脚本」全文
tools/sync_android_assets.py  # 把页面及其加载的文件复制到 Android assets（--check 只检查）
build_windows.bat     # 便携版打包（PyInstaller → dist/MusicDesk-portable.zip）
package_portable.py   # 打 ZIP，并把 Deno/Node/QuickJS 放进包里（yt-dlp 需要 JS 运行时）
start.bat / start_lan.bat  # 源码方式启动（自动建 .venv）
test_app.py           # 桌面与跨端测试（含对页面、Java 源码的结构检查）
tests/                # Node 回归测试（i18n、Android 界面门控等）和批量队列测试
android/app/src/test/ # Android 的 Python 测试与 Java 单元测试
docs/release-notes/   # 各版本发行说明
.github/workflows/    # ci.yml：每个 PR 跑全部测试；release.yml：打包、签名、核对证书、起草 Release
```

---

## 3. 必须遵守的约定（以及为什么）

### 3.1 只改根目录的网页文件，再同步到 Android

`index.html`、`web/` 下的文件、`i18n.js`、`library_sort.js`、`default_song_img.png` 以根目录为准。改完运行 `python tools/sync_android_assets.py`，测试和 CI 会用 `--check` 确认两份一致。

同步列表由 `tools/page_assets.py` 从 `index.html` 的 `<script src>` / `<link rel="stylesheet">` 自动得出，新文件不用手动登记。

### 3.2 页面新引用的文件，必须加进便携版打包

便携版只从包内目录提供文件，漏打包就是 404。`library_sort.js` 曾经漏打，导致电脑端曲库列表无法显示（v0.2.0 受影响）。

- **新文件放进 `web/`**：整个文件夹已经用 `--add-data "web;web"` 打包，也会自动同步到 Android，不需要改其他地方。
- **放在根目录的新文件**：要在 `build_windows.bat` 里加一条 `--add-data "文件名;."`。
- 测试 `test_every_local_page_asset_is_bundled_in_the_portable_build` 会检查这两种情况；CI 的 release 构建还会检查便携版 ZIP 里真的有这些文件。
- `MusicDesk.spec` 是自动生成的，已被忽略，不要改它。

**测试读页面要用 `page_source()`**（Python，`tools/page_assets.py`）或 `readPage()`（Node，`tests/lib/page_source.js`）。它们会返回 `index.html` 加上它加载的全部脚本，代码搬到 `web/` 之后测试仍然找得到。

### 3.3 文案写中文，英文走 i18n.js

- **固定文案**：加进 `i18n.js` 的翻译表。
- **运行时拼出来的句子**（带文件名、数字等）：在 `patterns` 里加正则。
- **页面翻译器不处理的区域**（歌词、曲目列表、aria/title）：用 `ui()` / `.ui-text`。

每条新的动态消息都要在 `tests/test_i18n_dynamic_copy.js` 里加样例，确认英文模式下没有残留中文。

### 3.4 Android 播放的音频必须走 https 媒体地址，不能用 file://

WebView 把 `file://` 媒体视为跨域，接上 Web Audio（均衡器）后会**静音**。所以缓存音频由 `MainActivity.serveCachedAudio` 通过 `https://appassets.androidplatform.net/musicdesk-audio/<文件>` 提供（带 CORS 头），页面用 `setPlayerSource()` 设置 `crossOrigin="anonymous"`。

**Range 的坑**：WebView 会自己把返回的流跳到 Range 起点。所以要交出**整个文件**的流，只在终点处截断（`BoundedInputStream(range[1] + 1)`），并返回 206 和 `Content-Range`。自己再跳一次会导致偏移翻倍、拖动进度条失败。

### 3.5 下载时的歌词按「实际下载到的音频」匹配

MusicBrainz 常把日文歌名给成英文译名（アイドル → "Idol"），而英文版歌曲也叫 "Idol"，只按歌名查 LRCLIB 会拿到英文歌词。

手机下载时，页面发 `lookup_lyrics: true`，由 Python 在**下载完成后**调用 `lookup_lyrics(title, artist, duration=…, source_title=视频原标题, source_artist=频道)`。排序依次看：文字系统是否一致（原标题含中日韩文字时优先同类歌词），时长是否在 ±3 秒内，是否带时间戳。**不要把歌词查询挪回下载之前。**

### 3.6 读歌词要看隐藏字段

mutagen 的 easy 接口看不到 ID3 的 USLT/SYLT。读歌词用 `_read_embedded_lyrics()`，列出字段用 `describe_embedded_lyrics()`。编辑页的格式提示（如「内嵌歌词：ID3 USLT + ID3 SYLT · 带时间戳」）依赖后者。

### 3.7 可选步骤失败不能拖垮主任务

歌词、封面、候选列表都是锦上添花：失败时给提示或留空，音频照常下载和保存。

### 3.7a AI 歌词转写（本地 Whisper，仅桌面端）

`/api/transcribe_lyrics`（`desktop/transcribe.py`）用本地 `faster-whisper`（`small` 模型）对音频转写歌词，供 LRCLIB 查不到时手动试一试；在设置页按开关选择开启，编辑页按钮手动触发，不会自动跑在下载流程里。模型首次使用时联网下载（约 500MB），之后离线可用，便携版不打包模型。最初用的是 `tiny`，但真机测试发现它对着唱歌（尤其带转音的日语歌）识别出来的歌词和原词差异很大，换成 `small` 后明显好转；即便如此，转写结果也只是草稿，不保证准确，编辑页的提示文案要求用户校对后再保存。`desktop/transcribe.py` 里 `faster_whisper` 必须在方法内部按需 import，不能放在模块顶层，否则没用到这功能时也要付 ctranslate2 的导入开销，甚至没装这个重依赖时直接导入失败。`build_windows.bat` 相应加了 `--collect-all faster_whisper --collect-all ctranslate2`。Android 端没有对应的 `AndroidMusic` 桥接方法，只能在手机配对电脑后，通过现有的 `/api/*` 转发机制使用；未配对时编辑页按钮直接隐藏。`requirements.txt` 把 `av` 锁在 `<19`：`faster-whisper` 自己只声明 `av>=11` 没有上限，而最新的 PyAV（19.x）把 `av.open()` 的 `metadata_errors` 参数删掉了，faster-whisper 1.2.1 还在传这个参数，装到 19.x 会导致转写 100% 报错（表现为 `/api/transcribe_lyrics` 一直 400，错误信息里有 `metadata_errors`）。

### 3.7b 批量下载支持 Spotify 播放列表/专辑

批量下载（粘贴框，不是单曲搜索框——那边仍然只靠 Spotify oEmbed/嵌入页解析单曲，没有改）现在也能粘贴 Spotify 播放列表/专辑链接，和已有的 YouTube 播放列表链接走同一套批量选择 UI。曲目列表靠 `spotdl save <url> --save-file ...`（`desktop/downloads.py` 的 `_list_spotify_tracks`）读取——`save` 只拉 Spotify 元数据（标题/作者/时长/封面），不做 YouTube 匹配；下载时才按曲目各自的 `https://open.spotify.com/track/<id>` 交给已有的 `fetch_with_spotdl`（跟单曲下载走的是同一条路）去匹配 YouTube 音源并下载。**这条路线不需要任何 Spotify Developer 凭据或环境变量**——`spotdl` 自带的 API 客户端够用：我们一开始试过让用户自己在 Spotify Developer Dashboard 建应用、用 Client Credentials 模式直连 Web API，结果撞上 Spotify 2025 年新加的限制——没有 Premium 的账号，应用的 Web API 访问会被整个封掉（哪怕只是读公开数据），这条路对大多数人根本走不通，所以改成了现在这套完全复用 `spotdl` 的做法，连这段历史都不用再踩一遍。

**`spotdl save` 读取曲目元数据并不快**：实测它对每首歌单独请求详情，平均每首 4-5 秒，`--threads` 基本没用（应该是只管下载并发，不管元数据抓取）；一个 49 首的真实播放列表读完花了将近 4 分钟。所以播放列表读取（`/api/playlist/start` + 轮询 `/api/playlist/<job_id>`）跟下载任务（`/api/batch`）一样走的是后台任务 + 轮询（`musicdesk_core/batch.py` 的 `ListingJob`/`ListingManager`），不是一次同步 HTTP 请求——同步等待在 YouTube 那条路径下没问题（yt-dlp flat-playlist 很快），但 Spotify 这条路径下放到 120 秒的请求超时里必然失败，早期版本就是这样翻车的（浏览器端请求超时断开，服务端那边 `send_json` 再往一个已经断开的连接写数据会抛 `ConnectionAbortedError`）。`_list_spotify_tracks` 自己的 subprocess 超时相应放宽到 1200 秒（覆盖 `MAX_BATCH_TRACKS=200` 首的极端情况）。`ListingManager` 跟 `BatchManager` 不同的是允许同时存在多个任务（不是"同一时间只能有一个"），因为读列表只是只读查询，不像下载任务那样要避免抢占同一份网络/磁盘资源。

### 3.7c yt-dlp 必须跟得上 YouTube

YouTube 会不定期更换播放器，旧版 yt-dlp（及配套的 `yt-dlp-ejs`）解不开新验证时，下载会**时好时坏**地报 403，日志里有 `challenge solving failed`。这时先升级 yt-dlp，不要先怀疑 Deno：装了 Deno 也会出现同样的警告。修法是提高 `requirements.txt` 里 `yt-dlp[default]` 的下限（`[default]` 会带上版本匹配的 `yt-dlp-ejs`）；`start.bat` 发现 `requirements.txt` 有变化就会重新安装依赖。便携版要重新打包发版才会更新。

### 3.7d 大批量下载

200 首可能要跑一小时以上，所以 `BatchManager` 的过期时间必须从任务**完成**（`finished`）算起，不能从开始算，否则刚下完就会被当成过期任务删掉。打包时每写入一首就删掉原文件，避免占两倍磁盘；电脑端用普通链接下载 ZIP，不要改回 `blob()`，那会先把整个压缩包读进浏览器内存。

### 3.7e 并行批量下载

设置页可选同时下载 1–3 首（默认 1，存在 `musicdesk-batch-parallel`，请求里是 `parallel`）。上限故意定得低：瓶颈是 YouTube 限流，不是电脑性能；Spotify 歌单首选 spotdl 时服务端最多给 2。yt-dlp 遇到 403/429 时抛 `ThrottledError`，连续 2 次就降为 1 首，受影响的歌最后逐首重试一次；普通失败（找不到歌曲等）不降速也不重试。`fetch_media_stream` 要先让另一个引擎试过，全部失败才上报限流。成品放进任务文件夹必须用 `batch.move_into()`，否则同名歌曲同时完成会互相覆盖。

### 3.7f 网页更新不能被浏览器缓存拖住

桌面服务发送页面文件时要求浏览器每次核对（没变就回 304，很快）。`no-cache` 管不到更早缓存的副本，所以发 `index.html` 时还会给本地脚本和样式的地址加上内容版本号（`render_page()`，`?v=…`），并且首页从不回 304；源文件里不要手写版本号。去掉任何一项，更新后浏览器可能拿旧 `index.html` 配新脚本，表现为 `Cannot set properties of null` 或 `xxx is not defined`。

### 3.8 安全边界

- 局域网模式一定要有配对令牌：
  - `start_lan.bat`（即 `app.py --lan`）每次启动会自动生成一个一次性令牌。
  - 自定义的 `--token` 至少 24 位；便携版的 `MusicDesk.exe --lan` 必须显式提供 `--token`。
- 本机请求视为可信，但 `Origin: null` 除外。
- 下载来源和封面地址先经过 `validate_download_source()` / `validate_thumbnail_url()` 校验。
- 日志、Issue、提交里不要写真实账号、Cookie、token。

### 3.9 外部服务的礼貌

MusicBrainz 每秒最多 1 次请求（手机端用 `_MB_LOCK` 节流）。LRCLIB 和 YouTube 都可能临时失败，界面要给出可读的原因（`friendlyMessage`）。

---

## 4. 验证

交付前在仓库根目录跑完下面这些。CI（`ci.yml`）在每个 PR 上也会全部跑一遍；动了打包相关文件时，`release.yml` 还会在 PR 上做一次不签名的完整打包：

```powershell
python -m unittest test_app -v
python -m unittest discover -s android/app/src/test/python -v
python tests/test_batch_queue.py
python tools/sync_android_assets.py --check
node tests/test_android_search_fallback.js   # tests/ 下 8 个 .js 都要跑，见 CONTRIBUTING.md
cd android; .\gradlew.bat testDebugUnitTest assembleDebug
```

改了界面或 Android 行为时，还要在真机上验证，并在 PR 里写清楚测了什么、没测什么。

**真机调试经验：**

- **无线 adb**：`%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`。在 Git Bash 里要先 `export MSYS_NO_PATHCONV=1`，否则 `/sdcard/...` 会被改写成 Windows 路径。
- **调试版可用 Chrome DevTools 协议**：`adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>`，即可读取和操作页面状态。
- **输入中文环境的手机**：`adb shell input text` 会被拼音输入法吞字，输入后按一次回车（keyevent 66）让原文上屏。
- **调试版和正式版签名不同**，不能互相覆盖安装；为了装正式版而卸载会清空 App 数据。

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
| 单文件过大 | `index.html` 约 484 行（主要保留页面结构与脚本清单）；`app.py` 约 374 行（业务模块已迁出，保留兼容包装、服务配置和 CLI）；`MainActivity.java` 约 857 行（JS 接口已迁到 `AndroidMusicBridge.java`，按领域再拆分待续）；后续拆分见 `docs/architecture-plan.md` |
