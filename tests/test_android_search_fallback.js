const {readPage} = require('./lib/page_source');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const html = readPage(path.join(__dirname, '..', 'android', 'app', 'src', 'main', 'assets', 'index.html'));
const desktopHtml = readPage(path.join(__dirname, '..', 'index.html'));
const match = html.match(/async function searchAndroidKeywordWithFallback\(query\) \{[\s\S]*?\n\}/);
assert.ok(match, 'Android keyword fallback function exists');
const downloadSourceMatch = html.match(/function androidDownloadSource\(metadata\) \{[\s\S]*?\n\}/);
assert.ok(downloadSourceMatch, 'Android download reuses the selected search result URL');
const desktopDownloadSourceMatch = desktopHtml.match(/function androidDownloadSource\(metadata\) \{[\s\S]*?\n\}/);
assert.ok(desktopDownloadSourceMatch, 'desktop web assets keep the same selected-result download behavior');

async function runFallback(musicBrainz, ytDlp) {
  const context = {
    query: 'Yorushika - Woodpecker',
    lookupWithAndroidMusicBrainz: async query => musicBrainz(query),
    lookupWithAndroidYtDlp: async query => ytDlp(query),
  };
  return vm.runInNewContext(`${match[0]}; searchAndroidKeywordWithFallback(query)`, context);
}

(async () => {
  const sourceContext = {};
  const getDownloadSource = vm.runInNewContext(`${downloadSourceMatch[0]}; androidDownloadSource`, sourceContext);
  const getDesktopDownloadSource = vm.runInNewContext(`${desktopDownloadSourceMatch[0]}; androidDownloadSource`, {});
  assert.equal(getDownloadSource({url: 'https://youtu.be/selected-result', provider: 'yt-dlp', keyword_search: true}), 'https://youtu.be/selected-result');
  assert.equal(getDownloadSource({title: 'Song', artist: 'Artist', provider: 'MusicBrainz'}), 'ytsearch1:Artist Song');
  assert.equal(getDesktopDownloadSource({url: 'https://youtu.be/selected-result', provider: 'yt-dlp', keyword_search: true}), 'https://youtu.be/selected-result');

  let ytDlpCalls = 0;
  const fallback = await runFallback(
    async () => { throw new Error('没有匹配'); },
    async query => { ytDlpCalls++; assert.equal(query, 'ytsearch1:Yorushika - Woodpecker'); return {title: 'Woodpecker'}; }
  );
  assert.equal(fallback.provider, 'yt-dlp');
  assert.equal(fallback.metadata.title, 'Woodpecker');
  assert.equal(ytDlpCalls, 1);

  const primary = await runFallback(
    async () => ({title: 'Woodpecker'}),
    async () => { throw new Error('should not be called'); }
  );
  assert.equal(primary.provider, 'MusicBrainz');
  assert.equal(primary.metadata.title, 'Woodpecker');

  await assert.rejects(
    runFallback(async () => { throw new Error('MB miss'); }, async () => { throw new Error('yt miss'); }),
    /yt-dlp 备用搜索也失败/
  );
})().catch(error => {
  console.error(error);
  process.exitCode = 1;
});

// A Spotify song is looked up on the phone itself, and its url already is the upload to download.
{
  const page = require('node:fs').readFileSync(require('node:path').join(__dirname, '..', 'web', 'download.js'), 'utf8');
  require('node:assert/strict').doesNotMatch(page, /Spotify 曲目信息需要连接电脑服务/);
  require('node:assert/strict').match(page, /currentMetadata = \{\.\.\.d, provider: 'yt-dlp', keyword_search: isKeywordSearch\}/);
}
