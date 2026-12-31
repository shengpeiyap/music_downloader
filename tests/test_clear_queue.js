// Emptying the queue must leave the library alone, and an emptied queue must not turn back into the whole library.
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const player = fs.readFileSync(path.join(__dirname, '..', 'web', 'player.js'), 'utf8').replace(/\r\n/g, '\n');
const between = (start, end) => {
  const from = player.indexOf(start), to = player.indexOf(end, from);
  assert(from >= 0 && to > from, `not found: ${start}`);
  return player.slice(from, to);
};
const code = [
  between('const PLAYBACK_MODES', 'let libraryCategory'),
  between('function shownQueue()', '/** Every song was played once'),
  between('/** Empties the queue and stops', 'function clearLibrary()'),
].join('\n');

function setup(mode) {
  const localTracks = ['A', 'B', 'C'].map(title => ({title, contentUri: title, androidCachedUrl: title === 'B' ? 'cached' : null}));
  const log = [];
  return {localTracks, log, ...new Function('localTracks', 'log', 'mode', `
    let playbackQueue = localTracks.slice(), playbackOrder = [], queueCleared = false, currentTrackIdx = 1;
    const audio = {value: '', style: {}, pause: () => log.push('pause'), removeAttribute: name => log.push('no ' + name), load: () => log.push('load')};
    const $ = () => audio, AndroidMusic = {releaseAudio: uri => log.push('release ' + uri)}, window = {AndroidMusic};
    const showNoTrack = () => { currentTrackIdx = -1; }, closeQueue = () => log.push('close');
    const renderLocalPlaylist = () => {}, renderQueue = () => {}, updateMiniPlayer = () => {}, syncPlayerControls = () => {};
    const persistAndroidPlayback = () => log.push('saved ' + queueCleared);
    const shuffleTracks = tracks => tracks;
    ${code}
    playbackMode = mode;
    return {clearQueue, shown: () => shownQueue().length, order: () => getPlaybackOrder().length,
      reorder: () => updatePlaybackOrder(), notChosenYet: () => { playbackQueue = []; }, current: () => currentTrackIdx};
  `)(localTracks, log, mode)};
}

for (const mode of ['sequential', 'shuffle+repeat-all']) {
  const page = setup(mode);
  page.notChosenYet();
  assert.strictEqual(page.shown(), 3, 'before anything was chosen the library is the queue');
  page.clearQueue();
  assert.strictEqual(page.localTracks.length, 3, 'the library stays');
  page.reorder();
  assert.deepStrictEqual([page.shown(), page.order(), page.current()], [0, 0, -1]);
  assert.deepStrictEqual(page.log, ['pause', 'no src', 'load', 'release B', 'close', 'saved true']);
}

// Reopening keeps it empty, unless a song comes back; playing any song starts a new queue.
assert.match(between('function persistAndroidPlayback', '\n}\n'), /\bqueueCleared,/);
assert.match(between('function tryRestoreSavedPlayback', '\n}\n'), /queueCleared = !!state\.queueCleared && !playbackQueue\.length && idx < 0;/);
assert.match(between('function playLocalTrack', 'const player'), /queueCleared = false;/);
console.log('clear queue OK');
