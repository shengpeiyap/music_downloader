// On Android, favorites and other shared settings live in a file of the app; web/android_settings.js
// hands them over once and keeps both copies the same.
const path = require('node:path');
const fs = require('node:fs');
const assert = require('node:assert/strict');

const root = path.join(__dirname, '..');
const source = fs.readFileSync(path.join(root, 'web', 'android_settings.js'), 'utf8');
const java = fs.readFileSync(path.join(root, 'android/app/src/main/java/com/musicdesk/android/AppSettings.java'), 'utf8');
const keys = [...java.match(/KEYS = [\s\S]*?\)\);/)[0].matchAll(/"([^"]+)"/g)].map(match => match[1]);
const FAVORITES = 'musicdesk-favorites', LANGUAGE = 'musicdesk-language';

/** Opens the page: web is the web storage and file the app's file, both kept between visits. */
function open(web, file, disk = {works: true}) {
  class Storage {
    constructor(data = {}) { this.data = data; }
    setItem(key, value) { this.data[key] = String(value); }
    getItem(key) { return key in this.data ? this.data[key] : null; }
  }
  const original = Storage.prototype.setItem, localStorage = new Storage(web), saves = [];
  const AndroidMusic = file && {
    getAppSettings: () => JSON.stringify({keys, values: file}),
    saveAppSetting: (key, value) => {
      saves.push(key);
      if (disk.works) file[key] = value;
      return disk.works;
    },
  };
  const window = {localStorage, AndroidMusic};
  new Function('window', 'localStorage', 'Storage', 'AndroidMusic', source)(window, localStorage, Storage, AndroidMusic);
  return {localStorage, saves, Storage, original};
}

// Computers have no app file: storage is left completely alone.
const computer = open({[FAVORITES]: '["a"]'}, undefined);
assert.equal(computer.Storage.prototype.setItem, computer.original);

// After the update the old favorites move over, and only once.
const web = {[FAVORITES]: '["a","b"]', 'musicdesk-api-config': 'secret'}, file = {};
let page = open(web, file);
assert.deepEqual(file, {[FAVORITES]: '["a","b"]'});
assert.equal(web[FAVORITES], '["a","b"]');
assert.deepEqual(open(web, file).saves, []);

// Every change reaches the app; the pairing token, unchanged values and other storages do not.
page = open(web, file);
page.localStorage.setItem(FAVORITES, '["a"]');
page.localStorage.setItem(FAVORITES, '["a"]');
page.localStorage.setItem('musicdesk-api-config', 'new secret');
new page.Storage().setItem(LANGUAGE, 'en');
assert.deepEqual(page.saves, [FAVORITES]);
assert.deepEqual(file, {[FAVORITES]: '["a"]'});

// Favorites added in the native interface are there when the page comes back.
file[FAVORITES] = '["a","native"]';
page = open(web, file);
assert.equal(page.localStorage.getItem(FAVORITES), '["a","native"]');
assert.deepEqual(page.saves, []);

// A lost file is filled again from the page, and lost web storage from the file.
const newFile = {};
open(web, newFile);
assert.equal(newFile[FAVORITES], '["a","native"]');
const newWeb = {};
open(newWeb, newFile);
assert.equal(newWeb[FAVORITES], '["a","native"]');

// The phone was full: the change is not undone by the older file, and is saved as soon as possible.
const disk = {works: false};
page = open(web, file, disk);
page.localStorage.setItem(FAVORITES, '["new"]');
assert.equal(file[FAVORITES], '["a","native"]');
open(web, file, disk);
assert.equal(web[FAVORITES], '["new"]');
disk.works = true;
open(web, file, disk);
assert.equal(file[FAVORITES], '["new"]');
assert.deepEqual(open(web, file, disk).saves, []);

// It has to run before the first script that reads settings, and must never take the pairing token.
const html = fs.readFileSync(path.join(root, 'index.html'), 'utf8');
const scripts = [...html.matchAll(/<script src="((?!https:)[^"]+)"/g)].map(match => match[1]);
assert.deepEqual(scripts.slice(0, 3), ['web/desktop_settings.js', 'web/android_settings.js', 'i18n.js']);
assert.ok(keys.includes(FAVORITES) && !keys.includes('musicdesk-api-config'));

console.log('android settings: ok');
