// On Android the library and the player can be drawn by the app itself (NativeShell.java). The page is
// then only there for downloading, editing and settings: it shows no navigation and no songs, and it
// never sends a queue, which would replace the one that is playing. Must load before the scripts that
// open a tab or restore the library.
const nativeShellTab = window.AndroidMusic && AndroidMusic.nativeInterfaceTab ? AndroidMusic.nativeInterfaceTab() : null;
const inNativeShell = typeof nativeShellTab === 'string';

let openedFromApp = false;

/** Returns true when the app shows this tab itself, so that the page has to stay where it is. */
function openedByNativeShell(tabName) {
  // The app knows what it opened; telling it again could bring back a tab the user has left by then.
  if (!inNativeShell || openedFromApp) return false;
  AndroidMusic.openNativeTab(tabName);
  return tabName === 'local';
}

if (inNativeShell) {
  document.body.classList.add('native-shell');
  window.openPageTab = tabName => {
    openedFromApp = true;
    try { switchTab(tabName); } finally { openedFromApp = false; }
  };
  // Only one thing should be heard: a preview pauses the player, and a song pauses the preview.
  document.addEventListener('play', () => AndroidMusic.nativePause(), true);
  window.quietPage = () => document.querySelectorAll('audio, video').forEach(media => media.pause());
}

if (window.AndroidMusic && AndroidMusic.canUseNativeInterface && AndroidMusic.canUseNativeInterface()) {
  const toggle = document.getElementById('nativeInterfaceToggle');
  document.getElementById('nativeInterfaceCard').hidden = false;
  toggle.checked = inNativeShell;
  toggle.addEventListener('change', () => AndroidMusic.useNativeInterface(toggle.checked));
}
