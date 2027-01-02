// The page's windows (help, licenses) open from one place, and the phone's back button closes them first.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const read = name => fs.readFileSync(path.join(__dirname, '..', 'web', name), 'utf8');
const cut = (code, name) => { const from = code.indexOf(`function ${name}(`); return code.slice(from, code.indexOf('\n}', from) + 2); };
const scripts = fs.readdirSync(path.join(__dirname, '..', 'web')).filter(name => name.endsWith('.js')).map(read).join('\n');
assert.equal(scripts.split('.showModal()').length, 2, 'every window opens through openDialog()');

function setup(onPhone) {
  const calls = [], closed = [];
  const dialog = {open: false, showModal() { this.open = true; }, addEventListener(name, fn) { if (name === 'close') closed.push(fn); },
    close() { this.open = false; closed.splice(0).forEach(fn => fn()); }};
  const sheet = {hidden: false};
  const AndroidMusic = {setQueueOpen: open => calls.push(open)};
  const window = onPhone ? {AndroidMusic} : {};
  const document = {querySelector: () => dialog.open ? dialog : null};
  const api = new Function('window', 'AndroidMusic', 'document', '$', `${cut(read('editor.js'), 'openDialog')}
    ${cut(read('player.js'), 'closeQueue')} return {openDialog, closeQueue};`)(
    window, AndroidMusic, document, id => id === 'helpDialog' ? dialog : sheet);
  return {...api, dialog, sheet, calls};
}

const phone = setup(true);
phone.openDialog('helpDialog');
assert.equal(phone.dialog.open, true);
phone.closeQueue();
assert.equal(phone.dialog.open, false);
assert.equal(phone.sheet.hidden, false, 'what lies below the window stays open');
assert.deepEqual(phone.calls, [true, false]);

const desktop = setup(false);
desktop.openDialog('helpDialog');
assert.equal(desktop.dialog.open, true);
console.log('page dialog tests passed');
