// Desktop and browser layout: a side menu, and a player bar that stays on every page.
// Moves the player's existing controls into the bar instead of adding a second set, so there is
// still one button per action. The Android app keeps its own layout: nothing here runs there.
// Loads after player.js, which adds the android-app class and owns the controls.
(() => {
  if (document.body.classList.contains('android-app')) return;
  document.body.classList.add('desktop-app');

  // Real order, not CSS order, so the keyboard follows what is on screen.
  const nav = $('navTabs');
  nav.prepend(nav.querySelector('[data-tab="local"]'));

  const icon = path => `<svg viewBox="0 0 24 24" aria-hidden="true">${path}</svg>`;
  $('previousTrackBtn').innerHTML = icon('<path d="M19 5 9 12l10 7zM5 5v14"/>');
  $('nextTrackBtn').innerHTML = icon('<path d="m5 5 10 7-10 7zM19 5v14"/>');
  $('openQueueBtn').innerHTML = icon('<path d="M4 6h16M4 12h9M4 18h9M17 12v7l4-3.500z"/>');
  // An icon like its neighbours: at the smallest window size the words pushed the song title out.
  const floating = $('floatingLyricsBtn');
  floating.innerHTML = icon('<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 15h10"/>');
  floating.classList.add('bar-icon');
  floating.setAttribute('aria-label', ui('悬浮歌词'));
  floating.title = ui('悬浮歌词');

  const controls = document.querySelector('.player-controls');
  $('barTrack').append($('miniCover'), $('miniPlayerOpen'), $('favoriteTrackBtn'));
  $('barSide').prepend($('floatingLyricsBar'));
  $('playerBar').insertBefore(controls, $('barSide'));
  $('playerBar').hidden = false;

  const player = $('localAudioPlayer');
  const showPlayer = view => { switchTab('local'); setPlayerContentView(view); };
  const open = $('miniPlayerOpen');
  open.setAttribute('role', 'button');
  open.tabIndex = 0;
  open.title = ui('查看正在播放');
  open.addEventListener('keydown', event => {
    if (event.key !== 'Enter' && event.key !== ' ') return;
    event.preventDefault();
    event.stopPropagation();  // Space also plays and pauses.
    open.click();
  });
  $('barLyricsBtn').addEventListener('click', () => {
    const shown = $('tab-local').classList.contains('active') && androidContentView === 'lyrics';
    showPlayer(shown ? 'song' : 'lyrics');
  });

  let saved = null;
  try { saved = localStorage.getItem('musicdesk-volume'); } catch (_) {}
  const volume = saved === null || !(Number(saved) >= 0 && Number(saved) <= 100) ? 100 : Number(saved);
  $('volumeRange').value = volume;
  player.volume = volume / 100;
  $('volumeRange').addEventListener('input', event => { player.volume = Number(event.target.value) / 100; });
  // On release only: every write also goes to the settings file of the desktop window.
  $('volumeRange').addEventListener('change', event => {
    try { localStorage.setItem('musicdesk-volume', event.target.value); } catch (_) {}
  });

  // The music now has controls on the pages that have previews, so only one of them plays at a time.
  const previews = [$('audioPlayer'), $('customAudioPreview')];
  previews.forEach(preview => preview.addEventListener('play', () => player.pause()));
  player.addEventListener('play', () => previews.forEach(preview => preview.pause()));

  // The page translator skips the song title, so its empty state is written again here.
  document.addEventListener('DOMContentLoaded', updateMiniPlayer);  // i18n.js picks the language first.
  $('languageSelect').addEventListener('change', updateMiniPlayer);

  document.addEventListener('keydown', event => {
    if (event.key === 'Escape' && !$('queueBackdrop').hidden) closeQueue();
  });
})();
