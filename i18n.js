(() => {
  'use strict';

  const translations = {
    '新界面（测试中）': 'New interface (being tested)', '使用新的手机界面': 'Use the new phone interface',
    '曲库、播放和设置改由手机直接显示，更省内存。歌曲、收藏和设置都会保留，随时可以在设置里换回来。切换时音乐不会停，但还没保存的编辑会丢失。': 'The phone then draws the library, the player and the settings itself, which needs less memory. Songs, favorites and settings are kept, and you can switch back in the settings at any time. The music goes on while switching, but unsaved edits are lost.',
    '后台播放': 'Background playback', '使用旧的播放方式': 'Use the old way of playing',
    '只有播放不正常时才需要打开。旧方式更占内存，锁屏后较容易被系统关闭，也没有睡眠计时。切换时会停止播放。': 'Only needed when playback misbehaves. The old way uses more memory, is more likely to be closed while the phone is locked, and has no sleep timer. Switching stops the music.',
    '扫描手机里的音乐': 'Find music on this phone', '手机里的音乐': 'Music on this phone', '先不扫描': 'Not now', '停用': 'Turn off', '扫描': 'Scan', '存储卡': 'SD card', '手机根目录': 'Phone storage',
    '正在查找手机里的音乐…': 'Looking for music on this phone…', '手机里没有找到音频文件。': 'No audio files were found on this phone.',
    '暂时读不到手机的音频清单，请稍后再试。': 'The list of audio files cannot be read right now. Please try again later.',
    '没有读取音频的权限，无法查找。你可以在系统设置里允许，或者用“添加 → 选择文件夹”手动添加。': 'MusicDesk may not read audio files, so it cannot look for music. Allow it in the system settings, or use Add → Choose folder.',
    '勾选要放进曲库的文件夹。没有勾选的以后也不会出现，文件不会被删除。': 'Tick the folders you want in the library. The others will not show up later either; no file is deleted.',
    '先找出手机里已有的歌，再由你选择哪些文件夹要显示。也可以以后在“添加”里再扫描。': 'Find the songs already on this phone, then choose which folders to show. You can also do this later under Add.',
    '找出手机里的歌，再由你选择要显示的文件夹。': 'Finds the songs on this phone; you choose which folders to show.',
    '已开启：新歌会自动出现，没有勾选的文件夹不会显示。': 'On: new songs appear by themselves; folders you did not tick stay hidden.',
    '没有读取音频的权限，新歌不会自动出现。': 'MusicDesk may not read audio files, so new songs do not appear by themselves.',
    '从列表移除': 'Remove from list', '从曲库隐藏': 'Hide from library', '已隐藏的歌曲': 'Hidden songs', '全部恢复': 'Restore all', '恢复': 'Restore',
    '文件还在手机里，只是不在曲库显示。文件不在时，恢复后也不会出现。': 'The files are still on the phone; the library just does not show them. A song whose file is gone stays away even after restoring it.',
    '无法保存这次更改，有些歌没有隐藏。': 'The change could not be saved; some songs are not hidden.',
    '无法保存这次更改，歌曲没有隐藏。': 'The change could not be saved; the song is not hidden.', '无法保存这次更改，请重试。': 'The change could not be saved. Please try again.',
    '下一首播放': 'Play next', '选择多首': 'Select songs', '播放所选': 'Play selected',
    '退出多选': 'Stop selecting', '全选': 'Select all', '取消全选': 'Deselect all',
    '取消': 'Cancel',
    '收起，回到曲库': 'Collapse and return to library',
    '收起': 'Collapse',
    '标题': 'Title',
    '年份': 'Year',
    '从网上补全信息': 'Fill in from the web',
    '按歌名搜索': 'Search by title',
    '作者 - 标题，或只输入标题': 'Artist - Title, or just the title',
    '未填写': 'Empty',
    '裁剪': 'Trim',
    '不裁剪': 'No trim',
    '更多信息': 'More details',
    '曲目号 · 流派 · 作曲': 'Track · Genre · Composer',
    '输出格式': 'Output format',
    '歌词内容': 'Lyrics text',
    '不填写的字段会保持为空。': 'Fields you leave blank stay empty.',
    '完成': 'Done',
    '虚线选项需要连接电脑。': 'Dashed options need a connected computer.',
    '去连接': 'Connect',
    '格式': 'Format',
    '比特率': 'Bitrate',
    '同时保存独立 .lrc 歌词': 'Also save a separate .lrc file',
    '设置自动保存在这台设备上。同时保存歌词时，音频和 .lrc 会放进同一个 ZIP。': 'Settings are saved on this device. When lyrics are saved too, the audio and .lrc go into one ZIP.',
    '无损格式不使用比特率': 'Lossless formats do not use a bitrate',
    'Android 可直接联网检索 MusicBrainz 曲目信息和 LRCLIB 歌词；格式转换与自定义封装仍需电脑服务。': 'Android can look up MusicBrainz track details and LRCLIB lyrics directly; format conversion and custom packaging still need the computer service.',
    '已连接电脑：封装与格式转换会在电脑完成后回传；所选音频将通过配对的局域网连接发送到电脑。': 'Computer connected: packaging and conversion run on the computer and the result is sent back. The selected audio is sent to the computer over the paired local network.',
    '歌曲由手机直接下载，不需要电脑。连接电脑后，查找、下载和转换会交给电脑，完成后传回手机。': 'Songs are downloaded by your phone, no computer needed. Once a computer is connected, it does the searching, downloading and converting and sends the result back.',
    '未连接电脑：选择本地音频后，可在手机本机编辑标签、裁剪、转换格式并封装导出。': 'No computer connected: after choosing local audio you can edit tags, trim, convert, and export on this phone.',
    '电脑在线时优先由电脑端处理并回传文件；无法连接时，本机支持的功能仍可离线使用。需要先在电脑上启动 MusicDesk LAN API。': 'When the computer is online it handles the work and sends files back; when it is unreachable, features this phone supports keep working offline. Start the MusicDesk LAN API on the computer first.',
    '连接成功后，在线解析、歌词、下载、转换和封装任务会交给电脑处理，结果再传回手机；断开连接时改用手机本机能力。传输仅发生在你配对的局域网电脑与手机之间。': 'Once connected, lookup, lyrics, download, conversion, and packaging run on the computer and the results are sent back to the phone. When disconnected, the phone uses its own capabilities. Data only travels between your paired computer and phone on the local network.',
    '下载': 'Download',
    '编辑': 'Edit',
    '本机运行': 'Running on this computer',
    '未连接电脑': 'No computer connected',
    '已连接电脑': 'Computer connected',
    '通用': 'General',
    'Discord 状态分享': 'Discord Rich Presence',
    '开启后 Discord 横幅显示作者，点开活动可查看歌曲标题和播放进度。歌曲信息可单独关闭；MusicDesk 不会上传音频或本地文件路径。': 'When enabled, the Discord banner shows the artist; open the activity to see the song title and playback progress. Track details can be disabled. MusicDesk never uploads audio or local file paths.',
    '分享作者和歌曲标题': 'Share artist and song title',
    '关闭后仍会显示 MusicDesk 正在听，但不发送作者或歌曲标题。电脑端需要 Discord 桌面版正在运行；Android 需先连接运行 Discord 的电脑。': 'When off, Discord still shows MusicDesk listening without the artist or song title. The desktop Discord app must be running; Android must connect to a computer running Discord.',
    '电脑端可直接连接 Discord；Android 端需通过已配对电脑转发。': 'Desktop connects to Discord directly; Android relays through a paired computer.',
    '请先连接电脑，并确保电脑已启动 Discord。': 'Connect to a computer with Discord running first.',
    '请更新电脑端 MusicDesk 以启用 Discord 状态转发。': 'Update MusicDesk on the computer to enable Discord presence relay.',
    '已使用 MusicDesk 的 Discord 应用，无需填写 ID。': 'MusicDesk’s Discord application is configured; no ID entry is needed.',
    '开启后可向 Discord 分享播放状态；歌曲名称和歌手可单独控制。可见范围由 Discord 隐私设置决定，MusicDesk 不会上传音频或本地文件路径。': 'When enabled, MusicDesk shares playback status with Discord. Song title and artist can be controlled separately. Visibility follows your Discord privacy settings. MusicDesk does not upload audio or local file paths.',
    '分享歌曲名称与歌手': 'Share song title and artist',
    '关闭后仍会显示 MusicDesk 正在播放，但不发送歌名和歌手。专辑封面目前只保存在本机，不会上传到 Discord。': 'When off, Discord still shows MusicDesk as active but receives no song title or artist. Album artwork stays on this device and is not uploaded to Discord.',
    '目前仅支持 Windows 桌面端，并需要 Discord 桌面版正在运行。': 'Currently supported on Windows desktop only; the Discord desktop app must be running.',
    '开启后，Discord 桌面版会显示正在播放的歌曲名和歌手。状态对谁可见由 Discord 隐私设置决定；MusicDesk 不会上传音频或本地文件路径。': 'When enabled, the Discord desktop app shows the current song and artist. Visibility is controlled by Discord privacy settings. MusicDesk does not upload audio or local file paths.',
    'Discord 应用程序 ID': 'Discord Application ID',
    '粘贴 MusicDesk 项目 ID；个人试用可填自己的': 'Enter the MusicDesk project ID, or your own ID for personal testing',
    'Application ID 是公开编号，不是密钥。项目固定一个 ID 后，普通用户就不必填写。': 'The Application ID is public, not a secret. Once MusicDesk sets a shared ID, users will not need to enter one.',
    '分享当前播放状态': 'Share current playback status',
    '默认关闭。需要 Discord 桌面版正在运行。': 'Off by default. The Discord desktop app must be running.',
    '打开 Discord Developer Portal 创建应用': 'Open Discord Developer Portal',
    '请先输入有效的 Discord 应用程序 ID。': 'Enter a valid Discord Application ID first.',
    '已连接并正在分享播放状态': 'Connected and sharing playback status',
    '已连接；歌曲已暂停': 'Connected; playback is paused',
    '已连接；播放歌曲时显示状态': 'Connected; presence will appear when a song plays',
    '无法连接 Discord；请确认 Discord 桌面版已开启': 'Could not connect to Discord. Make sure the Discord desktop app is open.',
    'Discord 连接中断；正在尝试重连': 'Discord connection interrupted; retrying…',
    '歌曲信息已隐藏': 'Song details hidden',
    'Discord 状态已关闭。': 'Discord presence is off.',
    'Discord 状态数据无效。': 'Invalid Discord presence data.',
    '请输入 Discord Developer Portal 中的应用程序 ID。': 'Enter the Application ID from the Discord Developer Portal.',
    '歌曲标题和歌手必须是文本。': 'Song title and artist must be text.',
    '播放进度无效。': 'Invalid playback position.',
    'enabled 必须是布尔值。': 'enabled must be a boolean.',
    'Discord 状态只允许由本机播放器管理。': 'Discord presence can only be managed by the local player.',
    '无法更新 Discord 状态。': 'Could not update Discord presence.',
    '状态分享尚未启动': 'Presence has not started',
    '正在更新 Discord 状态…': 'Updating Discord presence…',
    '正在关闭 Discord 状态…': 'Turning off Discord presence…',
    '已关闭': 'Off',
    '语言': 'Language',
    '使用指南与快捷键': 'Guide & Shortcuts',
    '查看': 'View',
    '只转换格式': 'Convert only',
    '下载设置': 'Download settings',
    '下载来源': 'Download source',
    'yt-dlp（默认）': 'yt-dlp (default)',
    'SpotDL（元数据更完整）': 'SpotDL (fuller metadata)',
    '可以在“编辑”里手动粘贴歌词。': 'You can paste lyrics manually in Edit.',
    '这个视频无法读取：可能已删除、设为私人，或在你的地区不开放。请换一个链接。': 'This video cannot be read: it may be deleted, private, or not available in your region. Try another link.',
    '这个链接打不开，或不是支持的网站。请检查链接，或改用歌名搜索。': 'This link does not open, or the website is not supported. Check the link, or search by song name.',
    '没有找到这首歌。请检查拼写，或换成“作者 - 标题”再试。': 'No such song found. Check the spelling, or try “Artist - Title”.',
    '请输入链接或歌名。': 'Enter a link or a song name.',
    '网络连接失败，请检查网络后重试。': 'Network connection failed. Check your connection and try again.',
    '连接状态，点按查看设置': 'Connection status, open settings',
    '主导航': 'Main navigation',
    '含 .lrc': 'with .lrc',
    '在线解析与下载': 'Online Search & Download',
    '自定义封装与标签编辑': 'Custom Packaging & Tag Editor',
    '本地离线播放器': 'Offline Music Player',
    '在线解析': 'Online', '自定义': 'Custom', '曲库': 'Library',
    '选择语言': 'Language', '帮助与快捷键': 'Help & Shortcuts',
    '睡眠计时': 'Sleep timer', '不计时': 'Off', '播完这首就停': 'After this song', '还剩不到 1 分钟': 'Less than 1 minute left',
    'MusicDesk 使用帮助': 'MusicDesk Help', '关闭帮助': 'Close help', '关闭': 'Close',
    '关闭帮助': 'Close help', '在线解析与下载': 'Online Search & Download',
    '设置': 'Settings', '管理电脑服务连接、曲库访问权限和应用信息。': 'Manage computer connections, library access, and app information.',
    '电脑服务连接': 'Computer Service', '在线解析、下载和格式转换需要连接同一 Wi‑Fi 下运行的电脑端 MusicDesk。': 'Online search, downloads, and conversions require MusicDesk running on a computer on the same Wi-Fi network.',
    '曲目信息、歌词、格式转换和 SpotDL 下载使用电脑服务；yt-dlp 音频下载可由手机内置引擎执行。': 'Track details, lyrics, conversion, and SpotDL downloads use the computer service. yt-dlp audio downloads can run on the phone.',
    '曲目信息与歌词需连接电脑服务；yt-dlp 下载可在本机运行。': 'Track details and lyrics require the computer service. yt-dlp downloads can run on this device.',
    'Spotify 曲目信息需要连接电脑服务；本机 yt-dlp 支持 YouTube 链接和关键词搜索。': 'Spotify track details require the computer service. On-device yt-dlp supports YouTube links and keyword searches.',
    '下载音频（本机）': 'Download Audio (On Device)',
    '曲库与权限': 'Library & Permissions',
    '扫描只读取手机里的音频文件，也可以只添加你选择的文件夹。撤销文件夹授权后，下次启动将不再自动载入该文件夹；当前已载入的曲目会保留到本次使用结束。': 'Scanning only reads the audio files on this phone. You can also add just the folders you select. Revoked folders will no longer be restored at startup; tracks already loaded remain available until you close the app.',
    '添加音乐文件夹': 'Add Music Folder', '正在读取已授权文件夹…': 'Loading authorized folders…', '尚未授权音乐文件夹。添加文件夹后，应用会在下次打开时恢复曲库。': 'No music folders are authorized. Add a folder and the library will be restored next time.',
    '已授权 · 可在启动时恢复': 'Authorized · Restored at startup', '授权已失效 · 需要重新选择': 'Access expired · Select the folder again',
    '重新扫描': 'Rescan', '正在扫描…': 'Scanning…', '请重新授权': 'Reauthorize', '移除': 'Remove',
    '通知权限': 'Notifications', '正在检查…': 'Checking…', '已允许通知；锁屏播放控制由 Android 系统管理。': 'Notifications are enabled. Android controls lock-screen playback settings.',
    '通知已关闭；播放时可能看不到锁屏/通知栏控制。': 'Notifications are disabled. Lock-screen and notification playback controls may be hidden.',
    '管理': 'Manage', '系统应用权限': 'App Permissions', '在 Android 系统设置中查看和管理': 'View and manage permissions in Android Settings',
    '打开系统设置': 'Open System Settings', '检查更新': 'Check for Updates', '当前版本：读取中…': 'Current version: Loading…',
    '检查公开的 GitHub Release。下载和安装前都会先问你。': 'Checks public GitHub releases. You are asked before anything is downloaded or installed.',
    '下载并安装': 'Download and install', '取消更新': 'Cancel update', '打开发布页': 'Open release page',
    '请允许 MusicDesk 安装应用，返回后会自动继续。': 'Allow MusicDesk to install apps. The update goes on when you come back.',
    '正在核对安装包…': 'Checking the package…',
    '请在系统弹出的窗口里确认安装。没有看到窗口时，再点一次“下载并安装”。': 'Confirm the installation in the window from Android. If you do not see it, tap “Download and install” again.',
    '请先检查更新。': 'Check for updates first.', '已取消更新。': 'Update cancelled.', '已取消安装。': 'Installation cancelled.',
    '有歌曲正在下载或等待保存，请完成后再更新。': 'A song is being downloaded or waits to be saved. Update when that is done.',
    '没有获得安装应用的权限。也可以在发布页手动下载。': 'MusicDesk may not install apps. You can also download the update from the release page.',
    '更新失败，请检查网络后重试，或在发布页手动下载。': 'The update failed. Check the network and try again, or download it from the release page.',
    '手机空间不足，无法更新。': 'There is not enough space on the phone for the update.', '无法保存安装包。': 'The package could not be saved.',
    '下载的安装包和发布的不一致，已删除。': 'The downloaded package differs from the published one and was deleted.',
    '下载地址不可信，已停止更新。': 'The download address is not trusted. The update was stopped.',
    '安装包无法读取，已删除。': 'The package cannot be read and was deleted.',
    '这个安装包不是给当前 App 用的，已删除。调试版只能手动更新。': 'This package is not for this app and was deleted. Debug builds can only be updated by hand.',
    '安装包的签名和当前 App 不同，已删除。': 'The package is signed differently from this app and was deleted.',
    '这个安装包比当前版本旧，已删除。': 'The package is older than this version and was deleted.',
    '手机的安全设置阻止了安装。': 'The security settings of the phone blocked the installation.',
    '系统没有完成安装，请在发布页手动下载。': 'Android did not finish the installation. Download it from the release page.',
    '当前版本：': 'Current version: ', '检查失败：': 'Check failed: ', '无法读取 GitHub Release': 'Could not read GitHub release information',
    'GitHub 最新版本：': 'Latest GitHub version: ', '。请打开发布页确认是否适用于 Android。': '. Open the release page to confirm Android availability.',
    '发现新版本 ': 'A newer version is available: ', '。请在发布页确认 Android 安装包后手动下载并安装。': '. Check for an Android package on the release page, then download and install it manually.',
    '当前版本已是最新版本（': 'You are using the latest version (', '）。': ').', '正在检查 GitHub Release…': 'Checking GitHub releases…',
    '查看更新': 'View Release', '关于 MusicDesk': 'About MusicDesk', 'MusicDesk · 本地音乐播放器与曲目信息工具': 'MusicDesk · Local music player and track information tools',
    '音乐文件在本机处理；在线检索、下载和转换通过你连接的电脑服务完成。': 'Music files are processed locally. Online lookup, downloads, and conversion use your connected computer service.',
    '项目主页与更新记录': 'Project page and release notes', '使用帮助与快捷键': 'Help & Keyboard Shortcuts',
    '在线': 'Online', '设置': 'Settings',
    '在线资料、歌词、SpotDL 下载与转换可用；yt-dlp 可在手机本机下载。': 'Online track details, lyrics, SpotDL downloads, and conversion are available; yt-dlp can download on this device.',
    '请测试连接后使用在线资料和歌词。yt-dlp 下载在手机本机执行。': 'Test the connection to use online track details and lyrics. yt-dlp downloads run on this device.',
    '粘贴 Spotify、YouTube 分享链接或输入歌曲关键词，读取公开曲目信息、查看歌词、下载音频；也可将本地音频转换为其他格式。': 'Paste a Spotify or YouTube link, or search by song keywords to view public track details and lyrics or download audio. You can also convert local audio.',
    '自定义封装': 'Custom Packaging',
    '选择本地音频后可试听、裁剪头尾、修改曲目信息和封面；同步歌词可逐句校时，纯文本歌词可制作时间戳并生成 LRC。': 'Preview and trim local audio, edit track details and cover art, calibrate synced lyrics line by line, or add timestamps to plain lyrics and create an LRC file.',
    '选择歌曲或文件夹建立曲库，浏览标签、专辑封面和歌词；支持队列、收藏、播放模式与上次播放状态恢复。': 'Choose songs or a folder to build your library. Browse tags, covers, and lyrics, manage the queue and favorites, and restore the last playback state.',
    '键盘快捷键': 'Keyboard shortcuts',
    '或': 'or', '：播放 / 暂停当前页面的音频。': ': Play or pause audio on the current page.',
    '：后退 / 前进 5 秒。': ': Seek backward or forward 5 seconds.',
    '：纯文本逐句打点模式下，标记当前句并前进。': ': In plain lyric timing mode, timestamp the current line and advance.',
    '：将选中的 LRC 歌词时间设为当前播放位置。': ': Set the selected LRC line to the current playback position.',
    '输入框、歌词文本框和进度滑杆获得焦点时，快捷键不会拦截输入或滑杆操作。打点使用 M，播放暂停使用 Space / K，二者互不冲突。': 'Shortcuts are disabled while typing in fields or using the seek bar. Use M to timestamp lyrics and Space or K to play or pause.',
    '播放全部': 'Play all', '选择播放顺序': 'Choose playback order', '顺序播放': 'Play in order', '随机播放': 'Shuffle order',
    '本地曲库，随时畅听。': 'Your music library, ready to play.',
    '选择电脑中的音乐文件夹，直接解析本地 ID3 标签、专辑原画与内嵌 LRC 歌词。': 'Choose a music folder to read local ID3 tags, album artwork, and embedded LRC lyrics.',
    '本地播放列表': 'Local playlist', '粘贴链接或搜索歌名，选好格式后下载。': 'Paste a link or search a title, pick a format, then download.', '粘贴链接或搜索歌名即可下载 MP3；其他格式需要连接电脑。': 'Paste a link or search a title to download MP3. Other formats need a connected computer.', '补全标题、歌手、封面和歌词。常用项在前，其余收在“更多信息”里。': 'Fill in title, artist, cover and lyrics. Common fields come first; the rest is under “More info”.', '用“添加”导入歌曲或文件夹，离线播放、收藏和排队。': 'Use “Add” to import songs or a folder, then play offline, favorite and queue.', '下一步': 'Next', '跳过': 'Skip', '开始使用': 'Get started', '手机本机下载会把歌词直接写进 MP3；独立 .lrc 需要连接电脑。': 'Phone downloads embed lyrics directly in the MP3. A separate .lrc file needs a connected computer.', 'YouTube 暂时要求验证身份（移动网络或共享网络上常见）。请换一个 Wi‑Fi 或稍后重试，也可以连接电脑后再下载。': 'YouTube is asking for verification (common on mobile or shared networks). Try another Wi‑Fi or retry later, or connect your computer and download there.', '保存时在系统选择器里选已有文件即可覆盖，输入新名字则另存为。': 'In the system picker, choose an existing file to overwrite it, or type a new name to save a copy.', '选择文件夹': 'Choose folder', '＋ 添加': '+ Add', '选择歌曲': 'Choose songs',
    '搜索本地歌曲名/歌手...': 'Search local songs or artists...', '拖入一首或多首音乐到此处添加': 'Drop one or more audio files here to add them',
    '播放全部': 'Play all', '首': ' tracks', '歌曲': 'Songs', '歌手': 'Artists', '专辑': 'Albums', '文件夹': 'Folders', '收藏': 'Favorites', '最近添加': 'Recently added', '最近添加的范围': 'Range of recently added',
    '最近 7 天': 'Last 7 days', '最近 14 天': 'Last 14 days', '最近 30 天': 'Last 30 days', '最近 90 天': 'Last 90 days',
    '这段时间没有新添加的歌曲': 'No songs were added in this time',
    '正在播放': 'Now Playing', '歌词': 'Lyrics', '未选择歌曲': 'No track selected', '本地音乐离线播放器': 'Offline music player',
    '暂无内嵌 LRC 歌词': 'No embedded LRC lyrics', '歌词准备就绪': 'Lyrics are ready', '清空': 'Clear queue', '移除': 'Remove',
    '上一首': 'Previous track', '下一首': 'Next track', '播放': 'Play', '暂停': 'Pause',
    '顺序播放': 'In order', '随机播放': 'Shuffle',
    '曲目信息搜索': 'Track Information Search', '粘贴 Spotify / YouTube 分享链接，或搜索“作者 - 标题”及单独标题。找到后先确认歌曲，再选择下载。': 'Paste a Spotify or YouTube link, or search “Artist - Title” or a title. Check the song first, then choose to download it.',
    '分享链接或关键词': 'Link or keywords', '读取 / 搜索曲目信息': 'Read / Search Track Details',
    '下载 MP3': 'Download MP3', '歌词阅读器': 'Lyrics Reader', '搜索完成，可继续查看歌词或下载。': 'Search complete. You can view lyrics or download audio.',
    '带时间戳（同步 LRC）': 'timestamped (synced LRC)', '纯文本（无时间戳）': 'plain text (no timestamps)', '音频没有内嵌歌词': 'No lyrics are embedded in this audio', '（已修改，保存后写入）': ' (edited; written when you save)', '音频原本没有内嵌歌词，保存后写入': 'This audio had no embedded lyrics; the new lyrics are written when you save', '歌词来自 LRCLIB，保存后才会写入文件': 'Lyrics are from LRCLIB and are written to the file when you save',
    '本机下载完成，已保存音频：': 'Download complete. Audio saved on this device: ', '本机 yt-dlp 当前保存来源音频格式；MP3 转换、内嵌歌词及 SpotDL 仍由电脑服务提供。': 'On-device yt-dlp currently preserves the source audio format. MP3 conversion, embedded lyrics, and SpotDL still use the computer service.',
    '所有歌曲': 'All Songs', '播放全部（': 'Play all (', '首）': ' tracks)',
    '转换本地音频': 'Convert Local Audio', '转换引擎由 MusicDesk 自动准备；选择你拥有或有权处理的音频文件': 'MusicDesk prepares the conversion engine. Choose audio you own or are authorized to process.',
    '选择音频文件': 'Choose audio files', '导出格式': 'Output format', '保存并打包导出文件': 'Save and Export',
    '专辑封面预览': 'Album Cover Preview', '上传/更换封面': 'Upload / Change Cover',
    '歌曲标题 (Title)': 'Track Title', '歌手/作者 (Artist)': 'Artist', '专辑名称 (Album)': 'Album', '专辑歌手 (Album Artist)': 'Album Artist', '发行年份 (Year)': 'Year',
    '内嵌歌词 (LRC/Plain Lyrics)': 'Embedded Lyrics (LRC / Plain Text)', '允许追加文件名': 'Append text to filename',
    '关闭时使用“作者 - 标题”格式；开启后会把内容追加到文件名末尾。': 'When disabled, filenames use “Artist - Title”. When enabled, the text is appended to the filename.',
    '第一步：点击选择或将音乐文件拖到这里': 'Step 1: Choose or drop audio files here',
    '先点选一行歌词，再设置播放时间': 'Select a lyric line, then set its timestamp', '全部提前 0.5 秒': 'Move all earlier by 0.5 s', '全部延后 0.5 秒': 'Move all later by 0.5 s',
    '这段歌词没有时间戳。可以试听音频；校时工具需要 LRC 时间戳。': 'These lyrics have no timestamps. Preview the audio; calibration requires LRC timestamps.',
    '播放 / 暂停': 'Play / Pause', '标记当前歌词并前进': 'Timestamp current line and advance', '撤销上次标记': 'Undo last timestamp', '完成并生成 LRC': 'Finish and generate LRC',
    '音乐文件夹': 'Music folder', '尚未加载本地音乐': 'No local music loaded', '点击右上角“添加”': 'Tap Add at the top right to get started',
    'MusicDesk · 在本机运行，上传的文件不会发送到外部服务。': 'MusicDesk · Runs locally. Uploaded files are not sent to external services.',
    '曲库已就绪': 'Library ready', '正在扫描文件夹中的音频...': 'Scanning audio files in folder...', '正在播放本地歌曲': 'Playing local music',
    '搜索并填入': 'Search and Fill', '联网补全曲目信息（作者 - 标题，或只输入标题）': 'Look up track details online (Artist - Title, or title only)',
    '歌名': 'Title', '作者': 'Artist', '专辑': 'Album', '播放列表': 'Queue', '队列': 'Queue',
    '下一页': 'Next', '上一页': 'Previous', '暂无歌词': 'No lyrics available', '未检索到同步 LRC 歌词': 'No synced LRC lyrics found',
    '收藏歌曲': 'Add to favorites', '取消收藏': 'Remove from favorites', '选择歌曲或文件夹': 'Choose songs or a folder',
    '音频预览': 'Audio Preview', '裁剪音频': 'Trim Audio', '开始时间': 'Start time', '结束时间': 'End time',
    '歌词时间校准': 'Lyric Timing', '纯文本逐句打点': 'Timestamp Plain Lyrics', '选中歌词后按 T 校准时间': 'Select a lyric and press T to set its time',
    '按 M 标记当前句并自动前进': 'Press M to timestamp this line and advance', '按 Space 或 K 播放/暂停': 'Press Space or K to play or pause',
    'MusicDesk · 音乐资料与格式转换': 'MusicDesk · Music Details & Audio Conversion',
    '从分享链接查看公开曲目信息，或把你拥有使用权的音频转换成常见格式。轻量、私密，文件在本机处理。': 'Look up public track details from a shared link or convert audio you are authorized to use. Lightweight and private; files stay on this device.',
    '会按上方曲名和作者搜索音源，再写入标签并导出 MP3 或所选格式。': 'Searches for audio using the title and artist above, writes the tags, and exports MP3 or your selected format.',
    '当无法自动抓包时，可上传本地音频自行补充与修正封面、标题、歌手、专辑及歌词元数据。': 'When automatic lookup is unavailable, upload local audio to add or correct its cover, title, artist, album, and lyrics.',
    '自定义封装使用已连接电脑上的 FFmpeg 与标签写入服务。': 'Custom packaging uses FFmpeg and the tag-writing service on the connected computer.',
    '连接同一 Wi‑Fi 上运行的 MusicDesk 电脑，即可使用在线服务。': 'Connect to a MusicDesk computer on the same Wi-Fi network to use online services.',
    '连接电脑上的 MusicDesk': 'Connect to MusicDesk on your computer', '连接电脑': 'Connect Computer', '先在电脑运行': 'Start MusicDesk on your computer first',
    '电脑服务地址': 'Computer server address', '一次性配对密钥': 'One-time pairing token', '测试并保存连接': 'Test and Save Connection', '尚未连接': 'Not connected', '断开': 'Disconnect',
    '从电脑终端复制配对密钥': 'Copy the pairing token from your computer terminal',
    '首选：spotdl (完整元数据)': 'Preferred: spotdl (full metadata)', '首选：yt-dlp': 'Preferred: yt-dlp',
    '未选择本地音频时的下载工具': 'Download source when no local audio is selected', '转换并保存': 'Convert and Save',
    '导出格式 (Format)': 'Output Format', '定制标签。': 'Custom tags.', '音乐资料，': 'Music details, ', '由你整理。': 'organized your way.',
    '‹ 返回分类': '‹ Back to categories', '▶ 播放全部': '▶ Play all', '播放列表': 'Playlist', '清空': 'Clear', '标记当前句': 'Timestamp current line', '撤销上一条': 'Undo last timestamp',
    '试听会在终点暂停；拖动起点和终点可去掉头尾多余音频，导出时只保留选中片段。': 'Preview pauses at the end point. Move the handles to trim silence from either end; only the selected section is exported.',
    '选择音频并载入 LRC 歌词后，可试听并点选歌词校时。': 'Load audio and LRC lyrics to preview playback and calibrate selected lines.',
    '为纯文本逐句添加时间戳': 'Add timestamps to plain lyrics line by line', '音频试听与裁剪': 'Audio Preview & Trimming', '试听选中片段': 'Preview Selected Section',
    '裁剪起点': 'Trim start', '裁剪终点': 'Trim end', '设为当前播放位置': 'Set to current position', '将选中歌词设为当前播放时间': 'Set selected lyric to current playback time',
    '选择歌曲或导入文件夹，建立本地曲库。': 'Choose songs or import a folder to build your local library.',
    '点击右上角“选择文件夹”': 'Choose a folder above to get started', '歌词阅读器': 'Lyrics Reader', '正在加载歌词…': 'Loading lyrics…',
    '测试并保存连接': 'Test and Save Connection', '选择音频文件': 'Choose audio files', '文件夹': 'Folders', '在线播放': 'Online Playback',
    '首': 'tracks', '音乐文件夹': 'Music folder', '转换本地音频': 'Convert Local Audio',
    '0 首': '0 tracks', '▶ 播放全部': '▶ Play all', '一次性配对密钥': 'One-time pairing token',
    '专辑名称 (Album)': 'Album', '发行年份 (Year)': 'Year', '歌手/作者 (Artist)': 'Artist',
    '专辑歌手 (Album Artist)': 'Album Artist', '保存并打包导出文件': 'Save and Export', '允许追加文件名': 'Append text to filename',
    '关闭时使用“作者 - 标题.格式”；开启后会把内容追加到文件名末尾。': 'When disabled, filenames use “Artist - Title”. When enabled, the text is appended to the filename.',
    '先在电脑运行': 'Start MusicDesk on your computer first', '全部延后 0.5 秒': 'Move all later by 0.5 s', '全部提前 0.5 秒': 'Move all earlier by 0.5 s',
    '完成并生成 LRC': 'Finish and generate LRC', '定制标签。': 'Custom tags.', '导出格式': 'Output Format',
    '将选中歌词设为当前播放时间': 'Set selected lyric to current playback time', '尚未加载本地音乐': 'No local music loaded',
    '尚未连接': 'Not connected', '手动封装，': 'Package manually, ', '拖入一首或多首音乐到此处添加': 'Drop one or more audio files here to add them',
    '撤销上一条': 'Undo last timestamp', '曲库': 'Library', '未选择歌曲': 'No track selected', '本地曲库，': 'Your music library, ',
    '本地音乐离线播放器': 'Offline music player', '标记当前句': 'Timestamp current line', '歌手': 'Artists', '歌曲': 'Songs', '歌词': 'Lyrics',
    '歌词准备就绪': 'Lyrics are ready', '正在加载歌词…': 'Loading lyrics…', '清空': 'Clear queue', '由你整理。': 'organized your way.',
    '粘贴 Spotify / YouTube 分享链接，或搜索“作者 - 标题”及单独标题。找到后先确认歌曲，再选择下载。': 'Paste a Spotify or YouTube link, or search “Artist - Title” or a title. Check the song first, then choose to download it.',
    '联网补全曲目信息（作者 - 标题，或只输入标题）': 'Look up track details online (Artist - Title, or title only)',
    '裁剪终点': 'Trim end', '设为当前播放位置': 'Set to current position', '试听选中片段': 'Preview Selected Section',
    '读取 / 搜索曲目信息': 'Read / Search Track Details', '转换并保存': 'Convert and Save',
    '转换引擎由 MusicDesk 自动准备；选择你拥有或有权处理的音频文件': 'MusicDesk prepares the conversion engine. Choose audio you own or are authorized to process.',
    '连接电脑': 'Connect Computer', '选择播放顺序': 'Choose playback order', '随时畅听。': 'ready to play.',
    '随机播放': 'Shuffle order', '音乐资料，': 'Music details, ', '音频试听与裁剪': 'Audio Preview & Trimming',
    '首选：yt-dlp': 'Preferred: yt-dlp', '，再填入终端显示的地址和一次性配对密钥。手机与电脑需在同一 Wi‑Fi。': ', then enter the server address and one-time pairing token shown in the terminal. Your phone and computer must use the same Wi-Fi.',
    '：播放 / 暂停当前页面的音频。': ': Play or pause audio on this page.',
    'AI 歌词转写': 'AI lyric transcription',
    '批量下载': 'Batch download', '同时下载数量': 'Songs at the same time', '1 首（默认，最稳）': '1 (default, most reliable)', '3 首（最快）': '3 (fastest)',
    '数量越高越快，但更占网络和性能，也更容易被 YouTube 限制。遇到限流会自动降为 1 首，并在最后重试受影响的歌曲。SpotDL 最多同时 2 首。对下一次批量下载生效。':
      'More is faster, but uses more network and CPU and makes YouTube more likely to throttle you. If that happens, it drops to 1 and retries the affected songs at the end. SpotDL is limited to 2. Applies to the next batch download.',
    '可以离开应用或锁屏，下载会继续。': 'You can leave the app or lock the phone; the download continues.',
    '取消下载': 'Cancel download',
    '正在取消…': 'Cancelling…',
    '正在准备下载…': 'Preparing the download…',
    '正在转换并写入标签…': 'Converting and writing tags…',
    '已取消下载。': 'Download cancelled.',
    '已有下载正在进行或等待保存，请先处理完。': 'A download is already running or waiting to be saved. Please finish it first.',
    '系统不允许启动后台下载，请保持应用打开后重试。': 'Android refused to start the background download. Keep the app open and try again.',
    '正在逐首重试因限流失败的歌曲…': 'Retrying throttled songs one at a time…',
    'App 曾被系统结束，已自动接着下载。': 'Android closed the app, so the download went on by itself.',
    '下载这首歌时 App 多次被系统结束，已跳过。': 'Android closed the app several times during this song, so it was skipped.',
    'YouTube 开始限流，已自动改为一次下载 1 首。': 'YouTube started throttling, so songs now download one at a time.',
    'YouTube 暂时限制了下载，请稍后再试。': 'YouTube is temporarily limiting downloads. Try again later.',
    '同时下载数量必须是 1 到 3。': 'Songs at the same time must be 1 to 3.',
    '启用 AI 歌词转写（实验性）': 'Enable AI lyric transcription (experimental)',
    '对本地音频转写出歌词，当公开歌词库查不到时可以试试。首次使用会在电脑上联网下载约 500MB 的语音识别模型，之后离线可用；转写时间可能明显长于歌曲本身时长，视电脑性能而定；识别结果仅供参考，请人工核对后再保存。仅桌面端可用，手机需先连接电脑。':
      'Transcribes lyrics straight from local audio, for when the public lyrics database has nothing. The first use downloads a roughly 500MB speech-recognition model on the computer (needs internet); it works offline afterward. Transcribing can take noticeably longer than the song itself, depending on the computer; treat the result as a draft and proofread it before saving. Desktop only — the phone needs to connect to a computer first.',
    'AI 生成歌词（实验性）': 'Generate lyrics with AI (experimental)',
    '需先在设置中连接电脑才能使用 AI 歌词转写（手机不支持本地转写）。': 'Connect to a computer in Settings first to use AI lyric transcription (the phone can\'t transcribe locally).',
    '请先选择本地音频文件。': 'Please choose a local audio file first.',
    '正在使用本地 AI 模型转写歌词，首次使用需下载模型，可能需要几分钟…': 'Transcribing lyrics with the local AI model. The first use needs to download the model, which can take a few minutes…',
    'AI 歌词转写完成，请检查内容后保存。': 'AI transcription finished — please check the lyrics before saving.',
    'AI 歌词转写功能不可用（缺少依赖）。': 'AI lyric transcription is unavailable (missing dependency).',
    '未能从音频中识别出歌词，请确认音频包含人声。': 'No lyrics could be recognized from the audio — please check that it contains vocals.',
    'AI 歌词转写失败，请稍后重试。': 'AI lyric transcription failed; please try again later.',
    '所选音乐文件已失效，请重新选择。': 'The selected music file is no longer valid; please choose it again.',
  };

  Object.assign(translations, {
  "其他匹配结果": "Other matches", "搜索其他匹配结果失败。": "Could not search other matches.", "无法读取匹配结果": "Could not read the matches",
  "选择音频并载入 LRC 歌词后，可试听并点选歌词校时。": "Choose audio and load LRC lyrics to preview and click a line to adjust its timing.",
  "收藏歌曲": "Favorite song", "取消收藏": "Remove from favorites", "播放": "Play", "暂停": "Pause", "播放列表": "Playlist",
  "解析本机音频标签失败。": "Failed to read tags from this audio.",
  "音频抓取来源:": "Audio source:",
    "想让手机用这台电脑处理下载和转换：": "To let your phone use this computer for downloads and conversion:",
    "暂无内嵌歌词": "No embedded lyrics",
    "请粘贴 Spotify 的分享链接（https 开头）。": "Please paste the Spotify share link (it starts with https).",
    "已读取 Spotify 曲目信息，并按时长在 YouTube 找到对应的音频，可直接下载。": "The Spotify track info was read, and audio of the same length was found on YouTube. You can download it now.",
    "Spotify 的页面改版了，手机暂时读不到这首歌，请用“作者 - 标题”搜索。": "Spotify changed its page, so the phone cannot read this song for now. Please search by \"artist - title\".",
    "电脑服务未连通，在线功能已锁定：检查同一 Wi‑Fi、电脑 LAN 地址/端口、配对码及防火墙。": "Cannot reach the computer service, so online features stay locked. Check the Wi‑Fi, the computer’s LAN address and port, the pairing token and the firewall.",
    "播放进度": "Playback position",
    "音轨编号": "Track number",
    "碟片编号": "Disc number",
    "专辑歌手": "Album artist",
    "流派": "Genre",
    "作曲": "Composer",
    "连接后，下载、转换和歌词等任务交给电脑处理，结果传回手机；不连接也能用手机本机功能。": "When connected, downloads, conversion and lyrics run on your computer and the results come back to your phone. Without it, the phone still works on its own.",
    "已保存，未验证": "Saved, not verified",
    "所有歌词行已标记": "All lyric lines are marked",
    "请先选择音频，或搜索并填写曲名后直接封装。": "Choose an audio file first, or search and fill in the title before packaging.",
    "已断开电脑服务。": "Disconnected from the computer service.",
    "WebVTT 字幕": "WebVTT subtitles",
    "SRT 字幕": "SRT subtitles",
    "标准 LRC": "Standard LRC",
    "增强 LRC（逐词时间）": "Enhanced LRC (word timing)",
    "纯文本": "Plain text",
    "自动识别": "Auto-detect",
    "歌词来源格式": "Lyrics source format",
    "使用 YouTube 官方嵌入播放器；部分视频因版权、地区或禁止嵌入设置可能无法试听。": "Uses the official YouTube embedded player. Some videos cannot be previewed because of copyright, region or embedding settings.",
    "手机 yt-dlp 备用搜索": "Phone yt-dlp fallback search",
    "yt-dlp 备用搜索": "yt-dlp fallback search",
    "手机 yt-dlp 搜索": "Phone yt-dlp search",
    "手机 yt-dlp": "Phone yt-dlp",
    "手机直连 MusicBrainz": "Phone → MusicBrainz",
    "MusicBrainz 关键词搜索": "MusicBrainz keyword search",
    "无法恢复上次的曲库，请重新选择文件夹或歌曲。": "Could not restore the last library. Choose folders or songs again.",
    "无法恢复上次的音乐文件，请重新选择文件夹或歌曲。": "Could not restore the last music files. Choose folders or songs again.",
    "上次的音乐文件暂时无法访问，请重新选择文件夹或歌曲。": "The last music files are not accessible right now. Choose folders or songs again.",
    "歌曲已添加；标签解析库未加载，播放仍可用，但无法读取封面和内嵌歌词。": "Songs added. The tag reader did not load, so playback works but covers and embedded lyrics cannot be read.",
    "手机端返回了无法读取的曲目信息。": "The phone returned track info that could not be read.",
    "MusicBrainz 返回了无法读取的曲目信息。": "MusicBrainz returned track info that could not be read.",
    "LRCLIB 返回了无法读取的歌词。": "LRCLIB returned lyrics that could not be read.",
    "解析元数据失败": "Failed to read metadata",
    "下载失败": "Download failed",
    "转换失败": "Conversion failed",
    "读取失败": "Read failed",
    "定制封装失败": "Packaging failed",
    "搜索曲目信息失败": "Track info search failed",
    "正在搜索公开曲目信息…": "Searching public track info…",
    "已根据关键词补全信息，请检查后导出。": "Filled in from your keywords. Review it, then export.",
    "未知": "Unknown",
    "未知标题": "Unknown title",
    "未知歌手": "Unknown artist",
    "未知艺人": "Unknown artist",
    "未知专辑": "Unknown album",
    "未知曲目": "Unknown track",
    "搜索本地歌名/歌手...": "Search local songs or artists…",
    "压缩包里没有 LRC，因为未找到这首歌的歌词。": "The ZIP has no LRC because no lyrics were found for this song.",
    "公开歌词库中没有找到这首歌的歌词。": "No lyrics for this song were found in the public lyrics library.",
    "音频没有内嵌歌词，正在尝试从 LRCLIB 获取…": "No embedded lyrics. Trying LRCLIB…",
    "未找到歌词，将不嵌入歌词": "No lyrics found; none will be embedded",
    "未检索到歌词": "No lyrics found",
    "启动。": "to start it.",
    "在电脑上双击": "On your computer, double-click",
    "关闭当前窗口，改用": "Close this window and start with",
    "暂停试听": "Pause preview",
    "YouTube 歌曲试听": "YouTube song preview",
    "在浏览器试听": "Preview in browser",
    "YouTube 试听": "YouTube preview",
    "在 YouTube 打开": "Open on YouTube",
    "无法试听音频。": "Cannot preview the audio.",
    "追加内容，例如：Live": "Extra text, e.g. Live",
    "文件不能超过 150 MB。": "File must be 150 MB or smaller.",
    "音频预听与裁剪": "Audio preview and trim",
    "电脑连接": "Computer connection",
    "手机配对": "Phone pairing",
    "选择或读取音乐文件失败。": "Failed to choose or read music files.",
    "选择音乐文件失败。": "Failed to choose music files.",
    "打开文件夹选择窗口失败。": "Could not open the folder picker.",
    "打开音乐文件选择窗口失败。": "Could not open the music file picker.",
    "正在检索并载入 LRC 歌词…": "Searching and loading LRC lyrics…",
    "播放全部方式": "Play all as",
    "播放队列": "Play queue",
    "收起播放列表": "Collapse play queue",
    "向下拖动收起播放列表": "Drag down to collapse the play queue",
    "此功能已锁定。请先连接电脑上的 MusicDesk 服务，确认 API 匹配后再使用。": "This feature is locked. Connect to the MusicDesk service on your computer and confirm the API matches first.",
    "这些歌曲已在播放列表中": "These songs are already in the playlist",
    "正在 Android 设备本机转换…": "Converting on this Android device…",
    "正在本机转换…": "Converting on this device…",
    "正在读取并解析音频标签元数据...": "Reading and parsing audio tag metadata…",
    "连接电脑以处理设置": "Connect computer to use these settings",
    "已读取内部资料。您可以更改上述内容后点击导出。": "Embedded info loaded. Edit anything above, then export.",
    "密钥每次启动都会变化，只在你信任的家庭或办公 Wi‑Fi 中使用。": "The token changes on every start. Use it only on a home or office Wi‑Fi you trust.",
    "MusicBrainz 没有匹配结果，已自动改用手机 yt-dlp 搜索。": "MusicBrainz had no match, so the phone searched with yt-dlp instead.",
    "MusicBrainz 没有匹配结果，已自动改用 yt-dlp 搜索；下载将使用该结果链接。": "MusicBrainz had no match, so yt-dlp searched instead. The download will use that result’s link.",
    "文件夹中没有新的支持格式音频，请选择包含音乐的文件夹。": "No new supported audio in that folder. Choose a folder that contains music.",
    "文件夹中没有新的支持格式音频": "No new supported audio in the folder",
    "已导入文件夹": "Imported folder",
    "（空歌词行）": "(empty lyric line)",
    "待标记": "To mark",
    "可以粘贴 LRC 格式或纯文本歌词...": "Paste LRC or plain-text lyrics…",
    "正在使用手机内置 yt-dlp 下载并转换为 MP3…": "Downloading with the phone’s built-in yt-dlp and converting to MP3…",
    "无法读取所选音频": "Could not read the selected audio",
    "窗口会显示“Phone server address”和“One-run pairing token”。": "The window shows “Phone server address” and “One-run pairing token”.",
    "窗口里会显示“Phone server address”和“One-run pairing token”。": "The window shows “Phone server address” and “One-run pairing token”.",
    "手机和电脑连同一个 Wi‑Fi，把它们填在下面。": "Put both devices on the same Wi‑Fi and enter them below.",
    "在手机 MusicDesk 的“设置 → 电脑连接”里填入。": "Enter them in MusicDesk on your phone under Settings → Computer connection.",
    "暂无分类内容": "Nothing in this category",
    "播放列表为空": "The playlist is empty",
    "配对密钥格式不正确，请从电脑终端完整复制。": "The pairing token looks wrong. Copy it in full from the computer terminal.",
    "配对密钥无效或已过期；功能已锁定，请重新连接。": "The pairing token is invalid or expired. Features are locked; reconnect.",
    "信息已读取。": "Info loaded.",
    "音乐文件": "Music files",
    "正在本机写入音频标签…": "Writing audio tags on this device…",
    "所选格式、比特率或独立 LRC 下载需要连接电脑服务。请在设置中心连接电脑后重试。": "The chosen format, bitrate or standalone LRC needs the computer service. Connect your computer in Settings and try again.",
    "SpotDL 来源与在线标签搜索": "SpotDL source and online tag search",
    "WAV、FLAC、AAC 等所有格式和比特率": "All formats and bitrates, including WAV, FLAC and AAC",
    "歌词下载与格式转换": "Lyrics download and format conversion",
    "连接电脑后可用": "Available once connected",
    "正在搜索音源并封装标签，请稍候...": "Searching for a source and packaging tags…",
    "请输入“作者 - 标题”或歌曲标题。": "Enter “Artist - Title” or a song title.",
    "没有选择受支持的音乐文件。": "No supported music files were chosen.",
    "已嵌入普通歌词（来源无时间戳）": "Plain lyrics embedded (source has no timestamps)",
    "已嵌入同步 LRC 歌词": "Synced LRC lyrics embedded",
    "正在发送音频到电脑读取标签…": "Sending audio to the computer to read tags…",
    "正在发送到电脑封装并回传文件，请稍候…": "Sending to the computer for packaging; the file will come back shortly…",
    "正在发送到电脑转换…": "Sending to the computer for conversion…",
    "封装区一次处理一个音频文件，已选取第一个文件。": "Only one audio file is processed at a time; the first file was chosen.",
    "已载入纯文本歌词（无时间戳）；点击“保存并打包导出文件”即可内嵌。": "Plain-text lyrics loaded (no timestamps). Tap “Save and Export” to embed them.",
    "已从 LRCLIB 载入同步 LRC；点击“保存并打包导出文件”即可内嵌。": "Synced LRC loaded from LRCLIB. Tap “Save and Export” to embed it.",
    "单曲循环": "Repeat one",
    "列表循环": "Repeat all",
    "循环：关": "Repeat: off", "随机播放：开": "Shuffle: on", "随机播放：关": "Shuffle: off",
    "无法读取所选音乐文件，请重新授权后重试。": "Could not read the chosen music file. Grant access again and retry.",
    "退出逐句打点": "Exit line-by-line marking",
    "正在打包并写回标签元数据，请稍候...": "Packaging and writing tag metadata…",
    "浏览器需要重新授权访问上次的音乐文件；请点击“选择文件夹”或“选择歌曲”。": "The browser needs permission again to open the last music files. Choose a folder or songs again.",
    "已从所选音频读取标签。可以修改后本机封装。": "Tags read from the chosen audio. Edit them, then package on this device.",
    "电脑服务无法访问；在线功能已锁定。请确认电脑服务运行中且手机和电脑在同一 Wi‑Fi。": "The computer service cannot be reached, so online features are locked. Make sure it is running and both devices are on the same Wi‑Fi.",
    "已选歌曲": "Selected songs",
    "请拖入 MP3、M4A、FLAC、WAV 或 OGG 音频文件。": "Drop an MP3, M4A, FLAC, WAV or OGG audio file.",
    "没有找到支持的音频；可拖入 MP3、M4A、FLAC、WAV 或 OGG": "No supported audio found. Drop an MP3, M4A, FLAC, WAV or OGG file.",
    "正在读取…": "Reading…",
    "我的收藏": "My favorites",
    "未连接": "Not connected",
    "已连接": "Connected",
    "正在整理曲库…": "Organizing library…",
    "正在从文件夹读取音频…": "Reading audio from the folder…",
    "请输入电脑终端显示的 http://IP:端口 地址。": "Enter the http://IP:port address shown in the computer terminal.",
    "Spotify 链接，或 作者 - 标题 / 标题": "Spotify link, or Artist - Title / Title",
    "封面": "Cover",
    "正在测试电脑服务…": "Testing the computer service…",
    "MusicBrainz 曲目信息、LRCLIB 歌词和 yt-dlp 下载可由手机联网使用。": "Your phone can use MusicBrainz track info, LRCLIB lyrics and yt-dlp downloads over the internet.",
    "MusicBrainz 曲目信息已载入，可继续检索歌词或下载。": "MusicBrainz track info loaded. You can look up lyrics or download next.",
    "已由手机 yt-dlp 读取曲目信息，可直接下载音频。": "Track info read by the phone’s yt-dlp. You can download the audio now.",
    "电脑端 API 版本或功能不匹配；请更新电脑端 MusicDesk 后再连接。功能已保持锁定。": "The computer’s API version or features do not match. Update MusicDesk on the computer, then reconnect. Features stay locked.",
    "本机 yt-dlp 下载后会转换为 MP3，并写入可用的曲目信息与封面标签。": "Phone yt-dlp downloads are converted to MP3 with any available track info and cover tags.",
    "电脑服务拒绝了连接。": "The computer service refused the connection.",
    "这段歌词没有时间戳。选择音频后，可以开启逐句打点模式。": "These lyrics have no timestamps. Choose audio, then turn on line-by-line marking.",
    "无法读取所选文件夹，请检查浏览器文件访问权限。": "Could not read the chosen folder. Check the browser’s file access permission.",
    "已填 0 项": "0 filled"
  });

  Object.assign(translations, {
    '全选': 'Select all',
    '已下载': 'Downloaded',
    '全不选': 'Select none',
    '播放列表': 'Playlist',
    '下载所选': 'Download selected',
    '正在读取播放列表…': 'Reading playlist…',
    '手机最多读取 Spotify 列表的前 100 首；如果列表更长，请在电脑上下载完整列表。': 'The phone reads at most the first 100 songs of a Spotify list. If the list is longer, use a computer to download all of it.',
    '无法连接 Spotify，请检查网络后重试。': 'Could not reach Spotify. Check the network and try again.',
    'Spotify 的页面改版了，手机暂时读不到这个列表，请在电脑上下载。': 'Spotify changed its page, so the phone cannot read this list for now. Please download it on a computer.',
    '在 YouTube 上没有找到这首歌。': 'This song was not found on YouTube.',
    '更改': 'Change', '请先选择保存文件夹。': 'Please choose a folder first.', '没有选择保存文件夹。': 'No folder was chosen.',
    '这个文件夹不允许保存文件，请换一个。': 'Files cannot be saved in this folder. Please choose another one.',
    '无法打开文件夹选择器。': 'Could not open the folder picker.',
    '保存文件夹的权限已失效，请重新选择文件夹。': 'Access to the folder was withdrawn. Please choose the folder again.',
    '无法写入保存文件夹，请检查剩余空间，或重新选择文件夹。': 'Could not write to the folder. Check the free space, or choose the folder again.',
    '播放列表链接无效。': 'Invalid playlist link.',
    '批量任务不存在或已过期。': 'The batch job does not exist or has expired.',
    '播放列表读取任务不存在或已过期。': 'The playlist listing job does not exist or has expired.',
    '压缩包下载失败。': 'Failed to download the ZIP.',
    '没有成功下载任何曲目。': 'No tracks were downloaded successfully.',
    '无法开始批量下载。': 'Could not start the batch download.',
    '读取播放列表失败。': 'Failed to read the playlist.',
    '批量任务状态读取失败。': 'Failed to read the batch job status.',
    '请输入有效的播放列表链接。': 'Please enter a valid playlist link.',
    'YouTube 更新了验证方式，当前的 yt-dlp 版本无法处理。请更新 MusicDesk 后重试。':
      'YouTube changed its verification and this yt-dlp version cannot handle it. Update MusicDesk and try again.',
    'YouTube 下载需要 Deno 或 Node.js 来处理 JavaScript 验证。请更新便携版，或在电脑安装 Deno/Node.js 后重启 MusicDesk。':
      'YouTube downloads need Deno or Node.js for JavaScript verification. Update the portable build, or install Deno/Node.js and restart MusicDesk.',
    '批量下载目前支持 YouTube / YouTube Music 的播放列表链接，以及 Spotify 播放列表/专辑链接（https）。':
      'Batch download currently supports YouTube/YouTube Music playlist links, as well as Spotify playlist/album links (https).',
    '请粘贴 Spotify 播放列表或专辑链接（地址里包含 /playlist/ 或 /album/）。':
      'Please paste a Spotify playlist or album link (the address contains /playlist/ or /album/).',
    '没有读取到可下载的曲目（Spotify 播放列表/专辑可能是私有的或不存在）。':
      'No downloadable tracks were found (the Spotify playlist/album may be private or may not exist).',
    '解析 Spotify 曲目信息失败。': 'Failed to parse the Spotify track information.',
    '没有读取到可下载的曲目（Spotify 播放列表/专辑可能是私有的或为空）。':
      'No downloadable tracks were found (the Spotify playlist/album may be private or empty).',
  });
  Object.assign(translations, {
    '没有找到歌词，音频已正常保存。': 'No lyrics were found. The audio was saved normally.',
    '显示歌词译文（双语歌词）': 'Show lyric translations (bilingual lyrics)',
    '添加译文（可选）': 'Add translation (optional)',
    '每行一句译文，按顺序对应带时间戳的歌词；点击后会在每句歌词下插入同一时间戳的译文行。': 'One translated line per row, matched in order to the timestamped lyrics. Each translation is inserted under its line with the same timestamp.',
    '第一句译文\n第二句译文\n…': 'First translated line\nSecond translated line\n…',
    '合并译文到歌词': 'Merge translation into lyrics',
    '请先在上面填入带时间戳的 LRC 歌词。': 'Enter timestamped LRC lyrics above first.',
    '请先填入译文。': 'Enter the translation first.',
  });
  Object.assign(translations, {
    '先放些音乐进来': 'Add some music to start', '选择音乐文件夹': 'Choose a music folder', '下载歌曲': 'Download songs',
    '选一个文件夹，里面的歌会全部加入曲库。文件留在原来的位置，不会上传。': 'Choose a folder and every song in it joins your library. The files stay where they are and are not uploaded.',
    '正在读取曲库…': 'Loading your library…',
    '贴上链接，或输入歌名': 'Paste a link, or type a song title', '链接或歌名': 'Link or song title', '查找': 'Find',
    '歌曲、专辑和播放列表都可以，支持 Spotify 和 YouTube 链接。': 'Songs, albums and playlists all work, from Spotify or YouTube.',
    '打开曲库': 'Open library', '保存到': 'Save to', '已加入曲库。': 'Added to your library.',
    '已加入曲库。没有找到歌词，所以没有保存 .lrc 文件。': 'Added to your library. No lyrics were found, so no .lrc file was saved.',
    '设置自动保存在这台设备上。独立的 .lrc 会放在歌曲旁边。': 'Settings are saved on this device. A separate .lrc goes next to the song.',
    '无法写入保存文件夹，请在下载页更改保存位置。': 'Cannot write to the save folder. Change it on the Download page.',
    '只有电脑的独立窗口可以直接存入曲库。': 'Only the desktop window can save straight to the library.',
    '下载选项': 'Download options', '下载工具': 'Download tool', '自动（推荐）': 'Automatic (recommended)', 'SpotDL 优先': 'SpotDL first',
    '音质（kbps）': 'Quality (kbps)', '省空间 128': 'Small 128', '标准 192': 'Standard 192', '较高 256': 'High 256', '最高 320': 'Best 320',
    '自动会先用 yt-dlp，找不到时再换 SpotDL。YouTube 链接只用 yt-dlp。': 'Automatic tries yt-dlp first, then SpotDL. YouTube links always use yt-dlp.',
    'MP3 哪里都能播。FLAC 和 WAV 文件更大，但音质不会比来源更好。': 'MP3 plays everywhere. FLAC and WAV files are larger, but no better than the source.',
    '正在下载，完成后会自动补上封面和歌词…': 'Downloading. The cover and lyrics are added at the end…',
    '悬浮歌词': 'Floating lyrics', '播放控制': 'Player controls', '音量': 'Volume', '查看正在播放': 'Show what is playing',
    '锁定歌词': 'Lock lyrics',
    '解锁歌词': 'Unlock lyrics',
    '关闭悬浮歌词': 'Close floating lyrics',
    '在其他窗口上面显示歌词': 'Show lyrics above other windows',
    '显示内容': 'Show',
    '当前句和翻译': 'Current line and translation',
    '当前句和下一句': 'Current and next line',
    '只有当前句': 'Current line only',
    '字号': 'Text size',
    '文字颜色': 'Text colour',
    '绿色': 'Green',
    '白色': 'White',
    '黄色': 'Yellow',
    '蓝色': 'Blue',
    '底色深浅': 'Background darkness',
    '拖动歌词可以移动，点一下会出现按钮。锁定后点击会穿过歌词，要在播放器里解锁。暂停时自动隐藏。':
      'Drag the lyrics to move them; click them for buttons. When locked, clicks pass through and you unlock them in the player. They hide while music is paused.',
    '悬浮歌词目前只支持 Windows。': 'Floating lyrics are only available on Windows.',
    '悬浮歌词窗口没有响应。': 'The floating lyrics window did not respond.',
  });
  Object.assign(translations, {
    '音效': 'Sound effects',
    '启用均衡器（音乐播放器）': 'Enable equalizer (music player)',
    '预设': 'Preset',
    '原声': 'Flat',
    '低音增强': 'Bass boost',
    '人声突出': 'Vocal',
    '高音增强': 'Treble boost',
    '柔和': 'Soft',
    '自定义': 'Custom',
    '只对播放器里的歌曲生效；调节后立即听到效果。': 'Applies to songs in the player only; changes are heard immediately.',
    '声音': 'Sound', '手机与分享': 'Phone and sharing', '关于': 'About', '设置分组': 'Settings groups',
    '清空曲库': 'Clear library', '清空曲库（不会删除文件）': 'Clear the library (files are kept)',
    '清空曲库？电脑上的文件不会删除。': 'Clear the library? The files on your computer are kept.',
    '当前环境不支持均衡器。': 'The equalizer is not supported here.',
    '播放被打断时': 'When playback is interrupted',
    '来电响铃时': 'While the phone rings',
    '其他声音播放时': 'While another app plays',
    '继续播放': 'Keep playing',
    '降低音量': 'Lower the volume',
    '接听电话后一定会暂停，挂断后自动继续。': 'An answered call always pauses the music; it goes on when the call ends.',
    '没有“电话”权限，手机静音时认不出普通来电。可以在系统设置里允许；MusicDesk 不读取号码和通话记录。': 'Without the Phone permission, ordinary calls go unnoticed while the phone is muted. You can allow it in the system settings; MusicDesk does not read numbers or the call log.',
  });
  const reverse = new Map(Object.entries(translations).map(([zh, en]) => [en, zh]));
  const protectedSelectors = 'script,style,textarea,input,select,[contenteditable="true"],#lrcContainer,#localLrcContainer,#customLyricsPreview,.track-list,.queue-sheet,#hiddenSongsList,#findMusicList,.result-info,#nowTitle,#nowArtist,#miniTitle,#miniArtist,#title,#artist';
  const mobileNames = {
    online: { zh: '在线解析与下载', en: 'Online' },
    custom: { zh: '自定义封装与标签编辑', en: 'Custom' },
    local: { zh: '本地离线播放器', en: 'Library' },
    settings: { zh: '设置', en: 'Settings' },
  };
  let language = 'zh';

  function lookup(value, lang) {
    const trimmed = value.trim();
    if (!trimmed) return value;
    const count = trimmed.match(/^(\d+)\s*(首|tracks?)$/i);
    if (count) return value.replace(trimmed, lang === 'en' ? `${count[1]} tracks` : `${count[1]} 首`);
    const phrases = lang === 'en'
      ? [['。请打开发布页确认是否适用于 Android。', '. Open the release page to confirm Android availability.'], ['。请在发布页确认 Android 安装包后手动下载并安装。', '. Check for an Android package on the release page, then download and install it manually.']]
      : [['. Open the release page to confirm Android availability.', '。请打开发布页确认是否适用于 Android。'], ['. Check for an Android package on the release page, then download and install it manually.', '。请在发布页确认 Android 安装包后手动下载并安装。']];
    for (const [source, target] of phrases) {
      if (trimmed.includes(source)) return value.replace(trimmed, trimmed.replace(source, target));
    }
    const patterns = [
      [/^正在下载更新… (\d+)%$/, 'Downloading the update… $1%', /^Downloading the update… (\d+)%$/, '正在下载更新… $1%'],
      [/^发现新版本 (\S+)（(\d+) MB）。歌曲、收藏和设置都会保留，安装时音乐会停。$/, 'Version $1 is available ($2 MB). Songs, favorites and settings are kept; the music stops while it installs.',
       /^Version (\S+) is available \((\d+) MB\)\. Songs, favorites and settings are kept; the music stops while it installs\.$/, '发现新版本 $1（$2 MB）。歌曲、收藏和设置都会保留，安装时音乐会停。'],
      [/^发现新版本 (\S+)。这个版本不能在 App 里安装，请打开发布页下载。$/, 'Version $1 is available, but it cannot be installed from here. Download it from the release page.',
       /^Version (\S+) is available, but it cannot be installed from here\. Download it from the release page\.$/, '发现新版本 $1。这个版本不能在 App 里安装，请打开发布页下载。'],
      [/^无法打开悬浮歌词窗口：(.+)$/, 'Could not open the floating lyrics window: $1', /^Could not open the floating lyrics window: (.+)$/, '无法打开悬浮歌词窗口：$1'],
      [/^(\d+) 分钟后停止$/, 'In $1 minutes', /^In (\d+) minutes$/, '$1 分钟后停止'],
      [/^还剩 (\d+) 分钟$/, '$1 minutes left', /^(\d+) minutes left$/, '还剩 $1 分钟'],
      [/^歌词来源：(LRCLIB|YouTube Music)$/, 'Lyrics from $1'],
      [/^已连接电脑服务：(\S+?)。解析、歌词、下载、转换和封装任务由电脑处理，结果回传到手机。$/, 'Connected to computer service: $1. Lookup, lyrics, download, conversion, and packaging run on the computer and the results are sent back to the phone.',
       /^Connected to computer service: (\S+?)\. Lookup, lyrics, download, conversion, and packaging run on the computer and the results are sent back to the phone\.$/, '已连接电脑服务：$1。解析、歌词、下载、转换和封装任务由电脑处理，结果回传到手机。'],
      [/^已保存电脑地址 (\S+?)，但现在没有连上，歌曲由手机直接下载。连上后，查找、下载和转换会交给电脑。$/, 'Saved computer address $1, but it is not connected now, so your phone downloads the songs. Once connected, the computer does the searching, downloading and converting.',
       /^Saved computer address (\S+?), but it is not connected now, so your phone downloads the songs\. Once connected, the computer does the searching, downloading and converting\.$/, '已保存电脑地址 $1，但现在没有连上，歌曲由手机直接下载。连上后，查找、下载和转换会交给电脑。'],
      [/^已隐藏“(.*)”。可以在“设置 → 曲库与权限”里恢复。$/, 'Hidden: “$1”. You can restore it in Settings → Library & Permissions.',
       /^Hidden: “(.*)”\. You can restore it in Settings → Library & Permissions\.$/, '已隐藏“$1”。可以在“设置 → 曲库与权限”里恢复。'],
      [/^已选 (\d+) 个文件夹，共 (\d+) 首$/, '$1 folders selected, $2 songs', /^(\d+) folders selected, (\d+) songs$/, '已选 $1 个文件夹，共 $2 首'],
      [/^发现新的音乐文件夹“(.*)”，已加入曲库$/, 'New music folder “$1” added to the library'],
      [/^发现 (\d+) 个新的音乐文件夹，已加入曲库$/, '$1 new music folders added to the library'],
      [/^已隐藏 (\d+) 首。可以在“设置 → 曲库与权限”里恢复。$/, 'Hidden: $1 songs. You can restore them in Settings → Library & Permissions.'],
      [/^已隐藏的歌曲（(\d+) 首）$/, 'Hidden songs ($1)', /^Hidden songs \((\d+)\)$/, '已隐藏的歌曲（$1 首）'],
      [/^共 (\d+) 首，逐首保存为 MP3$/, '$1 tracks, saved one by one as MP3'],
      [/^保存到“(.*)”$/, 'Saving to “$1”'],
      [/^完成：成功 (\d+) 首，失败 (\d+) 首。已保存到“(.*)”。$/, 'Done: $1 succeeded, $2 failed. Saved to “$3”.'],
      [/^批量下载已中断，已完成 (\d+) 首：(.*)$/, 'The batch stopped after $1 tracks: $2'],
      [/^共 (\d+) 首，逐首存入曲库$/, '$1 tracks, each saved to your library.'],
      [/^已取消，已有 (\d+) 首存入曲库。$/, 'Cancelled. $1 already saved to your library.'],
      [/^完成：(\d+) 首已存入曲库，失败 (\d+) 首。$/, 'Done: $1 saved to your library, $2 failed.'],
      [/^共 (\d+) 首，最后打包成一个 ZIP$/, '$1 tracks, packed into one ZIP at the end.'],
      [/^下载所选（(\d+)）$/, 'Download selected ($1)'],
      [/^已完成 (\d+) \/ (\d+)，正在处理 (\d+) 首：(.*)$/, '$1 / $2 done, working on $3: $4'],
      [/^已完成 (\d+) \/ (\d+)$/, '$1 / $2 done'],
      [/^正在下载 (\d+)%$/, 'Downloading $1%'],
      [/^其中 (\d+) 首已经下载过，没有勾选。需要重新下载时再勾选。$/, '$1 of them were downloaded before and are not selected. Select them to download again.'],
      [/^已下载，但时长不符（歌单 ([\d:]+)，下载到 ([\d:]+)），可能是其他版本，请试听确认。$/, 'Downloaded, but the length differs (playlist $1, downloaded $2). It may be another version, so please listen to check.'],
      [/^正在读取播放列表…（已等待 (\d+) 秒）$/, 'Reading playlist… (waited $1s so far)'],
      [/^正在读取播放列表…（已等待 (\d+) 秒，Spotify 播放列表\/专辑可能需要几分钟）$/, 'Reading playlist… (waited $1s so far — a Spotify playlist/album can take a few minutes)'],
      [/^已取消，已完成 (\d+) 首。$/, 'Cancelled. $1 tracks finished.'],
      [/^完成：成功 (\d+) 首，失败 (\d+) 首。正在保存压缩包…$/, 'Done: $1 succeeded, $2 failed. Saving the ZIP…'],
      [/^完成：成功 (\d+) 首，失败 (\d+) 首。压缩包已开始下载，请在浏览器的下载列表查看进度。$/, 'Done: $1 succeeded, $2 failed. The ZIP download has started; check your browser’s downloads for progress.'],
      [/^已合并 (\d+) 行译文。$/, 'Merged $1 translated lines.'],
      [/^已合并 (\d+) 行译文（歌词 (\d+) 行，译文 (\d+) 行，数量不一致，请检查对应关系）。$/, 'Merged $1 translated lines (lyrics: $2 lines, translation: $3 lines — the counts differ, please check the pairing).'],
      [/^(\d+) 首歌曲$/, '$1 songs'],
      [/^其他匹配结果（(\d+)）$/, 'Other matches ($1)'],
      [/^不是这首？看其他结果（(\d+)）$/, 'Not this one? See other matches ($1)'],
      [/^例如：3 或 3\/12$/, 'e.g. 3 or 3/12'],
      [/^例如：(.+)$/, 'e.g. $1'],
      [/^MusicBrainz 搜索失败（(.+)）；yt-dlp 备用搜索也失败（(.+)）。$/, 'MusicBrainz search failed ($1); the yt-dlp fallback search also failed ($2).'],
      [/^AI 歌词转写失败：(.+)$/, 'AI lyric transcription failed: $1'],
      [/^导出成功，已保存为 (.+)$/, 'Exported and saved as $1'],
      [/^本机封装完成，已保存为 (.+)$/, 'Packaged on this device and saved as $1'],
      [/^转换完成，已保存为 (.+)$/, 'Conversion finished and saved as $1'],
      [/^播放列表（(\d+) 首）$/, 'Playlist ($1 tracks)'],
      [/^文件夹导入完成：曲库共 (\d+) 首（达到单次导入上限）$/, 'Folder imported: $1 tracks in the library (single-import limit reached)'],
      [/^文件夹导入完成：曲库共 (\d+) 首$/, 'Folder imported: $1 tracks in the library'],
      [/^曲库已就绪，共 (\d+) 首歌曲。已达到单次导入上限。$/, 'Library ready: $1 songs. The single-import limit was reached.'],
      [/^曲库已就绪，共 (\d+) 首歌曲。$/, 'Library ready: $1 songs.'],
      [/^正在载入曲库…已处理 (\d+) 首$/, 'Loading library… $1 processed'],
      [/^正在导入歌曲：已加入 (\d+) 首$/, 'Importing songs: $1 added'],
      [/^已添加 (\d+) 首；可继续拖入音乐$/, '$1 added. You can keep dropping music.'],
      [/^已添加 (\d+) 首；关闭后会记住这次选择$/, '$1 added. This choice is remembered after you close the app.'],
      [/^已选择：(.+)$/, 'Selected: $1'],
      [/^已标记 (\d+) \/ (\d+) 句。播放到每句开始处，按空格或点击“标记当前句”。$/, '$1 / $2 lines marked. Play to the start of each line, then press Space or tap “Timestamp current line”.'],
      [/^标记第 (\d+) 行（空格）$/, 'Mark line $1 (Space)'],
      [/^本机下载完成，已保存音频：(.+?)；(.+)$/, 'Downloaded on this device and saved: $1; $2'],
      [/^下载完成，已保存到你选择的位置：(.+?)(?:；(.+))?$/, 'Download finished and saved to the place you chose: $1'],
      [/^下载完成！已自动装载至线上播放器试听。\s*(.*)$/, 'Download finished! Loaded into the online player for preview. $1'],
      [/^下载完成！音频与 LRC 已打包为 ZIP。\s*(.*)$/, 'Download finished! Audio and LRC are packed in a ZIP. $1'],
      [/^已读取音频标签，但未能补全歌词：(.+)$/, 'Audio tags read, but lyrics could not be filled in: $1'],
      [/^内嵌歌词：(.+?) · (.+?)(（已修改，保存后写入）)?$/, 'Embedded lyrics: $1 · $2$3', /^Embedded lyrics: (.+?) · (.+?)( \(edited; written when you save\))?$/, '内嵌歌词：$1 · $2'],
      [/^正在按优先级 \((.+)\) 下载音频并自动内嵌 LRC 歌词，请稍候\.\.\.$/, 'Downloading audio by priority ($1) and embedding LRC lyrics…'],
      [/^(.+)，需要连接电脑$/, '$1, needs a connected computer'],
      [/^已选 (\d+) 首$/, '$1 selected', /^(\d+) selected$/, '已选 $1 首'],
      [/^下一首播放：(.+)$/, 'Playing next: $1'],
      [/^接下来播放这 (\d+) 首$/, 'Playing these $1 next'],
      [/^从列表移除这 (\d+) 首？文件不会删除。$/, 'Remove these $1 songs from the list? The files stay.'],
      [/^更多操作：(.+)$/, 'More actions: $1'],
      [/^已填 (\d+) 项$/, '$1 filled', /^(\d+) filled$/, '已填 $1 项'],
      [/^(\d+) 行$/, '$1 lines', /^(\d+) lines$/, '$1 行'],
      [/^已连接：(\S+)$/, 'Connected: $1', /^Connected: (\S+)$/, '已连接：$1'],
      [/^已保存：(\S+?)（点按钮测试连接）$/, 'Saved: $1 (tap the button to test the connection)', /^Saved: (\S+?) \(tap the button to test the connection\)$/, '已保存：$1（点按钮测试连接）'],
    ];
    for (const [zhRe, enText, enRe, zhText] of patterns) {
      const re = lang === 'en' ? zhRe : enRe;
      if (!re) continue;
      if (re.test(trimmed)) {
        let out = lang === 'en'
          ? trimmed.replace(re, (...match) => enText.replace(/\$(\d)/g, (_, n) => lookup(match[Number(n)] || '', lang)))
          : trimmed.replace(re, zhText);
        // Messages built from several parts ("saved X; <status>") can carry a Chinese tail.
        const firstCjk = lang === 'en' ? out.search(/[\u4e00-\u9fff]/) : -1;
        if (firstCjk >= 0) {
          const tail = out.slice(firstCjk).split('；').map(part => lookup(part, lang)).join('; ');
          out = out.slice(0, firstCjk) + tail;
        }
        return value.replace(trimmed, out);
      }
    }
    const translated = lang === 'en' ? translations[trimmed] : reverse.get(trimmed);
    if (translated !== undefined) return value.replace(trimmed, translated);
    const prefixes = lang === 'en'
      ? [['当前版本：', 'Current version: '], ['检查失败：', 'Check failed: '], ['GitHub 最新版本：', 'Latest GitHub version: '], ['发现新版本 ', 'A newer version is available: '], ['当前版本已是最新版本：', 'You are using the latest version: '], ['已连接：', 'Connected: '], ['已保存：', 'Saved: ']]
      : [['Current version: ', '当前版本：'], ['Check failed: ', '检查失败：'], ['Latest GitHub version: ', 'GitHub 最新版本：'], ['A newer version is available: ', '发现新版本 '], ['You are using the latest version: ', '当前版本已是最新版本：'], ['Connected: ', '已连接：'], ['Saved: ', '已保存：']];
    const prefix = prefixes.find(([source]) => trimmed.startsWith(source));
    return prefix ? value.replace(trimmed, prefix[1] + trimmed.slice(prefix[0].length)) : value;
  }

  window.translateUi = value => lookup(String(value), language);

  function translateTextNode(node) {
    const parent = node.parentElement;
    if (!parent || (parent.closest(protectedSelectors) && !parent.closest('.ui-text'))) return;
    const translated = lookup(node.nodeValue, language);
    if (translated !== node.nodeValue) node.nodeValue = translated;
  }

  function translateTree(root) {
    if (!root) return;
    if (root.nodeType === Node.TEXT_NODE) {
      translateTextNode(root);
      return;
    }
    if (root.nodeType !== Node.ELEMENT_NODE) return;
    const protectedAttributeSelectors = 'script,style,[contenteditable="true"],#lrcContainer,#localLrcContainer,#customLyricsPreview,.track-list,.result-info,#nowTitle,#nowArtist,#miniTitle,#miniArtist,#title,#artist';
    const translateAttributes = element => {
      if (element.matches(protectedAttributeSelectors)) return;
      for (const attribute of ['placeholder', 'title', 'aria-label', 'alt']) {
        const value = element.getAttribute(attribute);
        if (value) element.setAttribute(attribute, lookup(value, language));
      }
    };
    translateAttributes(root);
    if (root.matches(protectedSelectors)) return;
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    while (walker.nextNode()) translateTextNode(walker.currentNode);
    root.querySelectorAll('[placeholder],[title],[aria-label],[alt]').forEach(element => {
      translateAttributes(element);
    });
  }

  function updateMobileTabLabel(tabName) {
    const label = document.getElementById('mobileTabLabel');
    if (label) label.textContent = mobileNames[tabName]?.[language] || mobileNames.online[language];
  }
  window.updateMobileTabLabel = updateMobileTabLabel;

  function applyLanguage(nextLanguage) {
    language = nextLanguage === 'en' ? 'en' : 'zh';
    document.documentElement.lang = language === 'en' ? 'en' : 'zh-CN';
    const select = document.getElementById('languageSelect');
    if (select) select.value = language;
    try { localStorage.setItem('musicdesk-language', language); } catch (_) {}
    translateTree(document.body);
    const active = document.querySelector('.tab-btn.active');
    const index = active ? [...document.querySelectorAll('.tab-btn')].indexOf(active) : 0;
    updateMobileTabLabel(['online', 'custom', 'local', 'settings'][Math.max(index, 0)]);
  }

  document.addEventListener('DOMContentLoaded', () => {
    try { language = localStorage.getItem('musicdesk-language') === 'en' ? 'en' : 'zh'; } catch (_) {}
    document.getElementById('languageSelect')?.addEventListener('change', event => applyLanguage(event.target.value));
    document.getElementById('navMobileBtn')?.addEventListener('click', () => {
      const tabs = document.getElementById('navTabs');
      const open = tabs.classList.toggle('mobile-open');
      document.getElementById('navMobileBtn').setAttribute('aria-expanded', String(open));
    });
    document.addEventListener('click', event => {
      const actions = document.getElementById('headerActions');
      const tabs = document.getElementById('navTabs');
      if (actions && tabs && !actions.contains(event.target)) {
        tabs.classList.remove('mobile-open');
        document.getElementById('navMobileBtn')?.setAttribute('aria-expanded', 'false');
      }
    });
    document.addEventListener('keydown', event => {
      if (event.key === 'Escape') {
        document.getElementById('navTabs')?.classList.remove('mobile-open');
        document.getElementById('navMobileBtn')?.setAttribute('aria-expanded', 'false');
      }
    });
    applyLanguage(language);
    const observer = new MutationObserver(records => {
      for (const record of records) {
        if (record.type === 'characterData') translateTextNode(record.target);
        else record.addedNodes.forEach(translateTree);
      }
    });
    observer.observe(document.body, { subtree: true, childList: true, characterData: true });
  });
})();
