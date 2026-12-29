// Floating lyrics for the desktop window: works out the line, desktop/floating_lyrics.py draws it.
// Settings are kept by Python because the desktop window starts with empty web storage every time.
let floatingLyrics = null;
let floatingLyricsShown = '';
let floatingLyricsHideTimer = 0;

function floatingLyricsLine(lines, time, mode, track) {
  let index = -1;
  while (index + 1 < lines.length && time >= lines[index + 1].time) index++;
  if (index < 0) return [[track.title, track.artist].filter(Boolean).join(' - '), ''];
  const second = mode === 'translation' ? lines[index].tr.join(' ')
    : mode === 'next' && lines[index + 1] ? lines[index + 1].text : '';
  return [lines[index].text, second];
}

function floatingLyricsApi() { return window.pywebview && window.pywebview.api; }

function syncFloatingLyrics() {
  if (!floatingLyrics || !floatingLyrics.enabled) return;
  const player = $('localAudioPlayer');
  const track = localTracks[currentTrackIdx];
  if (!track || player.paused) {
    // Changing songs pauses for a moment; hiding at once would make the lyrics blink.
    if (floatingLyricsShown && !floatingLyricsHideTimer) floatingLyricsHideTimer = setTimeout(() => {
      floatingLyricsHideTimer = 0;
      if (localTracks[currentTrackIdx] && !$('localAudioPlayer').paused) return;
      floatingLyricsShown = '';
      floatingLyricsApi().hide_floating_lyrics();
    }, 800);
    return;
  }
  const line = floatingLyricsLine(parsedLocalLyrics, player.currentTime, floatingLyrics.mode, track);
  const key = JSON.stringify(line);
  if (key === floatingLyricsShown) return;
  floatingLyricsShown = key;
  const labels = {previous: ui('上一首'), toggle: ui('暂停'), next: ui('下一首'), lock: ui('锁定歌词'), close: ui('关闭悬浮歌词')};
  floatingLyricsApi().show_floating_lyrics(line[0], line[1], labels).then(error => {
    if (!error) return;
    changeFloatingLyrics({enabled: false});
    $('floatingLyricsStatus').textContent = ui(error);
  });
}

function changeFloatingLyrics(changes) {
  Object.assign(floatingLyrics, changes);
  $('floatingLyricsStatus').textContent = '';
  renderFloatingLyricsControls();
  floatingLyricsShown = '';
  // The window has to know it is switched on before it is given a line.
  floatingLyricsApi().update_floating_lyrics(changes).then(syncFloatingLyrics);
}

function renderFloatingLyricsControls() {
  $('floatingLyricsToggle').checked = floatingLyrics.enabled;
  $('floatingLyricsMode').value = floatingLyrics.mode;
  $('floatingLyricsSize').value = floatingLyrics.size;
  $('floatingLyricsColor').value = floatingLyrics.color;
  $('floatingLyricsBack').value = floatingLyrics.back;
  $('floatingLyricsBtn').classList.toggle('active', floatingLyrics.enabled);
  $('floatingLyricsBtn').setAttribute('aria-pressed', floatingLyrics.enabled);
  $('floatingLyricsLockBtn').hidden = !floatingLyrics.enabled;
  $('floatingLyricsLockBtn').textContent = ui(floatingLyrics.locked ? '解锁歌词' : '锁定歌词');
}

window.onFloatingLyricsCommand = command => {
  if (command === 'previous') $('previousTrackBtn').click();
  else if (command === 'toggle') $('togglePlaybackBtn').click();
  else if (command === 'next') $('nextTrackBtn').click();
  else if (command === 'lock') changeFloatingLyrics({locked: true});
  else if (command === 'close') changeFloatingLyrics({enabled: false});
};

function startFloatingLyrics() {
  const api = floatingLyricsApi();
  if (!api || !api.load_floating_lyrics) return;
  api.load_floating_lyrics().then(settings => {
    if (!settings) return;
    floatingLyrics = settings;
    $('floatingLyricsBar').hidden = false;
    $('floatingLyricsCard').hidden = false;
    renderFloatingLyricsControls();
    $('floatingLyricsBtn').addEventListener('click', () => changeFloatingLyrics({enabled: !floatingLyrics.enabled}));
    $('floatingLyricsLockBtn').addEventListener('click', () => changeFloatingLyrics({locked: !floatingLyrics.locked}));
    $('floatingLyricsToggle').addEventListener('change', event => changeFloatingLyrics({enabled: event.target.checked}));
    $('floatingLyricsMode').addEventListener('change', event => changeFloatingLyrics({mode: event.target.value}));
    $('floatingLyricsColor').addEventListener('change', event => changeFloatingLyrics({color: event.target.value}));
    $('floatingLyricsSize').addEventListener('input', event => changeFloatingLyrics({size: Number(event.target.value)}));
    $('floatingLyricsBack').addEventListener('input', event => changeFloatingLyrics({back: Number(event.target.value)}));
    ['timeupdate', 'play', 'pause', 'seeked', 'emptied'].forEach(type =>
      $('localAudioPlayer').addEventListener(type, syncFloatingLyrics));
    syncFloatingLyrics();
  });
}
if (floatingLyricsApi()) startFloatingLyrics();
else window.addEventListener('pywebviewready', startFloatingLyrics, {once: true});
