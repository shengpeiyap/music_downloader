const {readPage} = require('./lib/page_source');
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const html = readPage(path.join(__dirname, '..', 'index.html'));
const match = html.match(/function friendlyMessage\(value\) \{[\s\S]*?\n\}/);
assert(match, 'friendlyMessage helper missing');
const friendlyMessage = new Function(`${match[0]}; return friendlyMessage;`)();

assert.equal(friendlyMessage(new Error('ValueError: 公开歌词库中没有找到这首歌的歌词。')), '公开歌词库中没有找到这首歌的歌词。');
assert.equal(friendlyMessage('java.lang.IllegalStateException: 无法写入文件'), '无法写入文件');
assert.equal(friendlyMessage('com.chaquo.python.PyException: ValueError: 不支持的歌词格式。'.replace('com.chaquo.python.PyException: ', '')), '不支持的歌词格式。');
assert.equal(friendlyMessage(new TypeError('Failed to fetch')), '网络连接失败，请检查网络后重试。');
assert.match(friendlyMessage('ERROR: [youtube] Y8IC8X-Ja_8: Sign in to confirm you’re not a bot. Use --cookies-from-browser'), /^YouTube 暂时要求验证身份/);
// What the phone really said, without a network and for addresses that lead nowhere.
const offline = `MusicBrainz 搜索失败（URLError: <urlopen error [Errno 101] Network is unreachable>）；yt-dlp 备用搜索也失败（DownloadError: ERROR: query "x" page 1: Unable to download API page: [Errno 7] No address associated with hostname）。`;
assert.equal(friendlyMessage(offline), '网络连接失败，请检查网络后重试。');
assert.equal(friendlyMessage("ERROR: [youtube] aaaaaaaaaaa: Unable to download API page: [Errno 7] No address associated with hostname"), '网络连接失败，请检查网络后重试。');
assert.match(friendlyMessage('ERROR: [youtube] aaaaaaaaaaa: This video is unavailable'), /^这个视频无法读取/);
assert.match(friendlyMessage('ERROR: [youtube] aaaaaaaaaaa: Private video. Sign in if you have access'), /^这个视频无法读取/);
assert.match(friendlyMessage('ERROR: [generic] nothing: Unable to download webpage: HTTP Error 404: Not Found'), /^这个链接打不开/);
assert.match(friendlyMessage('MusicBrainz 搜索失败（HTTPError: HTTP Error 503: Service Temporarily Unavailable）；yt-dlp 备用搜索也失败（RuntimeError: 没有找到可用的曲目资料。）。'), /^没有找到这首歌/);
assert.equal(friendlyMessage('MusicBrainz 搜索失败（HTTPError: 503）；yt-dlp 备用搜索也失败（ValueError: 没有找到可下载的音频。）。'), '没有找到可下载的音频。');
assert.equal(friendlyMessage('已保存'), '已保存');
assert.equal(friendlyMessage(null), '');
console.log('friendlyMessage checks passed');
