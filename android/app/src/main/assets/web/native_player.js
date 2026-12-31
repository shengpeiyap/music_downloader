// On Android the music player lives in a process of its own, so that music needs neither the page
// nor its memory. The page keeps its <audio> element, but the element only passes orders on and
// shows what the player reports; all other code can go on using it as before.
// Songs opened from a single file have no address the player could read and stay with the element.

function createNativePlayer(element, bridge, page) {
  const web = name => Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, name);
  const webCall = (name, ...args) => HTMLMediaElement.prototype[name].apply(element, args);
  const SETTLE_MS = 1000;
  let active = false, uri = '', paused = true, position = 0, since = 0, duration = 0;
  let expected = null, sentQueue = '', sentAt = 0, round = 0;

  const currentTime = () => {
    const seconds = paused ? position : position + Math.max(0, Date.now() - since) / 1000;
    return duration ? Math.min(seconds, duration) : seconds;
  };
  const fire = (...types) => types.forEach(type => element.dispatchEvent(new Event(type)));
  const freeze = () => { position = currentTime(); since = Date.now(); };

  const own = (name, get, set) => Object.defineProperty(element, name, {
    configurable: true,
    get: () => active ? get() : web(name).get.call(element),
    set: value => { if (active && set) set(value); else if (web(name).set) web(name).set.call(element, value); }
  });
  own('paused', () => paused);
  own('duration', () => duration || NaN);
  own('src', () => uri, null);
  own('currentTime', currentTime, value => {
    position = Math.max(0, Number(value) || 0); since = Date.now();
    bridge.nativeSeek(position);
    fire('timeupdate');
  });
  element.play = () => {
    if (!active) return webCall('play');
    if (paused) { since = Date.now(); paused = false; bridge.nativePlay(position); fire('play'); }
    return Promise.resolve();
  };
  element.pause = () => {
    if (!active) return webCall('pause');
    if (!paused) { freeze(); paused = true; bridge.nativePause(); fire('pause'); }
  };
  element.load = () => {
    if (active) { bridge.nativeStop(); leave(); }
    webCall('load');
  };

  function leave() { active = false; uri = ''; paused = true; position = duration = 0; expected = null; sentQueue = ''; }
  function enter(song) {
    if (!active) { webCall('pause'); active = true; }
    uri = song; duration = 0;
  }

  /** Reports of the player: {uri, position, duration, playing, mode, round, time}. */
  function report(state) {
    if (!active) return;
    if (expected) {
      // A report about the previous song may still be on its way after another one was chosen.
      if (state.uri !== expected.uri && Date.now() < expected.until) { expected.late = state; return; }
      expected = null;
    }
    const changed = state.uri !== uri, wasPaused = paused;
    uri = state.uri; duration = state.duration || 0; paused = !state.playing;
    position = state.position || 0; since = state.time || Date.now();
    // First the mode: showing another song sends the page's queue, and with it the page's mode.
    if (state.mode !== page.mode() && Date.now() - sentAt > SETTLE_MS) page.setMode(state.mode, uri);
    // It has shuffled for another round; in the page's old order the song may be near the end.
    else if (state.round > round) page.newRound(uri);
    round = state.round || 0;
    if (changed) page.showSong(uri);
    fire('durationchange');
    if (paused !== wasPaused) fire(paused ? 'pause' : 'play');
    fire('timeupdate');
  }

  setInterval(() => { if (active && !paused && !document.hidden) fire('timeupdate'); }, 250);

  return {
    get active() { return active; },
    report,
    /** Play the current song of the page's queue from its beginning. */
    start(song) {
      enter(song);
      position = 0; since = Date.now(); paused = false;
      const wait = expected = {uri: song, until: Date.now() + SETTLE_MS, late: null};
      // The song may be unreadable and already skipped by the player; then the late report is the truth.
      setTimeout(() => { if (expected === wait && wait.late) { expected = null; report(wait.late); } }, SETTLE_MS);
      sentQueue = JSON.stringify(page.queue()); sentAt = Date.now();
      bridge.playQueue(sentQueue);
      fire('play');
    },
    /** Show a song of an earlier visit, or the one that is playing, without giving any order. */
    restore(song, state) {
      enter(song);
      position = Number(state.position) || 0; since = state.time || Date.now();
      duration = Number(state.duration) || 0; paused = !state.playing; round = state.round || 0;
      fire('durationchange', 'timeupdate', ...(paused ? [] : ['play']));
    },
    /** Keep the player's queue in step with the page's; it needs it once the page is closed. */
    syncQueue() {
      if (!active) return;
      const text = JSON.stringify(page.queue());
      if (text === sentQueue) return;
      sentQueue = text; sentAt = Date.now();
      bridge.updateQueue(text);
    },
    /** A song that only the page can play is about to start. */
    release() { if (active) { bridge.nativeStop(); leave(); } }
  };
}

/** What the sleep timer's list shows. sleep is "", "song", or the time to stop at in milliseconds. */
function describeSleepTimer(sleep, now) {
  if (sleep === 'song') return {value: '-1', left: ''};
  const minutes = Math.ceil((Number(sleep) - now) / 60000);
  if (!(minutes > 0)) return {value: '0', left: ''};
  return {value: 'left', left: minutes === 1 ? '还剩不到 1 分钟' : `还剩 ${minutes} 分钟`};
}

const nativePlayer = window.AndroidMusic && AndroidMusic.nativePlaybackEnabled && AndroidMusic.nativePlaybackEnabled()
  ? createNativePlayer($('localAudioPlayer'), AndroidMusic, {
    queue() {
      const order = getPlaybackOrder().filter(track => track.contentUri);
      const places = new Map((playbackQueue.length ? playbackQueue : localTracks).map((track, place) => [track, place]));
      return {
        index: order.indexOf(localTracks[currentTrackIdx]), mode: playbackMode,
        // place: where the song is in the list itself, for when shuffle is switched off in the notification.
        tracks: order.map(track => ({uri: track.contentUri, title: track.title, artist: track.artist, album: track.album, place: places.get(track)}))
      };
    },
    mode: () => playbackMode,
    setMode(mode, uri) {
      if (!PLAYBACK_MODES.includes(mode)) return;
      playbackMode = mode;
      updatePlaybackOrder(localTracks.find(track => track.contentUri === uri));
      syncPlayerControls();
      persistAndroidPlayback(true);
    },
    newRound: uri => updatePlaybackOrder(localTracks.find(track => track.contentUri === uri)),
    showSong(uri) {
      const idx = localTracks.findIndex(track => track.contentUri === uri);
      if (idx >= 0) playLocalTrack(idx, true, true);
    }
  }) : null;
let sleepTimer = '';
window.onNativePlaybackState = state => {
  if (!nativePlayer) return;
  nativePlayer.report(state);
  sleepTimer = state.sleep || '';
  showSleepTimer();
};

function showSleepTimer() {
  const select = $('sleepTimerSelect'), shown = describeSleepTimer(sleepTimer, Date.now());
  $('sleepTimerLeft').hidden = !shown.left;
  if ($('sleepTimerLeft').dataset.text !== shown.left) {
    $('sleepTimerLeft').dataset.text = shown.left;
    $('sleepTimerLeft').textContent = shown.left;  // i18n.js translates it
  }
  if (document.activeElement !== select) select.value = shown.value;
  select.disabled = !nativePlayer.active;  // a song that only the page can play has no timer
}
if (nativePlayer) {
  try { sleepTimer = JSON.parse(AndroidMusic.nativePlaybackState() || '{}').sleep || ''; } catch (_) {}
  $('sleepTimerSelect').addEventListener('change', event => {
    const minutes = Number(event.target.value);
    AndroidMusic.setSleepTimer(minutes);
    sleepTimer = minutes < 0 ? 'song' : minutes ? String(Date.now() + minutes * 60000) : '';
    event.target.blur();
    showSleepTimer();
  });
  ['play', 'pause', 'durationchange', 'emptied'].forEach(type => $('localAudioPlayer').addEventListener(type, showSleepTimer));
  setInterval(() => { if (!document.hidden) showSleepTimer(); }, 5000);
  $('sleepTimerBar').hidden = false;
  showSleepTimer();
}

// The way back for phones that have trouble with the native player.
if (window.AndroidMusic && AndroidMusic.nativePlaybackEnabled) {
  $('playbackWayCard').hidden = false;
  $('pagePlaybackToggle').checked = !nativePlayer;
  $('pagePlaybackToggle').addEventListener('change', event => {
    $('localAudioPlayer').pause();
    AndroidMusic.stopPlayback();
    AndroidMusic.setNativePlaybackEnabled(!event.target.checked);
    location.reload();
  });
}

// What the music does when something else wants to be heard. Only the native player can tell.
if (nativePlayer) {
  let rules = {ringing: 'play', others: 'pause'};
  try { rules = {...rules, ...JSON.parse(localStorage.getItem('musicdesk-interruptions') || '{}')}; } catch (_) {}
  const showRules = () => {
    $('ringingRule').value = rules.ringing;
    $('othersRule').value = rules.others;
    $('callPermissionNote').hidden = rules.ringing === 'play' || AndroidMusic.hasCallPermission();
  };
  const sendRules = () => { AndroidMusic.setInterruptionRules(JSON.stringify(rules)); showRules(); };
  const changeRules = () => {
    rules = {ringing: $('ringingRule').value, others: $('othersRule').value};
    try { localStorage.setItem('musicdesk-interruptions', JSON.stringify(rules)); } catch (_) {}
    sendRules();
  };
  $('ringingRule').addEventListener('change', () => {
    changeRules();
    if (rules.ringing !== 'play' && !AndroidMusic.hasCallPermission()) AndroidMusic.requestCallPermission();
  });
  $('othersRule').addEventListener('change', changeRules);
  window.onAndroidCallPermission = sendRules;  // the player has to start listening to the phone
  $('interruptionCard').hidden = false;
  sendRules();
  // Our own previews always pause the music, whatever the rule for other apps says.
  ['audioPlayer', 'customAudioPreview'].forEach(id => $(id).addEventListener('play', () => { if (nativePlayer.active) $('localAudioPlayer').pause(); }));
}
