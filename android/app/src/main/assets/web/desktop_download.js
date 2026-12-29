// Desktop and browser download page: one box for songs, albums and playlists, and the choices
// folded away under it. Reuses the page's own controls; Android keeps its page and its sheet.
// Loads after desktop_shell.js, which decides whether this is the desktop layout.
(() => {
  if (!document.body.classList.contains('desktop-app')) return;

  $('share').placeholder = '贴上链接，或输入歌名';
  $('share').setAttribute('aria-label', '链接或歌名');
  $('lookupBtn').textContent = '查找';
  $('downloadHint').textContent = '歌曲、专辑和播放列表都可以，支持 Spotify 和 YouTube 链接。';
  $('lookup').after($('downloadHint'));

  // Say what a choice is for first, and the technical name second.
  CHIP_GROUPS.enginePriority.label = option => option.value === 'ytdlp' ? '自动（推荐）' : 'SpotDL 优先';
  CHIP_GROUPS.downloadBitrate.label = option => ({128: '省空间 128', 192: '标准 192', 256: '较高 256', 320: '最高 320'})[option.value];
  $('engineLabel').textContent = '下载工具';
  $('bitrateLabel').firstChild.textContent = '音质（kbps）';

  $('batchTools').append($('batchStart'));  // Above the list: under a long one it was out of sight.

  const options = document.createElement('details');
  options.id = 'downloadOptions';
  options.className = 'download-options';
  const summary = document.createElement('summary');
  const name = document.createElement('span');
  name.textContent = '下载选项';
  summary.append(name, $('downloadSettingsSummary'));
  const panel = $('downloadSettingsPanel');
  options.append(summary, panel);
  document.querySelector('.online-main').append(options);

  const note = text => {
    const line = document.createElement('p');
    line.className = 'setting-note';
    line.textContent = text;
    return line;
  };
  $('engineChips').after(note('自动会先用 yt-dlp，找不到时再换 SpotDL。YouTube 链接只用 yt-dlp。'));
  $('formatChips').after(note('MP3 哪里都能播。FLAC 和 WAV 文件更大，但音质不会比来源更好。'));
  // It is a download choice, so it belongs with the others and not on the settings page.
  panel.insertBefore($('batchParallelRow'), $('sidecarLrcNote'));
  panel.insertBefore($('batchParallelNote'), $('sidecarLrcNote'));
  $('batchParallelCard').remove();
  updateOnlineDownloadLabel();

  // Only the native window decides where files go; a browser uses its own downloads folder.
  if (!window.musicDeskSavedSettings) return;
  $('downloadSavedNote').textContent = '设置自动保存在这台设备上。独立的 .lrc 会放在歌曲旁边。';
  const row = document.createElement('div');
  row.className = 'save-folder';
  const label = document.createElement('span');
  label.textContent = '保存到';
  const folder = document.createElement('span');
  folder.className = 'save-folder-path';
  const change = document.createElement('button');
  change.type = 'button';
  change.className = 'lrc-btn';
  change.textContent = '更改';
  const problem = document.createElement('p');
  problem.className = 'status';
  problem.setAttribute('role', 'status');
  row.append(label, folder, change);
  document.querySelector('.online-main').append(row, problem);
  const api = () => window.pywebview.api;
  const show = path => { folder.textContent = path; folder.title = path; };
  const start = () => api().load_save_folder().then(show);
  if (window.pywebview && window.pywebview.api) start();
  else window.addEventListener('pywebviewready', start, {once: true});
  change.addEventListener('click', async () => {
    const result = await api().choose_save_folder();
    show(result.folder);
    problem.textContent = result.error;
    markSavedSongs();  // An open list may hold songs that the new folder has already.
  });
})();
