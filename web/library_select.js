// Choosing songs in the library: "play next" and selecting several songs at once.
// A long press starts selecting, as in photo and file apps; the song menu starts it too, because a
// long press cannot be seen and a mouse has none. Loads after player.js, which draws the rows.

const LONG_PRESS_MS = 450;  // Android's own menu for a long press comes a little later
const LONG_PRESS_SLOP = 10;
let selectedTracks = null;  // a Set in the order of choosing, or null while not selecting

/** The given songs come right after the current one. Songs that are in the queue already move there. */
function playNext(tracks) {
  const current = localTracks[currentTrackIdx];
  const songs = tracks.filter(track => track !== current);
  if (!current) { playOnly(songs); return; }
  if (!songs.length) return;
  const move = queue => {
    const rest = queue.filter(track => !songs.includes(track));
    rest.splice(rest.indexOf(current) + 1, 0, ...songs);
    return rest;
  };
  const order = getPlaybackOrder();
  playbackQueue = move(playbackQueue.length ? playbackQueue : localTracks);
  playbackOrder = move(order);
  queueChanged();
  showLibraryMessage(songs.length === 1 ? `下一首播放：${songs[0].title}` : `接下来播放这 ${songs.length} 首`);
}

/** The queue becomes just these songs. Shuffle and repeat stay as they are. */
function playOnly(tracks) {
  if (!tracks.length) return;
  playbackQueue = tracks.slice();
  const first = isShuffling() ? tracks[Math.floor(Math.random() * tracks.length)] : tracks[0];
  updatePlaybackOrder(first);
  playLocalTrack(localTracks.indexOf(first), true);
  queueChanged();
}

function queueChanged() {
  if (!$('queueBackdrop').hidden) renderQueue();
  syncPlayerControls();
  persistAndroidPlayback(true);
  syncAndroidMediaSession(true);  // the native player picks the next song by itself
}

/** False only when the phone could not save it; the song then stays, as with the song menu. */
function hideForGood(track) {
  if (!canHideTrack(track)) return true;
  if (AndroidMusic.hideSong(track.contentUri) !== 'true') return false;
  hiddenTrackKeys.add(track.contentUri);
  return true;
}

function removeTracks(chosen) {
  const tracks = chosen.filter(hideForGood);
  const hidden = tracks.filter(canHideTrack).length;
  if (hidden) refreshAndroidHiddenSongs();
  if (tracks.length < chosen.length) showLibraryMessage('无法保存这次更改，有些歌没有隐藏。');
  else if (hidden) showLibraryMessage(`已隐藏 ${hidden} 首。可以在“设置 → 曲库与权限”里恢复。`);
  const current = localTracks[currentTrackIdx];
  // The current song last: removing it starts another one, which must not be one that goes next.
  const ordered = tracks.filter(track => track !== current).concat(tracks.includes(current) ? current : []);
  ordered.forEach((track, i) => removeLocalTrack(localTracks.indexOf(track), i < ordered.length - 1));
}

let libraryMessageTimer = null;
function showLibraryMessage(text) {
  $('libraryMessage').textContent = text;
  $('libraryMessage').classList.add('show');
  clearTimeout(libraryMessageTimer);
  libraryMessageTimer = setTimeout(() => $('libraryMessage').classList.remove('show'), 2500);
}

function startSelecting(track) {
  selectedTracks = new Set(track ? [track] : []);
  if (window.AndroidMusic) AndroidMusic.setQueueOpen(true);  // the back button then calls closeQueue()
  paintSelection();
}

function stopSelecting() {
  if (!selectedTracks) return;
  selectedTracks = null;
  if (window.AndroidMusic) AndroidMusic.setQueueOpen(false);
  paintSelection();
}

function toggleSelected(track) {
  if (!selectedTracks.delete(track)) selectedTracks.add(track);
  paintSelection();
}

const shownTracks = () => displayedTrackIndices.map(index => localTracks[index]);

function paintSelection() {
  const on = !!selectedTracks;
  if (on) selectedTracks.forEach(track => { if (!localTracks.includes(track)) selectedTracks.delete(track); });
  $('playlistCard').classList.toggle('is-selecting', on);
  $('selectBar').hidden = $('selectActions').hidden = !on;
  $('localTrackList').querySelectorAll('[data-track-idx]').forEach(row => {
    const chosen = on && selectedTracks.has(localTracks[row.dataset.trackIdx]);
    row.classList.toggle('selected', chosen);
    if (on) { row.setAttribute('role', 'checkbox'); row.setAttribute('aria-checked', chosen); row.tabIndex = 0; }
    else ['role', 'aria-checked', 'tabindex'].forEach(name => row.removeAttribute(name));
  });
  if (!on) return;
  const shown = shownTracks();
  $('selectCount').textContent = `已选 ${selectedTracks.size} 首`;
  $('selectAllBtn').textContent = shown.length && shown.every(track => selectedTracks.has(track)) ? '取消全选' : '全选';
  $('selectAllBtn').disabled = !shown.length;
  $('selectRemoveBtn').textContent = shown.some(canHideTrack) ? '从曲库隐藏' : '从列表移除';
  ['selectPlayBtn', 'selectNextBtn', 'selectRemoveBtn'].forEach(id => { $(id).disabled = !selectedTracks.size; });
}

// The list is drawn again after a search, another category or newly read tags.
new MutationObserver(() => { if (selectedTracks) paintSelection(); }).observe($('localTrackList'), {childList: true});

{
  const list = $('localTrackList');
  let press = null, swallowClick = false;
  const cancelPress = () => { if (press) clearTimeout(press.timer); press = null; };
  // A long press often ends without a click; the next touch anywhere is a new one.
  document.addEventListener('pointerdown', () => { swallowClick = false; }, true);
  list.addEventListener('pointerdown', event => {
    cancelPress();
    const row = event.target.closest('[data-track-idx]');
    if (!row || selectedTracks || event.pointerType === 'mouse' || !event.isPrimary || event.target.closest('button')) return;
    const track = localTracks[row.dataset.trackIdx];
    press = {x: event.clientX, y: event.clientY, timer: setTimeout(() => {
      press = null;
      if (!localTracks.includes(track)) return;
      swallowClick = true;  // lifting the finger must neither play the song nor unselect it
      if (window.AndroidMusic) AndroidMusic.longPressFeedback();
      startSelecting(track);
      window.getSelection().removeAllRanges();
    }, LONG_PRESS_MS)};
  });
  list.addEventListener('pointermove', event => {
    if (press && Math.hypot(event.clientX - press.x, event.clientY - press.y) > LONG_PRESS_SLOP) cancelPress();
  });
  // The browser cancels the pointer as soon as the finger scrolls the list.
  ['pointerup', 'pointercancel'].forEach(type => list.addEventListener(type, cancelPress));
  // On the document: the list has moved, so the finger may be over something else by now.
  document.addEventListener('contextmenu', event => { if (press || swallowClick) event.preventDefault(); });
  list.addEventListener('dragstart', event => { if (press || swallowClick) event.preventDefault(); });
  // Before the row's own click, which plays the song.
  list.addEventListener('click', event => {
    if (!swallowClick && !selectedTracks) return;
    const row = event.target.closest('[data-track-idx]');
    if (!row) return;
    event.stopPropagation();
    if (swallowClick) swallowClick = false; else toggleSelected(localTracks[row.dataset.trackIdx]);
  }, true);
  list.addEventListener('keydown', event => {
    if (!selectedTracks || (event.key !== ' ' && event.key !== 'Enter')) return;
    const row = event.target.closest('[data-track-idx]');
    if (!row) return;
    event.preventDefault();
    toggleSelected(localTracks[row.dataset.trackIdx]);
  });
}

const finishSelecting = action => () => { const tracks = [...selectedTracks]; stopSelecting(); action(tracks); };
$('selectCloseBtn').addEventListener('click', stopSelecting);
$('selectAllBtn').addEventListener('click', () => {
  const shown = shownTracks(), all = shown.every(track => selectedTracks.has(track));
  shown.forEach(track => { if (all) selectedTracks.delete(track); else selectedTracks.add(track); });
  paintSelection();
});
$('selectPlayBtn').addEventListener('click', finishSelecting(playOnly));
$('selectNextBtn').addEventListener('click', finishSelecting(playNext));
$('selectRemoveBtn').addEventListener('click', () => {
  // On the computer the library is kept, so a slip after "select all" would cost more than one song.
  if (!window.AndroidMusic && selectedTracks.size > 1 && !window.confirm(ui(`从列表移除这 ${selectedTracks.size} 首？文件不会删除。`))) return;
  finishSelecting(removeTracks)();
});

$('trackMenuNext').addEventListener('click', () => { const track = localTracks[trackMenuIndex]; closeTrackMenu(); if (track) playNext([track]); });
$('trackMenuSelect').addEventListener('click', () => { const track = localTracks[trackMenuIndex]; closeTrackMenu(); startSelecting(track); });

// Leaving the library ends it; otherwise the back button would belong to something out of sight.
['navTabs', 'androidLocalTabs', 'miniPlayerOpen'].forEach(id => $(id).addEventListener('click', stopSelecting));
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && $('queueBackdrop').hidden && !document.body.classList.contains('now-open')) stopSelecting();
});
