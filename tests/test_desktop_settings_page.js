// Desktop settings show one group at a time, and choosing a folder adds to the library.
const path = require('node:path');
const fs = require('node:fs');
const assert = require('node:assert/strict');

const root = path.join(__dirname, '..');
const read = (...parts) => fs.readFileSync(path.join(root, ...parts), 'utf8').replace(/\r\n/g, '\n');
const source = read('web', 'desktop_settings_page.js');
const html = read('index.html');

function start(desktop) {
  const elements = {};
  const make = name => {
    const classes = new Set();
    return {
      name, children: [], attributes: {}, dataset: {},
      classList: {toggle: (key, on) => { if (on) classes.add(key); else classes.delete(key); }, contains: key => classes.has(key)},
      append(...nodes) { this.children.push(...nodes); },
      insertBefore(node) { this.children.push(node); },
      setAttribute(key, value) { this.attributes[key] = value; },
      addEventListener(type, fn) { this[type] = fn; },
    };
  };
  const $ = id => (elements[id] ||= make(id));
  const card = group => { const item = make(group); item.dataset.group = group; return item; };
  const cards = ['general', 'lyrics', 'sound', 'share', 'about'].map(card);
  if (desktop) $('tab-settings').querySelectorAll = () => cards;
  const document = {body: {classList: {contains: name => desktop && name === 'desktop-app'}}, createElement: make};
  new Function('document', '$', source)(document, $);
  const visible = () => cards.filter(item => !item.classList.contains('other-group')).map(item => item.name);
  return {$, elements, visible};
}

assert.equal(Object.keys(start(false).elements).length, 0, 'the Android page is not touched');

const {$, visible} = start(true);
const bar = $('tab-settings').children.find(node => node.className === 'settings-groups');
const pressed = () => bar.children.filter(button => button.attributes['aria-pressed'] === 'true').map(button => button.textContent);
assert.deepEqual([visible(), pressed()], [['general'], ['通用']]);
for (const button of bar.children) {
  button.click();
  assert.deepEqual([visible(), pressed()], [[button.dataset.show], [button.textContent]]);
}
$('statusChip').click();
assert.deepEqual(visible(), ['share'], 'the status opens the group it is about');

// Every card a computer can show belongs to a group that has a button, or it could never be reached.
const settings = html.slice(html.indexOf('id="tab-settings"'), html.indexOf('id="androidMiniPlayer"'));
const names = new Set(bar.children.map(button => button.dataset.show));
for (const [tag] of settings.matchAll(/<section[^>]*settings-card[^>]*>/g)) {
  // The phone has no interruption rules for a computer, and the download page took the parallel choice.
  if (/android-setting|interruptionCard|batchParallelCard/.test(tag)) continue;
  const group = /data-group="(\w+)"/.exec(tag);
  assert.ok(group && names.has(group[1]), `no group for ${tag}`);
}
assert.ok(html.indexOf('src="web/desktop_shell.js"') < html.indexOf('src="web/desktop_settings_page.js"'), 'it needs the desktop-app class');

const i18n = read('i18n.js');
for (const [, text] of source.matchAll(/'([^'\n]*[\u4e00-\u9fff][^'\n]*)'/g)) {
  assert.ok(i18n.includes(`'${text}':`), `no English for ${text}`);
}

const player = read('web', 'player.js');
assert.match(player, /select_music_folder\(\)\.then\(records => addDesktopAudioRecords\(records, false\)\)/);

// Browsers: several folders are remembered, and the same folder is not added twice.
(async () => {
  const from = player.indexOf('function isDirectoryKey');
  const saved = [];
  const rememberDirectory = new Function('loadFileHandles', 'saveFileHandle', 'crypto',
    `${player.slice(from, player.indexOf('async function chooseBrowserDirectory'))}\nreturn rememberDirectory;`)(
    async () => saved, async (key, handle) => { saved.push({key, handle}); }, {randomUUID: () => 'two'});
  const folder = name => ({name, isSameEntry: async other => other.name === name});
  assert.equal(await rememberDirectory(folder('A')), 'library-directory', 'favorites of the first folder keep their key');
  saved.push({key: 'file:x', handle: {}});
  assert.equal(await rememberDirectory(folder('B')), 'dir:two');
  assert.equal(await rememberDirectory(folder('A')), 'library-directory');
  assert.equal(await rememberDirectory(folder('B')), 'dir:two');
  assert.equal(saved.length, 3);

  // Clearing asks first on a computer and also forgets the folders; the phone's button only empties the queue.
  const at = player.indexOf("$('clearQueueBtn').addEventListener");
  const handler = player.slice(at, player.indexOf('\n});', at) + 4);
  const clear = (desktop, answer, tracks = [1]) => {
    const log = [];
    let click;
    new Function('$', 'document', 'window', 'localTracks', 'ui', 'clearSavedFileHandles', 'clearQueue', 'clearLibrary', handler)(
      () => ({addEventListener: (_, fn) => { click = fn; }}), {body: {classList: {contains: () => desktop}}},
      {indexedDB: {}, confirm: () => { log.push('ask'); return answer; }}, tracks, text => text,
      async () => { log.push('forget'); }, () => log.push('queue'), () => log.push('library'));
    click();
    return log;
  };
  assert.deepEqual(clear(true, true), ['ask', 'forget', 'library']);
  assert.deepEqual(clear(true, false), ['ask']);
  assert.deepEqual(clear(true, true, []), []);
  assert.deepEqual(clear(false, false), ['queue']);
  console.log('desktop settings page OK');
})();
