// Android: find the music on the phone and let the user choose which folders belong in the library.
// Folders that are not ticked are remembered by the app (PhoneFolders.java) and never come back.

let foundFolders = [];
let findMusicFromLibrary = false;

function openFindMusic() {
  foundFolders = [];
  $('findMusicBackdrop').hidden = false;
  showFindMusic('正在查找手机里的音乐…');
  $('findMusicCancel').focus();
  AndroidMusic.setQueueOpen(true);  // the back button then calls closeQueue()
  AndroidMusic.findMusicFolders();
}

function closeFindMusic() {
  $('findMusicBackdrop').hidden = true;
  AndroidMusic.setQueueOpen(false);
  if (!findMusicFromLibrary) return;
  findMusicFromLibrary = false;
  AndroidMusic.openNativeTab('local');
}

/** The native library (NativeShell.java) opens this from its own menu, and gets the user back afterwards. */
window.findMusicIfAsked = () => {
  if (!AndroidMusic.takeFindMusic || !AndroidMusic.takeFindMusic()) return;
  findMusicFromLibrary = true;
  openFindMusic();
};

/** @param {string} body what is going on; the list and the buttons follow from what was found */
function showFindMusic(body, denied = false) {
  $('findMusicText').textContent = body;
  $('findMusicSettings').hidden = !denied;
  $('findMusicList').hidden = $('findMusicTotal').hidden = $('findMusicDone').hidden = !foundFolders.length;
}

const folderLabel = path => {
  const [, storage, inside] = path.match(/^([^:]*):(.*)$/) || [null, 'primary', path];
  const top = storage.toLowerCase() === 'primary' ? '' : ui('存储卡');
  return [top, inside].filter(Boolean).join('/') || ui('手机根目录');
};

window.onAndroidMusicFolders = (folders, allowed) => {
  if ($('findMusicBackdrop').hidden) return;
  foundFolders = folders || [];
  refreshMusicScanSettings();
  if (!allowed) { showFindMusic('没有读取音频的权限，无法查找。你可以在系统设置里允许，或者用“添加 → 选择文件夹”手动添加。', true); return; }
  if (!foundFolders.length) { showFindMusic(folders ? '手机里没有找到音频文件。' : '暂时读不到手机的音频清单，请稍后再试。'); return; }
  // Music first; what is probably not music stays together at the end.
  foundFolders.sort((a, b) => Number(b.shown) - Number(a.shown) || b.songs - a.songs);
  $('findMusicList').innerHTML = foundFolders.map((folder, index) => `<label class="find-music-row">
    <input type="checkbox" data-index="${index}"${folder.shown ? ' checked' : ''}>
    <span class="find-music-name">${escapeHTML(folderLabel(folder.path))}</span>
    <span class="find-music-count ui-text">${folder.songs} 首</span></label>`).join('');
  showFindMusic('勾选要放进曲库的文件夹。没有勾选的以后也不会出现，文件不会被删除。');
  showFindMusicTotal();
};

function showFindMusicTotal() {
  const chosen = foundFolders.filter(folder => folder.shown);
  $('findMusicTotal').textContent = `已选 ${chosen.length} 个文件夹，共 ${chosen.reduce((sum, folder) => sum + folder.songs, 0)} 首`;
}

function saveFoundFolders() {
  const choices = Object.fromEntries(foundFolders.map(folder => [folder.path, !!folder.shown]));
  if (AndroidMusic.chooseMusicFolders(JSON.stringify(choices)) !== 'true') {
    $('findMusicTotal').textContent = '无法保存这次更改，请重试。';
    return;
  }
  closeFindMusic();
  refreshMusicScanSettings();
}

window.onAndroidNewMusicFolders = names => showLibraryMessage(names.length === 1
  ? `发现新的音乐文件夹“${names[0]}”，已加入曲库` : `发现 ${names.length} 个新的音乐文件夹，已加入曲库`);

function refreshMusicScanSettings() {
  const scan = JSON.parse(AndroidMusic.getMusicScan());
  $('musicScanStatus').textContent = !scan.on ? '找出手机里的歌，再由你选择要显示的文件夹。'
    : scan.allowed ? '已开启：新歌会自动出现，没有勾选的文件夹不会显示。' : '没有读取音频的权限，新歌不会自动出现。';
  $('musicScanChoose').textContent = scan.on ? '选择文件夹' : '扫描';
  $('musicScanStop').hidden = !scan.on;
}

if (window.AndroidMusic && AndroidMusic.findMusicFolders) {
  $('findMusicBtn').hidden = $('musicScanRow').hidden = false;
  $('findMusicBtn').addEventListener('click', openFindMusic);
  $('musicScanChoose').addEventListener('click', openFindMusic);
  $('musicScanStop').addEventListener('click', () => {
    const stopped = AndroidMusic.stopMusicScan() === 'true';
    refreshMusicScanSettings();
    if (!stopped) $('musicScanStatus').textContent = '无法保存这次更改，请重试。';
  });
  $('findMusicList').addEventListener('change', event => {
    foundFolders[event.target.dataset.index].shown = event.target.checked;
    showFindMusicTotal();
  });
  $('findMusicDone').addEventListener('click', saveFoundFolders);
  $('findMusicCancel').addEventListener('click', closeFindMusic);
  $('findMusicSettings').addEventListener('click', () => { closeFindMusic(); AndroidMusic.openAppSettings(); });
  document.addEventListener('keydown', event => { if (event.key === 'Escape' && !$('findMusicBackdrop').hidden) closeFindMusic(); });
  refreshMusicScanSettings();
  window.findMusicIfAsked();
}
