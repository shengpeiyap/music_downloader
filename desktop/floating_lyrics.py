"""Floating lyrics: a transparent, click-through window that stays above other programs.

Drawn with WPF, which ships with Windows and is reached through the pythonnet that pywebview
already needs. A second pywebview window cannot do this: its background is never transparent.
WPF is imported only when the window is first shown, so nobody else pays for it.
"""
from __future__ import annotations

import ctypes
import json
import os
import re
import sys
import threading
from pathlib import Path


DEFAULTS = {
    "enabled": False, "locked": False, "mode": "translation",
    "size": 30, "color": "#b8f36b", "back": 55, "x": None, "y": None,
}
_MODES = ("translation", "next", "single")
_RANGES = {"size": (20, 48), "back": (0, 90)}
COMMANDS = ("previous", "toggle", "next", "lock", "close")
_MAX_TEXT = 500
_START_TIMEOUT_SECONDS = 10

_WPF = ("PresentationFramework", "PresentationCore", "WindowsBase")
_XAML = """<Window xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"
  Title="MusicDesk Lyrics" WindowStyle="None" ResizeMode="NoResize" AllowsTransparency="True"
  Background="Transparent" Topmost="True" ShowInTaskbar="False" ShowActivated="False"
  SizeToContent="Height" WindowStartupLocation="Manual" FontFamily="Segoe UI, Microsoft YaHei UI">
  <StackPanel HorizontalAlignment="Center">
    <Border Name="Box" CornerRadius="12" Padding="20,8" Cursor="SizeAll">
      <StackPanel>
        <StackPanel.Effect><DropShadowEffect BlurRadius="5" ShadowDepth="1" Opacity="1"/></StackPanel.Effect>
        <TextBlock Name="First" FontWeight="Bold" TextWrapping="Wrap" TextAlignment="Center"/>
        <TextBlock Name="Second" Foreground="White" TextWrapping="Wrap" TextAlignment="Center"/>
      </StackPanel>
    </Border>
    <Border Name="Tools" CornerRadius="12" Margin="0,6,0,0" Background="#151a17"
      HorizontalAlignment="Center" Visibility="Collapsed">
      <StackPanel Name="Buttons" Orientation="Horizontal"/>
    </Border>
  </StackPanel>
</Window>"""
_BUTTON_XAML = """<Border xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"
  Width="44" Height="44" Background="Transparent" Cursor="Hand"><TextBlock
  FontFamily="Segoe MDL2 Assets" FontSize="16" Foreground="#f3f6f1"
  HorizontalAlignment="Center" VerticalAlignment="Center"/></Border>"""
_GLYPHS = {"previous": "\ue892", "toggle": "\ue769", "next": "\ue893", "lock": "\ue72e", "close": "\ue711"}


def clean_settings(value, base=None) -> dict:
    """Merge a page or file value over base, dropping anything of the wrong type or range."""
    result = dict(base or DEFAULTS)
    if not isinstance(value, dict):
        return result
    for key in ("enabled", "locked"):
        if isinstance(value.get(key), bool):
            result[key] = value[key]
    if value.get("mode") in _MODES:
        result["mode"] = value["mode"]
    if isinstance(value.get("color"), str) and re.fullmatch(r"#[0-9a-fA-F]{6}", value["color"]):
        result["color"] = value["color"]
    for key, (low, high) in _RANGES.items():
        if _is_number(value.get(key)):
            result[key] = int(min(high, max(low, value[key])))
    for key in ("x", "y"):
        if _is_number(value.get(key)):
            result[key] = float(value[key])
    return result


def _is_number(value) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool) and abs(value) < 1e6


def keep_on_screen(x, y, width, height, screen) -> tuple[float, float]:
    """Return the window's left and top. x is the centre of the text, y its wanted top.

    The window is wider than its text, so only the centre has to stay inside. A monitor that
    was unplugged or a line that wraps must not leave the lyrics out of reach.
    """
    left, top, screen_width, screen_height = screen
    x = min(max(x, left + 80), left + screen_width - 80)
    y = min(y, top + screen_height - height)
    return x - width / 2, max(y, top)


class FloatingLyrics:
    """Settings plus the window. Public methods are safe to call from any thread."""

    def __init__(self, settings_path: str | Path, on_command):
        self.settings_path = Path(settings_path)
        self.on_command = on_command
        self.lock = threading.RLock()
        self.settings = clean_settings(self._read())
        self.window = None
        self.line = ("", "")
        self.labels = {}

    def _read(self):
        try:
            return json.loads(self.settings_path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return {}

    def _save(self) -> None:
        try:
            self.settings_path.parent.mkdir(parents=True, exist_ok=True)
            temp_path = self.settings_path.with_suffix(".tmp")
            temp_path.write_text(json.dumps(self.settings), encoding="utf-8")
            os.replace(temp_path, self.settings_path)
        except OSError:
            pass  # The lyrics still work, only the choice is forgotten.

    def update(self, changes) -> dict:
        with self.lock:
            settings = clean_settings(changes, self.settings)
            if settings != self.settings:
                self.settings = settings
                self._save()
            if not settings["enabled"]:
                self.close()
            elif self.window:
                self.window.apply(settings)
            return dict(self.settings)

    def show(self, first, second, labels=None) -> None:
        """Show a line, opening the window if needed. Raises when it cannot be opened."""
        with self.lock:
            if not self.settings["enabled"]:
                return
            self.line = (str(first or "")[:_MAX_TEXT], str(second or "")[:_MAX_TEXT])
            if isinstance(labels, dict):
                self.labels = {key: str(labels.get(key, ""))[:60] for key in COMMANDS}
            if self.window is None:
                self.window = self._open()
            self.window.show(self.line, self.labels)

    def _open(self):
        return LyricsWindow(dict(self.settings), self.on_command, self._moved)

    def _moved(self, x: float, y: float) -> None:
        with self.lock:
            self.settings = clean_settings({"x": x, "y": y}, self.settings)
            self._save()

    def hide(self) -> None:
        with self.lock:
            if self.window:
                self.window.hide()

    def close(self) -> None:
        with self.lock:
            window, self.window = self.window, None
            if window:
                window.close()


def _guarded(handler):
    """An exception that escapes a WPF event handler would end the whole program."""
    def run(*args):
        try:
            handler(*args)
        except Exception as error:
            print(f"[Floating Lyrics] {type(error).__name__}: {error}")
    return run


class LyricsWindow:
    """The WPF window. It lives on its own STA thread; other threads only queue work on it."""

    def __init__(self, settings: dict, on_command, on_moved):
        if sys.platform != "win32":
            raise RuntimeError("悬浮歌词目前只支持 Windows。")
        self.settings = settings
        self.on_command = on_command
        self.on_moved = on_moved
        self.error = None
        self.ready = threading.Event()
        from System.Threading import ApartmentState, Thread, ThreadStart

        thread = Thread(ThreadStart(self._run))
        thread.SetApartmentState(ApartmentState.STA)
        thread.IsBackground = True
        thread.Start()
        if not self.ready.wait(_START_TIMEOUT_SECONDS):
            raise RuntimeError("悬浮歌词窗口没有响应。")
        if self.error:
            raise RuntimeError(f"无法打开悬浮歌词窗口：{self.error}")

    def _run(self) -> None:
        try:
            self._build()
        except Exception as error:
            self.error = str(error) or type(error).__name__
            self.ready.set()
            return
        self.ready.set()
        self.dispatcher_class.Run()

    def _build(self) -> None:
        import clr

        # Full names: pythonnet does not find these in the system's assembly cache by short name.
        for name in _WPF:
            clr.AddReference(f"{name}, Version=4.0.0.0, Culture=neutral, PublicKeyToken=31bf3856ad364e35")
        from System.Windows import SystemParameters, Visibility
        from System.Windows.Interop import WindowInteropHelper
        from System.Windows.Markup import XamlReader
        from System.Windows.Media import BrushConverter
        from System.Windows.Threading import Dispatcher

        self.dispatcher_class = Dispatcher
        self.dispatcher = Dispatcher.CurrentDispatcher
        self.visibility = Visibility
        self.brushes = BrushConverter()
        self.screen = SystemParameters
        self.view = XamlReader.Parse(_XAML)
        self.view.Width = min(1000.0, SystemParameters.PrimaryScreenWidth * 0.8)
        self.box, self.first, self.second, self.tools = (
            self.view.FindName(name) for name in ("Box", "First", "Second", "Tools"))
        self.buttons = {}
        for command in COMMANDS:
            button = XamlReader.Parse(_BUTTON_XAML)
            button.Child.Text = _GLYPHS[command]
            button.MouseLeftButtonUp += _guarded(lambda _sender, _event, name=command: self._command(name))
            self.view.FindName("Buttons").Children.Add(button)
            self.buttons[command] = button
        self.box.MouseLeftButtonDown += _guarded(self._drag)
        self.view.SizeChanged += _guarded(lambda _sender, _event: self._place())
        self.handle = WindowInteropHelper(self.view).EnsureHandle().ToInt64()
        area = SystemParameters.WorkArea
        self.x = area.Left + area.Width / 2 if self.settings["x"] is None else self.settings["x"]
        self.y = area.Bottom - 170 if self.settings["y"] is None else self.settings["y"]
        self._apply(self.settings)

    def _queue(self, work) -> None:
        from System import Action

        self.dispatcher.BeginInvoke(Action(_guarded(work)))

    def _command(self, name: str) -> None:
        # Answering calls into the page, which must not wait for this thread.
        threading.Thread(target=self.on_command, args=(name,), daemon=True).start()

    def _drag(self, _sender, _event) -> None:
        left, top = self.view.Left, self.view.Top
        self.view.DragMove()  # Returns when the button is released.
        if abs(self.view.Left - left) < 3 and abs(self.view.Top - top) < 3:
            opened = self.tools.Visibility == self.visibility.Visible
            self.tools.Visibility = self.visibility.Collapsed if opened else self.visibility.Visible
            return
        self.x, self.y = self.view.Left + self.view.Width / 2, self.view.Top
        self._place()
        self.on_moved(self.x, self.y)

    def _place(self) -> None:
        screen = (self.screen.VirtualScreenLeft, self.screen.VirtualScreenTop,
                  self.screen.VirtualScreenWidth, self.screen.VirtualScreenHeight)
        self.view.Left, self.view.Top = keep_on_screen(
            self.x, self.y, self.view.Width, self.view.ActualHeight, screen)

    def _apply(self, settings: dict) -> None:
        self.settings = settings
        self.first.FontSize = float(settings["size"])
        self.second.FontSize = settings["size"] * 0.7
        self.first.Foreground = self.brushes.ConvertFromString(settings["color"])
        # Fully transparent pixels ignore the mouse, so unlocked lyrics keep a trace of colour to grab.
        alpha = max(settings["back"] * 255 // 100, 0 if settings["locked"] else 1)
        self.box.Background = self.brushes.ConvertFromString(f"#{alpha:02x}0c0f0d")
        if settings["locked"]:
            self.tools.Visibility = self.visibility.Collapsed
        _set_click_through(self.handle, settings["locked"])

    def _show(self, line, labels) -> None:
        self.first.Text, self.second.Text = line
        self.second.Visibility = self.visibility.Visible if line[1] else self.visibility.Collapsed
        for name, button in self.buttons.items():
            button.ToolTip = labels.get(name) or None
        if not self.view.IsVisible:
            self.view.Show()
        self._place()

    def _close(self) -> None:
        self.view.Close()
        self.dispatcher.InvokeShutdown()

    def apply(self, settings: dict) -> None:
        self._queue(lambda: self._apply(dict(settings)))

    def show(self, line, labels) -> None:
        self._queue(lambda: self._show(line, dict(labels)))

    def hide(self) -> None:
        self._queue(self.view.Hide)

    def close(self) -> None:
        self._queue(self._close)


def _set_click_through(handle: int, locked: bool) -> None:
    user32 = ctypes.WinDLL("user32")  # Own instance: the argument types below stay private.
    user32.GetWindowLongPtrW.argtypes = [ctypes.c_void_p, ctypes.c_int]
    user32.GetWindowLongPtrW.restype = ctypes.c_ssize_t
    user32.SetWindowLongPtrW.argtypes = [ctypes.c_void_p, ctypes.c_int, ctypes.c_ssize_t]
    user32.SetWindowLongPtrW.restype = ctypes.c_ssize_t
    ex_style, transparent, tool_window, no_activate = -20, 0x20, 0x80, 0x08000000
    # Never take the focus from the program being used, and stay out of Alt+Tab.
    style = user32.GetWindowLongPtrW(handle, ex_style) | tool_window | no_activate
    style = style | transparent if locked else style & ~transparent
    user32.SetWindowLongPtrW(handle, ex_style, style)
