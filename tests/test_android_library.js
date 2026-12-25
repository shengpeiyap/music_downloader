// The phone's library on the page: songs whose files are gone, and hidden songs.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const code = fs.readFileSync(path.join(__dirname, '..', 'web', 'player.js'), 'utf8').replace(/\r\n/g, '\n');
const pick = start => {
  const from = code.indexOf(start);
  assert.ok(from >= 0, `${start} exists`);
  return code.slice(from, code.indexOf('\n}', from) + 3);
};
const song = name => ({contentUri: name, title: name});

function setup(names, current, paused) {
  const player = {paused, loads: 0, removeAttribute() {}, load() { this.loads++; }};
  const window = {};
  const page = new Function('window', '$', 'names', 'current', `
    let localTracks = names, playbackQueue = names.slice(1), playbackOrder = names.slice(), currentTrackIdx = current;
    const renderLocalPlaylist = () => {}, renderQueue = () => {}, syncPlayerControls = () => {}, updateMiniPlayer = () => {}, persistAndroidPlayback = () => {};
    const showNoTrack = () => { currentTrackIdx = -1; };
    ${pick('window.onAndroidSongsGone = ')}
    return () => ({tracks: localTracks.map(t => t.title), queue: playbackQueue.map(t => t.title), order: playbackOrder.map(t => t.title),
      current: localTracks[currentTrackIdx] ? localTracks[currentTrackIdx].title : null});`)(
    window, id => (id === 'localAudioPlayer' ? player : {value: ''}), names.map(song), current);
  return {player, state: page, gone: window.onAndroidSongsGone};
}

{ // The current song keeps its place although its number changes.
  const {gone, state, player} = setup(['a', 'b', 'c'], 2, true);
  gone(['a']);
  assert.deepEqual(state(), {tracks: ['b', 'c'], queue: ['b', 'c'], order: ['b', 'c'], current: 'c'});
  assert.equal(player.loads, 0);
}
{ // Music that is playing goes on; the song leaves with the next start.
  const {gone, state, player} = setup(['a', 'b'], 0, false);
  gone(['a', 'b']);
  assert.deepEqual([state().tracks, state().current, player.loads], [['a'], 'a', 0]);
}
{ // A paused song that is gone is not replaced by one that starts by itself.
  const {gone, state, player} = setup(['a', 'b'], 0, true);
  gone(['a']);
  assert.deepEqual([state().tracks, state().current, player.loads], [['b'], null, 1]);
}
console.log('android library checks passed');
