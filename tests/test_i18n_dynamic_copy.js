// English mode must translate the status/error sentences the page builds at runtime,
// including those shown in areas the DOM translator skips (lyrics, track lists).
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const listeners = {};
const sandbox = {
  window: {},
  document: {
    addEventListener: (name, fn) => { listeners[name] = fn; },
    getElementById: () => null, querySelector: () => null, querySelectorAll: () => [],
    documentElement: {}, body: null,
  },
  localStorage: { getItem: () => 'en', setItem: () => {} },
  MutationObserver: class { observe() {} },
  Node: {}, NodeFilter: {},
};
new Function('window', 'document', 'localStorage', 'MutationObserver', 'Node', 'NodeFilter',
  fs.readFileSync(path.join(__dirname, '..', 'i18n.js'), 'utf8'))(
  sandbox.window, sandbox.document, sandbox.localStorage, sandbox.MutationObserver, sandbox.Node, sandbox.NodeFilter);
listeners.DOMContentLoaded();
const t = sandbox.window.translateUi;
assert.equal(typeof t, 'function');

const cjk = /[一-鿿]/;
const samples = [
  '最近添加', '最近添加的范围', '最近 7 天', '最近 14 天', '最近 30 天', '最近 90 天', '这段时间没有新添加的歌曲',
  '检查公开的 GitHub Release。下载和安装前都会先问你。', '下载并安装', '取消更新', '打开发布页', '正在下载更新… 35%', '正在核对安装包…',
  '发现新版本 v0.5.0（47 MB）。歌曲、收藏和设置都会保留，安装时音乐会停。', '发现新版本 v0.5.0。这个版本不能在 App 里安装，请打开发布页下载。',
  '请允许 MusicDesk 安装应用，返回后会自动继续。', '请在系统弹出的窗口里确认安装。没有看到窗口时，再点一次“下载并安装”。',
  '下载地址不可信，已停止更新。', '下载的安装包和发布的不一致，已删除。', '安装包无法读取，已删除。', '安装包的签名和当前 App 不同，已删除。', '已取消安装。', '已取消更新。', '手机的安全设置阻止了安装。', '手机空间不足，无法更新。', '无法保存安装包。', '更新失败，请检查网络后重试，或在发布页手动下载。', '有歌曲正在下载或等待保存，请完成后再更新。', '没有获得安装应用的权限。也可以在发布页手动下载。', '系统没有完成安装，请在发布页手动下载。', '请先检查更新。', '这个安装包不是给当前 App 用的，已删除。调试版只能手动更新。', '这个安装包比当前版本旧，已删除。',
  '下一首播放', '选择多首', '播放所选', '退出多选', '全选', '取消全选', '已选 3 首', '下一首播放：Song', '接下来播放这 3 首',
  '从列表移除这 3 首？文件不会删除。',
  '随机播放：开', '随机播放：关', '循环：关', '列表循环', '单曲循环',
  '睡眠计时', '不计时', '15 分钟后停止', '播完这首就停', '还剩 24 分钟', '还剩不到 1 分钟',
  '无法打开悬浮歌词窗口：timeout', '悬浮歌词窗口没有响应。', '解锁歌词', '关闭悬浮歌词',
  '歌词来源：LRCLIB', '歌词来源：YouTube Music', '没有找到歌词，音频已正常保存。',
  '暂无内嵌歌词', '正在检索并载入 LRC 歌词…', '公开歌词库中没有找到这首歌的歌词。', '可以在“编辑”里手动粘贴歌词。',
  '音频没有内嵌歌词，正在尝试从 LRCLIB 获取…', '未知标题', '未知歌手', '未知专辑', '（空歌词行）', '待标记',
  '已选 3 个文件夹，共 408 首', '发现新的音乐文件夹“Song”，已加入曲库', '发现 3 个新的音乐文件夹，已加入曲库',
  '扫描手机里的音乐', '先不扫描', '停用', '扫描', '存储卡', '手机根目录', '正在查找手机里的音乐…', '手机里没有找到音频文件。',
  '暂时读不到手机的音频清单，请稍后再试。', '没有读取音频的权限，无法查找。你可以在系统设置里允许，或者用“添加 → 选择文件夹”手动添加。',
  '勾选要放进曲库的文件夹。没有勾选的以后也不会出现，文件不会被删除。', '找出手机里的歌，再由你选择要显示的文件夹。',
  '先找出手机里已有的歌，再由你选择哪些文件夹要显示。也可以以后在“添加”里再扫描。',
  '已开启：新歌会自动出现，没有勾选的文件夹不会显示。', '没有读取音频的权限，新歌不会自动出现。',
  '后台播放', '使用旧的播放方式', '只有播放不正常时才需要打开。旧方式更占内存，锁屏后较容易被系统关闭，也没有睡眠计时。切换时会停止播放。',
  '已隐藏 3 首。可以在“设置 → 曲库与权限”里恢复。', '无法保存这次更改，有些歌没有隐藏。',
  '从曲库隐藏', '从列表移除', '全部恢复', '恢复', '已隐藏的歌曲（3 首）', '已隐藏“Song”。可以在“设置 → 曲库与权限”里恢复。',
  '无法保存这次更改，歌曲没有隐藏。', '无法保存这次更改，请重试。',
  '暂无分类内容', '播放列表为空', '电脑连接', '手机配对', '已连接', '未连接', '已保存，未验证',
  '导出成功，已保存为 a.mp3', '播放列表（12 首）', '曲库已就绪，共 5 首歌曲。', '文件夹导入完成：曲库共 5 首',
  'AI 歌词转写失败：Connection timed out',
  '已添加 3 首；可继续拖入音乐', '已选择：a.mp3', '本机封装完成，已保存为 a.mp3', '转换完成，已保存为 a.wav',
  '已标记 2 / 9 句。播放到每句开始处，按空格或点击“标记当前句”。',
  '本机下载完成，已保存音频：a.mp3；已嵌入同步 LRC 歌词',
  'YouTube 暂时要求验证身份（移动网络或共享网络上常见）。请换一个 Wi‑Fi 或稍后重试，也可以连接电脑后再下载。',
  '其他匹配结果', '共 3 首，逐首存入曲库', '已取消，已有 2 首存入曲库。', '完成：3 首已存入曲库，失败 1 首。', '其他匹配结果（3）', '不是这首？看其他结果（3）', '正在下载，完成后会自动补上封面和歌词…',
  '目前仅支持 Windows 桌面端，并需要 Discord 桌面版正在运行。',
  '开启后可向 Discord 分享播放状态；歌曲名称和歌手可单独控制。可见范围由 Discord 隐私设置决定，MusicDesk 不会上传音频或本地文件路径。',
  '关闭后仍会显示 MusicDesk 正在播放，但不发送歌名和歌手。专辑封面目前只保存在本机，不会上传到 Discord。',
  '歌曲信息已隐藏',
  '分享歌曲名称与歌手',
  '已连接并正在分享播放状态', '已连接；歌曲已暂停', '无法连接 Discord；请确认 Discord 桌面版已开启',
  'Discord 连接中断；正在尝试重连', '请先输入有效的 Discord 应用程序 ID。',
  '手机本机下载会把歌词直接写进 MP3；独立 .lrc 需要连接电脑。', '解析本机音频标签失败。',
  '正在读取播放列表…（已等待 6 秒）', '正在读取播放列表…（已等待 12 秒，Spotify 播放列表/专辑可能需要几分钟）', '播放列表读取任务不存在或已过期。',
  '共 50 首，最后打包成一个 ZIP', '已完成 12 / 50，正在处理 2 首：YOASOBI - Idol、Ado - Show', '已完成 12 / 50',
  '共 12 首，逐首保存为 MP3', '保存到“Music/MusicDesk”', '完成：成功 3 首，失败 2 首。已保存到“Music”。',
  '批量下载已中断，已完成 3 首：No space', '更改', '已下载', '其中 12 首已经下载过，没有勾选。需要重新下载时再勾选。', '手机最多读取 Spotify 列表的前 100 首；如果列表更长，请在电脑上下载完整列表。',
  '无法连接 Spotify，请检查网络后重试。', 'Spotify 的页面改版了，手机暂时读不到这个列表，请在电脑上下载。', '在 YouTube 上没有找到这首歌。', '请先选择保存文件夹。',
  '没有选择保存文件夹。', '这个文件夹不允许保存文件，请换一个。', '无法打开文件夹选择器。', '保存文件夹的权限已失效，请重新选择文件夹。',
  '无法写入保存文件夹，请检查剩余空间，或重新选择文件夹。', '正在下载 45%', '正在取消…', '正在准备下载…', '正在转换并写入标签…', '已取消下载。', '已有下载正在进行或等待保存，请先处理完。',
  '系统不允许启动后台下载，请保持应用打开后重试。', '可以离开应用或锁屏，下载会继续。', '取消下载',
  '同时下载数量', '1 首（默认，最稳）', '3 首（最快）', '正在逐首重试因限流失败的歌曲…',
  'App 曾被系统结束，已自动接着下载。', '下载这首歌时 App 多次被系统结束，已跳过。',
  'YouTube 开始限流，已自动改为一次下载 1 首。', 'YouTube 暂时限制了下载，请稍后再试。',
  '已下载，但时长不符（歌单 2:46，下载到 4:26），可能是其他版本，请试听确认。',
  '完成：成功 3 首，失败 2 首。压缩包已开始下载，请在浏览器的下载列表查看进度。',
];
for (const sample of samples) {
  const out = t(sample);
  assert.ok(!cjk.test(out), `still Chinese: ${sample} -> ${out}`);
}
// The page translator skips menus, because a menu can hold the user's own text. One with our words
// needs the ui-text class, or it stays Chinese in English mode.
const page = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
let menus = 0;
for (const [, attributes, content] of page.matchAll(/<select\b([^>]*)>([\s\S]*?)<\/select>/g)) {
  const id = attributes.match(/id="([^"]+)"/)[1];
  if (id === 'languageSelect' || /\bhidden\b/.test(attributes) || !cjk.test(content)) continue;
  menus++;
  assert.match(attributes, /class="[^"]*\bui-text\b/, `${id} is never translated`);
  for (const [, option, text] of content.matchAll(/<option\b([^>]*)>([^<]*)/g)) {
    assert.ok(!cjk.test(t(text)), `still Chinese: ${id}: ${text}`);
    if (cjk.test(text)) assert.match(option, /value="/, `${id}: translating ${text} would change its value`);
  }
}
assert.ok(menus >= 8, `only ${menus} menus found`);
assert.equal(t('例如：3 或 3/12'), 'e.g. 3 or 3/12');
// The app answers the page in Chinese, so the page has to know every reason an update can fail with.
const updater = fs.readFileSync(path.join(__dirname, '..', 'android/app/src/main/java/com/musicdesk/android/AppUpdater.java'), 'utf8')
  + fs.readFileSync(path.join(__dirname, '..', 'android/app/src/main/java/com/musicdesk/android/UpdateFile.java'), 'utf8');
const texts = Object.fromEntries([...fs.readFileSync(path.join(__dirname, '..', 'android/app/src/main/res/values/strings.xml'), 'utf8')
  .matchAll(/<string name="(\w+)"[^>]*>([^<]*)</g)].map(match => [match[1], match[2].replace('%d', '403')]));
const reasons = new Set([...updater.matchAll(/R\.string\.(\w+)/g)].map(match => match[1]));
assert.ok(reasons.size >= 15, `only ${reasons.size} update messages found`);
for (const name of reasons) {
  for (const text of [texts[name], `检查失败：${texts[name]}`]) assert.ok(!cjk.test(t(text)), `still Chinese: ${name}: ${t(text)}`);
}
assert.equal(t('检查失败：无法连接 GitHub'), 'Check failed: Could not reach GitHub');
assert.equal(t('检查失败：无法读取 GitHub Release'), 'Check failed: Could not read GitHub release information');
console.log('dynamic i18n checks passed');
