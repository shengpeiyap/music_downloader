// Desktop and browser settings: one group at a time instead of one long page.
// The cards say which group they belong to (data-group); Android shows them all, as before.
// Loads after desktop_shell.js, which decides whether this is the desktop layout.
(() => {
  if (!document.body.classList.contains('desktop-app')) return;

  const groups = {general: '通用', sound: '声音', lyrics: '歌词', share: '手机与分享', about: '关于'};
  const page = $('tab-settings');

  // The translation switch is about lyrics, so it opens that group.
  const lyrics = document.createElement('section');
  lyrics.className = 'card settings-card';
  lyrics.dataset.group = 'lyrics';
  lyrics.append($('bilingualLyricsRow'));
  page.insertBefore(lyrics, $('floatingLyricsCard'));

  // It empties the whole library, so it does not belong beside the queue's close button.
  const row = document.createElement('div');
  row.className = 'settings-row';
  const label = document.createElement('span');
  label.textContent = '清空曲库（不会删除文件）';
  $('clearQueueBtn').textContent = '清空曲库';
  $('clearQueueBtn').className = 'lrc-btn';
  row.append(label, $('clearQueueBtn'));
  $('generalSettingsCard').append(row);

  const cards = [...page.querySelectorAll('[data-group]')];
  const bar = document.createElement('div');
  bar.className = 'settings-groups';
  bar.setAttribute('role', 'group');
  bar.setAttribute('aria-label', '设置分组');
  const buttons = Object.entries(groups).map(([group, name]) => {
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = name;
    button.dataset.show = group;
    button.addEventListener('click', () => show(group));
    return button;
  });
  bar.append(...buttons);
  page.insertBefore(bar, $('generalSettingsCard'));

  function show(group) {
    cards.forEach(card => card.classList.toggle('other-group', card.dataset.group !== group));
    buttons.forEach(button => button.setAttribute('aria-pressed', String(button.dataset.show === group)));
  }
  show('general');
  $('statusChip').addEventListener('click', () => show('share'));  // It is about where the work is done.
})();
