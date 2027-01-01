// Shuffle and repeat are two buttons: what each combination plays next. Runs the player's own functions.
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const source = fs.readFileSync(path.join(__dirname, '..', 'web', 'player.js'), 'utf8').replace(/\r\n/g, '\n');
const between = (start, end) => {
  const from = source.indexOf(start), to = source.indexOf(end, from);
  assert(from >= 0 && to > from, `not found: ${start}`);
  return source.slice(from, to);
};
const code = [
  between('const PLAYBACK_MODES', 'let libraryCategory'),
  between('function nextLocalTrack()', 'function renderQueue()'),
  between('function shownQueue()', "$('playAllSequentialBtn')"),
  between('function changePlaybackMode(', "$('shuffleBtn')"),
].join('\n');

function setup(count, mode = 'sequential') {
  const tracks = Array.from({length: count}, (_, i) => ({title: `T${i}`}));
  return new Function('localTracks', 'mode', `
    let playbackQueue = localTracks.slice(), playbackOrder = [], queueCleared = false, currentTrackIdx = 0, plays = 0;
    const $ = () => ({currentTime: 0});
    const syncPlayerControls = () => {}, persistAndroidPlayback = () => {}, syncAndroidMediaSession = () => {};
    const playLocalTrack = idx => { currentTrackIdx = idx; plays++; };
    ${code}
    playbackMode = mode;
    updatePlaybackOrder(localTracks[0]);
    return {next: nextLocalTrack, previous: previousLocalTrack, toggleShuffle, toggleRepeat, modes: PLAYBACK_MODES,
      get mode() { return playbackMode; }, get current() { return currentTrackIdx; }, get plays() { return plays; }};
  `)(tracks, mode);
}
{ // The Android player's order is shown as it is; the list itself comes from the songs' places.
  const native = fs.readFileSync(path.join(__dirname, '..', 'web', 'native_player.js'), 'utf8').replace(/\r\n/g, '\n');
  const from = native.indexOf('    setQueue(actual, uri) {'), to = native.indexOf('    showSong(uri) {');
  assert(from > 0 && to > from);
  const songs = ['a', 'b', 'c'].map(uri => ({contentUri: uri})), file = {title: 'only the page can play it'};
  const page = new Function('localTracks', 'file', `
    ${between('const PLAYBACK_MODES', 'let libraryCategory')}
    let playbackQueue = [...localTracks, file], playbackOrder = [], queueCleared = false;
    const $ = () => ({hidden: true}), syncPlayerControls = () => {}, persistAndroidPlayback = () => {};
    ${between('function shownQueue()', 'function updatePlaybackOrder(')}
    const page = {${native.slice(from, to)}};
    return {take: page.setQueue, get order() { return getPlaybackOrder(); }, get list() { return playbackQueue; }, get mode() { return playbackMode; }};
  `)(songs, file);
  const actual = {mode: 'shuffle', tracks: [{uri: 'c', place: 2}, {uri: 'deleted', place: 3}, {uri: 'a', place: 0}, {uri: 'b', place: 1}]};
  page.take(actual, 'deleted');
  assert.strictEqual(page.mode, 'sequential', 'a song the page does not have yet');
  page.take(actual, 'a');
  assert.strictEqual(page.mode, 'shuffle');
  assert.deepStrictEqual(page.order, [songs[2], songs[0], songs[1], file]);
  assert.deepStrictEqual(page.list, [...songs, file]);
}
const round = (player, count) => [player.current, ...Array.from({length: count - 1}, () => { player.next(); return player.current; })];
const everySong = songs => assert.deepStrictEqual([...songs].sort((a, b) => a - b), songs.map((_, i) => i));

{ // The buttons are independent, and every combination is one that can be saved and restored.
  const player = setup(3);
  const seen = [];
  for (let shuffle = 0; shuffle < 2; shuffle++) {
    for (let repeat = 0; repeat < 3; repeat++) { seen.push(player.mode); player.toggleRepeat(); }
    player.toggleShuffle();
  }
  assert.deepStrictEqual(seen, player.modes);
  assert.strictEqual(player.mode, 'sequential');
}
{ // Shuffle alone plays every song once and stops, as it did in older versions.
  const player = setup(12, 'shuffle');
  everySong(round(player, 12));
  const last = player.current; player.next();
  assert.deepStrictEqual([player.current, player.plays], [last, 11]);
}
{ // With repeat, every round has all songs in a new order, and no song follows itself.
  const player = setup(12, 'shuffle+repeat-all');
  let before = round(player, 12);
  for (let i = 0; i < 40; i++) {
    player.next();
    const songs = round(player, 12);
    everySong(songs);
    assert.notStrictEqual(songs[0], before.at(-1));
    assert.notDeepStrictEqual(songs, before);
    before = songs;
  }
}
{ // Few songs: two take turns, one starts again.
  const two = setup(2, 'shuffle+repeat-all');
  for (const expected of [1, 0, 1, 0]) { two.next(); assert.strictEqual(two.current, expected); }
  const one = setup(1, 'shuffle+repeat-all');
  one.next(); assert.strictEqual(one.plays, 1);
}
{ // Changing the repeat in the middle of a shuffled round keeps its order: no song is played twice.
  const player = setup(12, 'shuffle');
  const songs = [player.current];
  for (let i = 0; i < 11; i++) { if (i < 6) player.toggleRepeat(); player.next(); songs.push(player.current); }
  everySong(songs);
}
{ // Shuffle off goes on with the list after the current song; repeat-one still lets the user skip.
  const player = setup(12, 'shuffle');
  while (player.current !== 4) player.next();
  player.toggleShuffle(); player.next();
  assert.strictEqual(player.current, 5);
  const one = setup(3, 'shuffle+repeat-one');
  everySong(round(one, 3));
}
{ // Without shuffle: the end of the list, and both directions around it.
  const stop = setup(2); stop.next(); stop.next(); assert.strictEqual(stop.current, 1);
  const loop = setup(3, 'repeat-all'); loop.previous(); assert.strictEqual(loop.current, 2);
  loop.next(); assert.strictEqual(loop.current, 0);
}
console.log('Playback mode tests passed');
