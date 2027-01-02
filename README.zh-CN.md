# MusicDesk

> Windows 和 Android 上的音乐库与播放器，也能查歌曲信息和歌词、下载和转换音频、编辑标签。
>
> [English](README.md) · 简体中文

[![CI](https://github.com/shengpeiyap/music_downloader/actions/workflows/ci.yml/badge.svg)](https://github.com/shengpeiyap/music_downloader/actions/workflows/ci.yml)
[![最新发行版](https://img.shields.io/github/v/release/shengpeiyap/music_downloader)](https://github.com/shengpeiyap/music_downloader/releases/latest)
[![源码许可证：MIT](https://img.shields.io/badge/Source-MIT-blue.svg)](LICENSE)

![电脑版的曲库](docs/images/windows-library-zh.png)

![正在播放，显示歌词和译文](docs/images/windows-player-zh.png)

![手机新界面：曲库、正在播放和歌词](docs/images/android-zh.png)

<sub>图里的歌曲、封面和歌词都是为截图编的。手机截图是新界面，要在设置里打开。</sub>

你的音乐留在自己的设备上：不用注册，也没有云端曲库。MusicDesk 免费、开源，仍在早期开发，不同版本之间可能会有变化。

## 安装

到[发布页](https://github.com/shengpeiyap/music_downloader/releases/latest)下载最新版本。

**Windows**：`MusicDesk-v…-windows-portable.zip`

1. 解压到一个新文件夹。
2. 打开 `MusicDesk.exe`。下载需要的工具都已内置。
3. 如果 Windows 询问是否要运行，是因为程序没有签名。确认是从本页下载的，就选“更多信息”→“仍要运行”。

**Android**：`MusicDesk-v…-android-release.apk`（Android 7 或更新，64 位 ARM）

1. 在手机上打开文件。系统询问时，允许浏览器或文件管理器安装应用。
2. 以后的新版可以直接在 App 里安装：设置 → 检查更新。

更新时，手机直接覆盖安装，电脑解压到新文件夹，设置都会保留。

## 功能

**播放**
- 按歌曲、歌手、专辑、文件夹浏览，可以搜索和收藏。
- 播放列表、随机与循环、五段均衡器，歌词跟着歌曲走，并显示译文。
- 电脑：在其他窗口上方显示悬浮歌词，可选的 Discord 状态。
- 手机：后台播放、睡眠计时、最近添加，并可选择要显示哪些文件夹。

**下载**
- 粘贴 YouTube 或 Spotify 的单曲、专辑、歌单链接，或按歌手和歌名搜索。
- 自动加上封面和同步歌词，下载后直接进曲库。
- 电脑可存成 MP3、M4A、FLAC、WAV、OGG；手机单独使用时存 MP3，连接电脑后也能用其他格式。

**编辑**
- 修改歌名、封面和歌词，裁剪音频，转换格式。
- 逐句给歌词对时间。电脑上还可以用 AI 生成歌词草稿，再由你校对。

手机新界面正在测试，占用的内存少很多。可以在“设置 → 新界面”里打开，随时能换回来。

## 常见问题

<details>
<summary><b>提示“MusicDesk 原生窗口启动失败”（0.4.0）</b></summary>

请改用 0.5.0 或更新的版本。想继续用 0.4.0 的话：删掉解压出来的文件夹，右键 ZIP → 属性 → 勾选“解除锁定” → 确定，再重新解压。
</details>

<details>
<summary><b>下载失败</b></summary>

YouTube 和 Spotify 经常改版，请先看有没有新版本。还是不行，就带上看到的提示[提交问题](https://github.com/shengpeiyap/music_downloader/issues/new/choose)。
</details>

<details>
<summary><b>手机怎样连接电脑？</b></summary>

只有要用其他格式和少数功能时才需要。在电脑上[从源码运行](CONTRIBUTING.md#run-from-source) `start_lan.bat`，再把它显示的地址和令牌填进手机的设置。只在自己信任的 Wi-Fi 里使用，不要把端口开放到互联网。
</details>

<details>
<summary><b>哪些内容会发送到网上？</b></summary>

你的音频文件不会上传到网上的服务。查歌时，输入的文字或歌曲信息会发给对应的服务，例如 MusicBrainz、LRCLIB、YouTube 和 Spotify。手机连接电脑后，会把要处理的文件发给那台电脑。
</details>

其他问题请看 [Support](SUPPORT.md)。安全问题请[私下报告](SECURITY.md)。

## 给开发者

电脑和手机共用一份网页。电脑由本地 Python 服务处理，手机由 Java 处理，App 里也内置了 Python。怎样运行、编译和测试见 [CONTRIBUTING.md](CONTRIBUTING.md)，架构见 [AGENTS.md](AGENTS.md)。

## 许可证

MusicDesk 的源码按 [MIT 许可证](LICENSE)发布。Windows 和 Android 安装包里还有其他人的软件，其中一部分是 GPL，所以每个安装包整体按 GPL 第 3 版发布。[THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt) 列出了这些组件、许可证和源码地址。

MusicDesk 与 YouTube、Spotify、MusicBrainz、LRCLIB 等服务没有隶属关系。请只下载和编辑你拥有或获准使用的音频，并遵守当地法律和各服务的条款。
