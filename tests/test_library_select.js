// "Play next", "play selected" and removing several songs, run with the player's own queue functions.
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const read = name => fs.readFileSync(path.join(__dirname, '..', 'web', name), 'utf8').replace(/\r\n/g, '\n');
const player = read('player.js'), select = read('library_select.js');
const between = (source, start, end) => {
  const from = source.indexOf(start), to = source.indexOf(end, from);
  assert(from >= 0 && to > from, `not found: ${start}`);
  return source.slice(from, to);
};
const code = [
  between(player, 'const PLAYBACK_MODES', 'let libraryCategory'),
  between(player, 'function nextLocalTrack()', 'function previousLocalTrack()'),
  between(player, 'function shownQueue()', "$('playAllSequentialBtn')"),
  between(select, '/** The given songs come right after', 'let libraryMessageTimer'),
].join('\n');

function setup(count, mode = 'sequential', current = 0, hide = null) {
  const tracks = Array.from({length: count}, (_, i) => ({title: `T${i}`, contentUri: `uri${i}`}));
  return {tracks, ...new Function('localTracks', 'mode', 'current', 'hide', `
    let playbackQueue = localTracks.slice(), playbackOrder = [], queueCleared = false, currentTrackIdx = current;
    const messages = [], removed = [], sent = [];
    const $ = () => ({hidden: true}), renderQueue = () => {}, syncPlayerControls = () => {}, persistAndroidPlayback = () => {};
    const canHideTrack = () => !!hide, AndroidMusic = {hideSong: hide}, hiddenTrackKeys = new Set(), refreshAndroidHiddenSongs = () => { messages.push('settings refreshed'); };
    const syncAndroidMediaSession = force => sent.push(force);
    const showLibraryMessage = text => messages.push(text);
    const playLocalTrack = idx => { currentTrackIdx = idx; };
    const removeLocalTrack = (idx, more) => { removed.push([localTracks[idx].title, more]); localTracks.splice(idx, 1); };
    ${code}
    playbackMode = mode;
    updatePlaybackOrder(localTracks[current]);
    return {playNext, playOnly, removeTracks, next: nextLocalTrack, messages, removed, sent,
      now: () => (localTracks[currentTrackIdx] || {}).title, queue: () => playbackQueue.map(track => track.title).join(' ')};
  `)(tracks, mode, current, hide)};
}
const upcoming = (list, count) => Array.from({length: count}, () => { list.next(); return list.now(); });

{ // The songs follow the current one in the order they were chosen, once, and then the queue goes on.
  const list = setup(6, 'sequential', 2);
  list.playNext([list.tracks[5], list.tracks[0]]);
  assert.strictEqual(list.queue(), 'T1 T2 T5 T0 T3 T4');
  assert.deepStrictEqual(upcoming(list, 4), ['T5', 'T0', 'T3', 'T4']);
  assert.deepStrictEqual([list.sent, list.messages], [[true], ['接下来播放这 2 首']]);
}
{ // Also with shuffle, where the order of playing is not the one of the queue.
  for (let i = 0; i < 20; i++) {
    const list = setup(8, 'shuffle', 3);
    list.playNext([list.tracks[6], list.tracks[1]]);
    const songs = upcoming(list, 7);
    assert.deepStrictEqual(songs.slice(0, 2), ['T6', 'T1']);
    assert.strictEqual(new Set(songs).size, 7);
  }
}
{ // The current song cannot follow itself, and without a current song the chosen ones start.
  const list = setup(3, 'sequential', 1);
  list.playNext([list.tracks[1]]);
  assert.deepStrictEqual([list.queue(), list.messages, list.sent], ['T0 T1 T2', [], []]);
  const idle = setup(4, 'sequential', -1);
  idle.playNext([idle.tracks[2], idle.tracks[0]]);
  assert.deepStrictEqual([idle.now(), idle.queue()], ['T2', 'T2 T0']);
}
{ // Only the chosen songs are played: once around, or again and again with repeat.
  const once = setup(6);
  once.playOnly([once.tracks[4], once.tracks[1]]);
  assert.deepStrictEqual([once.now(), ...upcoming(once, 2)], ['T4', 'T1', 'T1']);
  const loop = setup(6, 'repeat-all');
  loop.playOnly([loop.tracks[4], loop.tracks[1]]);
  assert.deepStrictEqual([loop.now(), ...upcoming(loop, 3)], ['T4', 'T1', 'T4', 'T1']);
  const shuffled = setup(9, 'shuffle+repeat-all');
  shuffled.playOnly(shuffled.tracks.slice(0, 3));
  assert.deepStrictEqual([...new Set([shuffled.now(), ...upcoming(shuffled, 30)])].sort(), ['T0', 'T1', 'T2']);
}
{ // The current song is removed last, and only then are the lists drawn again.
  const list = setup(4, 'sequential', 1);
  list.removeTracks([list.tracks[1], list.tracks[3], list.tracks[0]]);
  assert.deepStrictEqual(list.removed, [['T3', true], ['T0', true], ['T1', false]]);
}
{ // In the phone's own folders they are hidden for good; a song that could not be saved as hidden stays.
  const list = setup(4, 'sequential', 0, uri => String(uri !== 'uri2'));
  list.removeTracks([list.tracks[1], list.tracks[2]]);
  assert.deepStrictEqual([list.removed, list.messages], [[['T1', false]], ['settings refreshed', '无法保存这次更改，有些歌没有隐藏。']]);
  const all = setup(4, 'sequential', 0, () => 'true');
  all.removeTracks([all.tracks[1], all.tracks[2]]);
  assert.deepStrictEqual([all.removed.length, all.messages], [2, ['settings refreshed', '已隐藏 2 首。可以在“设置 → 曲库与权限”里恢复。']]);
}
console.log('Library selection tests passed');
