# 设计笔记：约定背后的原因

`AGENTS.md` 只写规则，这里记录为什么这样定、当时测到了什么。改动相关功能前先看对应小节。数字是当时的实测，会随外部服务变化。

## 批量下载

- **过期时间从完成算起。** 早期从开始算一小时。每首 15–25 秒，200 首会超过一小时，结果刚下完，歌曲就被当成过期任务删掉。
- **打包后删原文件。** 否则歌曲和 ZIP 同时存在，占两倍磁盘（200 首的模拟：1600 MB 降到 800 MB）。
- **ZIP 用普通链接下载。** `blob()` 会先把整个压缩包读进浏览器内存。

### 并行

- 6 首真实 YouTube 歌曲：一次 1 首用 155 秒，一次 3 首用 62 秒，都没有失败。
- 上限定为 3：再高收益变小，却更容易触发限流，触发后后面的歌会接连失败，反而更慢。
- spotdl 上限为 2：每个 spotdl 进程比 yt-dlp 重得多。
- 限流降速和重试只用模拟错误验证过，还没有遇到真实的大批量限流。

### 时长核对

- 实测 26 首的歌单：第一条搜索结果有 25 首相差 5 秒以内；剩下 1 首是另一首歌（`only you` 搜到 `You're The Only One`，长 100 秒），正确的排在第 3。
- 所以规则偏保守：YouTube 的排序通常是对的，只有第一条时长明显不对时才换，而且标题也要对得上。日文歌名与罗马字对不上时保留第一条，只提示用户。
- 每首多一次搜索，约 2 秒。

## Spotify 播放列表/专辑

- **为什么不用官方 Web API。** 试过让用户自己建 Developer 应用、走 Client Credentials。没有 Premium 的账号，应用的 Web API 访问会被整个封掉，连公开数据也读不了，所以改用 `spotdl` 自带的客户端。
- **为什么不直接用 `spotdl save`。** 它先取回整个列表，再逐首补查专辑、流派和歌词，每首约 5 秒，`--threads` 几乎没有帮助。我们只要歌名、艺人、时长和封面，第一步就都有了。
  - 26 首的歌单：136 秒降到约 7 秒；两个 150 首的歌单：6–7 秒。
- **为什么直接调用 `spotapi`。** `spotdl` 用的 `SpotipyFree` 整理播放列表时会丢掉封面，原始数据里是有的。一次最多取 343 首，高于我们 200 首的上限，不用分页。
- **为什么保留 `save` 兜底。** `spotapi` 是 `spotdl` 的内部依赖，升级后可能变。兜底很慢，所以超时放宽到 1200 秒，并且必须是后台任务：早期的同步请求会超时，服务端再往断开的连接写数据，还会抛 `ConnectionAbortedError`。
- **`ListingManager` 允许多个任务同时存在**，因为读列表是只读的，不像下载那样抢网络和磁盘。
- **`spotdl.exe` 缺语言文件。** 漏掉 `--collect-all ytmusicapi` 时，`save` 会报 `No translation file found for domain: 'base'` 并崩溃，`--version` 却正常，所以一直没被发现。

## yt-dlp 与 YouTube 403

YouTube 会不定期更换播放器。旧版 yt-dlp（及配套的 `yt-dlp-ejs`）解不开新验证时，下载会时好时坏地报 403，装了 Deno 也会出现同样的警告。`yt-dlp[default]` 里的 `[default]` 会带上版本匹配的 `yt-dlp-ejs`，所以提高下限就够了。

## AI 歌词转写

- 用于 LRCLIB 查不到歌词时手动试一试，不会自动跑在下载流程里。
- **模型选 `small`。** 最初用 `tiny`，真机测试发现它对唱歌（尤其带转音的日语歌）识别得和原词差很远，换成 `small` 后明显好转，但仍不保证准确。首次下载约 500 MB。
- **`faster_whisper` 按需 import。** 放在顶层的话，不用这个功能也要付 ctranslate2 的导入开销，没装时连程序都起不来。打包因此要带 `--collect-all faster_whisper --collect-all ctranslate2`。
- **`av<19`。** `faster-whisper` 1.2.1 仍会给 `av.open()` 传 `metadata_errors`，PyAV 19 删掉了这个参数。装到 19 时 `/api/transcribe_lyrics` 会一直返回 400，错误里有 `metadata_errors`。
- **Android** 没有对应的桥接方法，只能在手机配对电脑后转发 `/api/*` 使用；未配对时按钮隐藏。

## 网页缓存

服务器早期没有给页面文件任何缓存指示，更新后浏览器会拿旧文件配新文件：

- 旧 `index.html` 配新脚本：`Cannot set properties of null`。
- 新 `index.html` 配旧 `settings.js`：`batchParallelSetting is not defined`。

`no-cache` 只对之后取的文件有效，管不到早就缓存的副本，所以还要给地址加内容版本号。首页不回 304，是因为 304 会让浏览器继续用那份没有版本号的旧首页。
