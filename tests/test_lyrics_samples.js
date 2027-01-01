// The phone splits lyrics in Java and the page in JavaScript. Both must agree on the same samples.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'web', 'player.js'), 'utf8');
const cut = name => {
  const start = source.indexOf(`function ${name}(`);
  assert.ok(start >= 0, name);
  return source.slice(start, source.indexOf('\n}', start) + 2);
};
const page = {escapeHTML: text => text, ui: text => text};
vm.runInNewContext(['parseLRC', 'groupLyricTranslations', 'renderPlainLyrics'].map(cut).join('\n'), page);

const unescape = text => text.replace(/\\u([0-9A-F]{4})/g, (_, code) => String.fromCharCode(parseInt(code, 16))).replace(/\\r/g, '\r').replace(/\\t/g, '\t');
const samples = [];
for (const line of fs.readFileSync(path.join(__dirname, 'lyrics_samples.txt'), 'utf8').split(/\r?\n/)) {
  if (line.startsWith('= ')) samples.push({name: line.slice(2), text: [], shown: []});
  else if (line.startsWith('<')) samples.at(-1).text.push(unescape(line.slice(2)));
  else if (line.startsWith('> ')) samples.at(-1).shown.push(line.slice(2));
}
assert.ok(samples.length >= 11);

for (const {name, text, shown} of samples) {
  const lrc = text.join('\n');
  let lines = page.groupLyricTranslations(page.parseLRC(lrc)).map(line => [Number(line.time.toFixed(3)), line.text, ...line.tr].join('|'));
  if (!lines.length) {
    const container = {};
    page.renderPlainLyrics(container, lrc, 'none');
    // White space at the ends is not visible in the page.
    lines = [...container.innerHTML.matchAll(/<div class="plain-lyric-line">([^]*?)<\/div>/g)].map(match => `-|${match[1].trim()}`);
  }
  assert.deepEqual([...lines], shown, name);  // made in another context, so not the same kind of array
}
console.log('lyrics samples ok');
