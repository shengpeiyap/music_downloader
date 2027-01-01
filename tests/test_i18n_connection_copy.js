const {readPage} = require('./lib/page_source');
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const vm = require('node:vm');

// Load i18n.js in a minimal DOM-less sandbox and exercise the text lookup through a fake document.
const source = fs.readFileSync(path.join(__dirname, '..', 'i18n.js'), 'utf8');
const html = readPage(path.join(__dirname, '..', 'index.html'));
const settings = html.slice(html.indexOf('<div id="tab-settings"'), html.indexOf('id="androidMiniPlayer"'));
const connectCard = settings.slice(settings.indexOf('id="androidApiConnectCard"'), settings.indexOf('<section class="card settings-card android-setting">'));
const sentences = [...connectCard.matchAll(/<p[^>]*>([^<]+)<\/p>/g)].map(match => match[1].trim()).filter(text => /[一-鿿]/.test(text) && text !== '尚未连接');

let exposed = null;
const sandbox = {
  window: {}, localStorage: { getItem: () => 'en', setItem() {} },
  document: { addEventListener() {}, documentElement: {}, getElementById: () => null, querySelector: () => null, querySelectorAll: () => [], body: {} },
  MutationObserver: class { observe() {} },
  console,
};
sandbox.window = sandbox;
vm.createContext(sandbox);
vm.runInContext(source.replace(/\n\}\)\(\);\s*$/, '\n  window.__lookup = lookup;\n})();'), sandbox);
const lookup = sandbox.__lookup;
assert.equal(typeof lookup, 'function', 'lookup not exposed for the test');

for (const sentence of sentences) {
  const english = lookup(sentence, 'en');
  assert.doesNotMatch(english, /[一-鿿]/, `untranslated settings sentence: ${sentence}`);
  assert.equal(lookup(english, 'zh'), sentence, `English does not map back to Chinese: ${sentence}`);
}
const dynamic = '已连接电脑服务：http://192.168.1.20:8765。解析、歌词、下载、转换和封装任务由电脑处理，结果回传到手机。';
assert.doesNotMatch(lookup(dynamic, 'en'), /[一-鿿]/);
assert.equal(lookup(lookup(dynamic, 'en'), 'zh'), dynamic);
const savedOnly = '已保存电脑地址 http://192.168.1.20:8765，但现在没有连上，歌曲由手机直接下载。连上后，查找、下载和转换会交给电脑。';
assert.doesNotMatch(lookup(savedOnly, 'en'), /[一-鿿]/);
assert.equal(lookup(lookup(savedOnly, 'en'), 'zh'), savedOnly);
for (const chip of ['已连接电脑', '未连接电脑', '这个视频无法读取：可能已删除、设为私人，或在你的地区不开放。请换一个链接。', '这个链接打不开，或不是支持的网站。请检查链接，或改用歌名搜索。', '没有找到这首歌。请检查拼写，或换成“作者 - 标题”再试。', '请输入链接或歌名。']) assert.doesNotMatch(lookup(chip, 'en'), /[一-鿿]/);
console.log('connection copy translations passed (' + sentences.length + ' static sentences)');

// Editor summaries are built from numbers, so they round-trip through patterns rather than the dictionary.
assert.equal(lookup('已填 2 项', 'en'), '2 filled');
assert.equal(lookup('2 filled', 'zh'), '已填 2 项');
assert.equal(lookup('12 行', 'en'), '12 lines');
console.log('editor summary translations passed');

// Whatever the phone's own code may report to the page needs an English text. Notifications use strings.xml.
const root = path.join(__dirname, '..');
const javaFolder = path.join(root, 'android/app/src/main/java/com/musicdesk/android');
const sources = [...fs.readdirSync(javaFolder).map(name => path.join(javaFolder, name)),
  path.join(root, 'android/app/src/main/python/musicdesk_downloader.py'),
  ...fs.readdirSync(path.join(root, 'musicdesk_core')).filter(name => name.endsWith('.py')).map(name => path.join(root, 'musicdesk_core', name))];
const notShown = [/^(录音|铃声| 首。|document\..*)$/, /[\\|]/, /^\[/, /^\{''/, /\.\{export_format\}$/];  // folder names, patterns, logs, file names
let reported = 0;
for (const file of sources) {
  for (const line of fs.readFileSync(file, 'utf8').split(/\r?\n/)) {
    if (/^\s*(\/\/|\/?\*|#|"""|The )/.test(line)) continue;
    for (const [whole, text] of line.matchAll(/"((?:[^"\\]|\\.)*[一-鿿](?:[^"\\]|\\.)*)"/g)) {
      if (notShown.some(pattern => pattern.test(text))) continue;
      let sentence = text.replace(/\{[^}]*\}/g, '3');
      if (sentence === '一次可以下载 1 到 ') sentence += '3 首。';
      else if (sentence.endsWith('：')) sentence += 'x';
      // Two halves of one sentence on two lines of Python.
      if (sentence.startsWith('YouTube 暂时要求') || sentence.startsWith('请换一个 Wi')) continue;
      reported++;
      assert.doesNotMatch(lookup(sentence, 'en'), /[一-鿿]/, `${path.basename(file)}: no English for ${whole}`);
    }
  }
}
assert(reported > 60);
for (const sentence of ['FFmpeg 转换失败。\nbad input', '封面转换失败。\nbad input', '正在恢复上次的曲库…', '正在扫描文件夹中的音频…',
  'YouTube 暂时要求验证身份（移动网络或共享网络上常见）。请换一个 Wi‑Fi 或稍后重试，也可以连接电脑后再下载。']) {
  assert.doesNotMatch(lookup(sentence, 'en'), /[一-鿿]/, sentence);
}
console.log('messages of the phone translations passed (' + reported + ')');
