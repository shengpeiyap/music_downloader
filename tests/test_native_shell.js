// Inside the native Android interface the page only downloads, edits and shows settings.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const read = name => fs.readFileSync(path.join(__dirname, '..', 'web', name), 'utf8').replace(/\r\n/g, '\n');
const source = read('native_shell.js');

function load(tab, available = true) {
  const calls = [], classes = [], elements = {}, listeners = {}, media = {paused: 0, pause() { this.paused++; }};
  const element = id => elements[id] ||= {hidden: true, checked: false, addEventListener(type, run) { this[type] = run; }};
  const document = {
    body: {classList: {add: name => classes.push(name)}}, getElementById: element,
    addEventListener: (type, run, capture) => { listeners[type] = {run, capture}; }, querySelectorAll: () => [media]
  };
  const AndroidMusic = tab === undefined ? undefined : {
    nativeInterfaceTab: () => tab, canUseNativeInterface: () => available,
    openNativeTab: name => calls.push(['tab', name]), nativePause: () => calls.push(['pause']), useNativeInterface: on => calls.push(['use', on])
  };
  const window = {AndroidMusic};
  const result = new Function('window', 'document', 'AndroidMusic', `${source}; return {inNativeShell, openedByNativeShell};`)(window, document, AndroidMusic);
  return {...result, calls, classes, elements, listeners, media, window};
}

const browser = load(undefined);
assert.equal(browser.inNativeShell, false);
assert.equal(browser.openedByNativeShell('local'), false);

const old = load(null);
assert.equal(old.inNativeShell, false, 'the page is the whole interface');
assert.equal(old.openedByNativeShell('local'), false);
assert.deepEqual([old.calls, old.classes], [[], []]);
assert.equal(old.elements.nativeInterfaceCard.hidden, false);
Object.assign(old.elements.nativeInterfaceToggle, {checked: true}).change();
assert.deepEqual(old.calls, [['use', true]]);

const release = load(null, false);
assert.equal(release.elements.nativeInterfaceCard, undefined, 'the switch stays hidden where it cannot be used');

const shell = load('online');
assert.equal(shell.inNativeShell, true);
assert.deepEqual(shell.classes, ['native-shell']);
assert.equal(shell.openedByNativeShell('settings'), false, 'the page shows its own tab, and the app marks it');
assert.equal(shell.openedByNativeShell('local'), true, 'the library is not in the page');
assert.deepEqual(shell.calls, [['tab', 'settings'], ['tab', 'local']]);
globalThis.switchTab = name => assert.equal(shell.openedByNativeShell(name), false);
shell.window.openPageTab('custom');
assert.equal(shell.calls.length, 2, 'what the app opened is not reported back to it');
shell.openedByNativeShell('online');
assert.deepEqual(shell.calls.pop(), ['tab', 'online'], 'but what the page opens afterwards is');
shell.listeners.play.run();
assert.equal(shell.listeners.play.capture, true, 'play events do not bubble');
assert.deepEqual(shell.calls.at(-1), ['pause']);
shell.window.quietPage();
assert.equal(shell.media.paused, 1);

// The page must neither restore the library nor take songs: with songs it would send a queue of its own.
const player = read('player.js');
const start = player.slice(player.indexOf("if (/MusicDeskAndroid/i.test(navigator.userAgent)) {"));
assert.match(start, /if \(inNativeShell\) window\.openPageTab\(nativeShellTab\);\n  else \{[^}]*AndroidMusic\.restoreFolders\(\);\n  \}/);
assert.equal(player.split('AndroidMusic.restoreFolders()').length, 2);
assert.match(player, /window\.onAndroidFolderPicked = [^\n]*\n  if \(inNativeShell\) \{[^\n]*return; \}/);
assert.match(player, /if \(restoringSavedPlayback \|\| inNativeShell\) return;/);
console.log('native shell ok');
