// web/desktop_shell.js rearranges the page for desktop and browsers, and must leave Android alone.
const path = require('node:path');
const fs = require('node:fs');
const assert = require('node:assert/strict');

const root = path.join(__dirname, '..');
const source = fs.readFileSync(path.join(root, 'web', 'desktop_shell.js'), 'utf8');

function start({android = false, savedVolume = null, tracks = [{title: 'Song'}]} = {}) {
  const elements = {};
  const make = name => ({
    name, listeners: {}, children: [], attributes: {}, hidden: true, paused: true, classes: new Set(),
    get classList() { const set = this.classes; return {contains: c => set.has(c), add: c => set.add(c), remove: c => set.delete(c)}; },
    append(...nodes) { this.children.push(...nodes); },
    prepend(...nodes) { this.children.unshift(...nodes); },
    insertBefore(node, before) { this.children.push(node); this.before = before; },
    querySelector(selector) { return $(selector); },
    setAttribute(key, value) { this.attributes[key] = value; },
    addEventListener(type, fn) { (this.listeners[type] ||= []).push(fn); },
    fire(type, event = {}) { (this.listeners[type] || []).forEach(fn => fn({target: this, ...event})); },
    pause() { this.pauses = (this.pauses || 0) + 1; },
    focus() { document.activeElement = this; },
    contains(node) { return node === $('playerCollapseBtn'); },
    click() { this.clicks = (this.clicks || 0) + 1; },
  });
  const $ = id => (elements[id] ||= make(id));
  const stored = {};
  const calls = [];
  const document = {...make('document'), body: make('body'), querySelector: selector => $(selector), createElement: make};
  if (android) document.body.classes.add('android-app');
  const localStorage = {getItem: () => savedVolume, setItem: (key, value) => { stored[key] = value; }};
  new Function('document', '$', 'ui', 'localStorage', 'switchTab', 'setPlayerContentView', 'closeQueue', 'updateMiniPlayer', 'localTracks', 'currentTrackIdx', source)(
    document, $, text => text, localStorage, tab => calls.push(tab), view => calls.push(view), () => calls.push('closeQueue'), () => {}, tracks, 0);
  return {$, elements, document, stored, calls};
}

const phone = start({android: true});
assert.equal(Object.keys(phone.elements).length, 0, 'the Android page is not touched');
assert.equal(phone.document.body.classes.has('desktop-app'), false);

const page = start();
const {$} = page;
assert.ok(page.document.body.classes.has('desktop-app'));
assert.equal($('playerBar').hidden, false);
assert.deepEqual($('playerBar').children.map(node => node.name), ['.player-controls'], 'the existing controls move, no second set');
assert.equal($('playerBar').before, $('barSide'));
assert.deepEqual($('barTrack').children.map(node => node.name), ['miniCover', 'miniPlayerOpen', 'favoriteTrackBtn']);
assert.deepEqual($('navTabs').children.map(node => node.name), ['[data-tab="local"]'], 'playing comes first');

assert.equal($('localAudioPlayer').volume, 1, 'full volume until changed');
$('volumeRange').value = '30';
$('volumeRange').fire('input');
assert.equal($('localAudioPlayer').volume, 0.3);
assert.deepEqual(page.stored, {}, 'dragging does not write');
$('volumeRange').fire('change');
assert.deepEqual(page.stored, {'musicdesk-volume': '30'});
assert.equal(start({savedVolume: '0'}).$('localAudioPlayer').volume, 0, 'muted stays muted');
assert.equal(start({savedVolume: 'junk'}).$('localAudioPlayer').volume, 1);
assert.equal(start({savedVolume: '900'}).$('localAudioPlayer').volume, 1);

$('customAudioPreview').fire('play');
assert.equal($('localAudioPlayer').pauses, 1, 'a preview stops the music');
$('localAudioPlayer').fire('play');
assert.equal($('audioPlayer').pauses, 1, 'the music stops the previews');
assert.equal($('customAudioPreview').pauses, 1);

// The library is the first page, and the player opens above whichever page is showing.
assert.deepEqual(page.calls, ['local']);
const body = page.document.body.classes;
$('miniPlayerOpen').fire('click', {currentTarget: $('miniPlayerOpen')});
assert.ok(body.has('now-open'));
assert.equal(page.document.activeElement, $('playerCollapseBtn'));
$('playerCollapseBtn').fire('click');
assert.equal(body.has('now-open'), false);
assert.equal(page.document.activeElement, $('miniPlayerOpen'), 'the keyboard goes back to where it was');
$('barLyricsBtn').fire('click', {currentTarget: $('barLyricsBtn')});
$('navTabs').fire('click');
assert.equal(body.has('now-open'), false, 'choosing a page closes the player');
$('barLyricsBtn').fire('click', {currentTarget: $('barLyricsBtn')});
$('queueBackdrop').hidden = false;
page.document.fire('keydown', {key: 'Escape'});
assert.ok(body.has('now-open'), 'Escape closes the queue first');
$('queueBackdrop').hidden = true;
page.document.fire('keydown', {key: 'Escape'});
assert.equal(body.has('now-open'), false);
assert.deepEqual(page.calls, ['local', 'closeQueue'], 'opening the player never changes the page');
const empty = start({tracks: []});
empty.$('miniPlayerOpen').fire('click', {currentTarget: empty.$('miniPlayerOpen')});
assert.equal(empty.document.body.classes.has('now-open'), false, 'nothing to show without a song');
empty.$('emptyFolderBtn').fire('click');
assert.equal(empty.$('selectDirBtn').clicks, 1);

// Step 1 hid the whole song list when the title in the bar was clicked, with no way back.
const player = fs.readFileSync(path.join(root, 'web', 'player.js'), 'utf8');
const phoneView = player.slice(player.indexOf('function showAndroidLocalTab('), player.indexOf("$('androidLibraryTab').addEventListener"));
const shown = {};
new Function('document', '$', 'updateMiniPlayerVisibility', 'persistAndroidPlayback', `let androidView; ${phoneView}; showAndroidLocalTab('player');`)(
  {body: {classList: {contains: c => c === 'desktop-app'}}}, id => (shown[id] ||= {style: {}, classList: {toggle() {}}}), () => {}, () => {});
assert.deepEqual(shown, {}, 'the phone views never touch the desktop page');
let stopped = 0;
$('miniPlayerOpen').fire('keydown', {key: ' ', preventDefault() {}, stopPropagation() { stopped++; }});
assert.equal($('miniPlayerOpen').clicks, 1, 'the song opens from the keyboard');
assert.equal(stopped, 1, 'Space must not also pause');

// Both layouts share one stylesheet, so every rule for shared elements has to name the layout.
const css = fs.readFileSync(path.join(root, 'web', 'styles.css'), 'utf8').replace(/\r/g, '');
const section = css.slice(css.indexOf('web/desktop_shell.js) ====='));
const selectors = section.replace(/\/\*[\s\S]*?\*\//g, '')
  .split('\n').slice(1).filter(line => line.includes('{') && !line.startsWith('@')).map(line => line.trim().split('{')[0]);
assert.ok(selectors.length > 40);
for (const selector of selectors.flatMap(list => list.split(','))) {
  assert.match(selector, /^(body\.desktop-app|\.player-bar|\.bar-)/, `${selector} would also change the Android app`);
}
console.log('desktop shell tests passed');
