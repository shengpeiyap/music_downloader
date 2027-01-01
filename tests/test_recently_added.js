// "Recently added" in the phone's library: which songs it shows, in which order, and the saved range.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const source = fs.readFileSync(path.join(__dirname, '..', 'web', 'player.js'), 'utf8').replace(/\r\n/g, '\n');
const from = source.indexOf('function recentDays()'), to = source.indexOf('function renderLocalPlaylist(');
assert(from > 0 && to > from);
const DAY = 86400000, now = 1_800_000_000_000;
const recent = (saved, tracks) => new Function('localStorage', `${source.slice(from, to)}; return recentTracks;`)(
  {getItem: () => saved})(tracks, now).map(track => track.title);

const tracks = [
  {title: 'old', added: now - 60 * DAY}, {title: 'month', added: now - 29 * DAY}, {title: 'today', added: now - 5},
  {title: 'week', added: now - 6 * DAY}, {title: 'unknown', added: 0}, {title: 'from a computer'},
];
assert.deepEqual(recent(null, tracks), ['today', 'week', 'month'], 'newest first, 30 days unless chosen');
assert.deepEqual(recent('7', tracks), ['today', 'week']);
assert.deepEqual(recent('90', tracks), ['today', 'week', 'month', 'old']);
assert.deepEqual(recent('abc', tracks), ['today', 'week', 'month']);
assert.equal(tracks[0].title, 'old', 'the library itself keeps its order');
console.log('recently added ok');
