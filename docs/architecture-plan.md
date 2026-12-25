# 拆分计划：把大文件按功能解耦

**阶段 1（页面脚本 → `web/`）和阶段 2（`app.py` → `desktop/`）已完成**，结果见 `AGENTS.md` 的目录说明，过程见 git 历史（PR #41–#50）。本文只保留以后继续拆时用得上的约束，以及没做完的阶段 3。

拆分是为了让一个功能只动对应文件（PR 小、冲突少），并且能单独加载模块做行为测试。

## 约束（拆的时候不能破坏）

1. **不引入构建步骤。** 页面要能直接从 `file:///android_asset/` 和便携版目录加载。WebView 从 `file://` 加载 ES 模块会被跨域策略拦截，所以只用普通 `<script src>`，按依赖顺序加载，通过少量全局对象通信。
2. **新文件要能同步和打包。** 放进 `web/` 就会自动处理；放在根目录要改 `build_windows.bat`（见 `AGENTS.md` §3.2）。
3. **行为不变。** 只搬移，不改逻辑。搬移前后跑全部测试，并在真机和便携版上冒烟测试。
4. **一个阶段一个 PR**，从最新的 `master` 切分支。
5. **保留兼容入口。** `app.py` 继续导出包装函数，`start.bat`、PyInstaller 和测试里的 `app.*` 替换点都依赖它。

### 搬移页面脚本时

- **先查依赖**：在顶层（不在函数里）立即调用的函数，必须在它之前已经加载。后加载文件里的函数声明，对先执行的文件不可见。只在事件里调用的函数不受影响。
- **用脚本验证是纯搬移**：把新文件拼回去，应当与搬移前逐行一致。

## 剩余：阶段 3，拆 `MainActivity.java`

| 步骤 | 内容 | 状态 |
|---|---|---|
| 3a | JS 接口移到 `AndroidMusicBridge.java`，持有 `MainActivity host` 引用 | 已完成 |
| 3b | 按领域拆成几组协作类：曲库与文件访问、下载与保存、标签与歌词、播放 | 曲库已完成（`LibraryStore`），其余待做 |
| 3c | 把不依赖 Android API 的纯逻辑抽出来，补 JUnit 测试（参照 `LocalMediaRoutesTest`） | 曲库已完成（`LibraryScan`、`LibraryIndex`），其余待做 |

- 3b 要连 `MainActivity` 里相关的顶层私有方法一起挪：保存到文档等由 `onActivityResult` 和 `AndroidMusicBridge` 共用。完成后 `MainActivity` 只负责 WebView 生命周期和接线。
- 3c 不要强行拆。`AndroidMusicBridge` 的方法几乎都直接调用 `ContentResolver`、`FFmpegKit`、Chaquopy 等 API，能抽成纯函数的不多。
- 被别的类调用的字段和方法放宽到包内可见即可，不要改成 `public`。
- 用脚本提取原文、只给外层引用加前缀，不要逐行手改；漏改的地方编译时会报错。
- 测试里读取 `MainActivity.java` 做结构检查的地方，要改成同时读取新文件。

## 其他待做

- 把手机端「按实际下载的音频匹配歌词」移到 `musicdesk_core`，让电脑端也用上。

## 不打算做的

- 不改用前端框架或打包工具（React、Vite 等）。现有页面不需要，还会让 Android 资源和便携版变复杂。
- 不引入 Kotlin / Jetpack Compose。手机的播放部分会逐步改成原生界面，但用 Java 和系统自带控件；下载和编辑继续用网页。原因、步骤和重新评估的条件见 `docs/android-native-ui.md`。
