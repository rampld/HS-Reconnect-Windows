import colorsys
import ctypes
from ctypes import wintypes
import json
import os
import shutil
import threading
import time
import tkinter as tk
from tkinter import font as tkfont
from tkinter import messagebox
import urllib.request
import winreg

from PIL import Image, ImageDraw
import psutil
import pystray

from config import (
    APP_NAME, APP_VERSION, APPDATA_DIR, CONFIG_FILE, FONT_FILENAME, FONT_GITHUB_URL,
    OVERLAY_EXE, PROCESS_NAME, SHORTCUT_NAME, get_base_dir, get_desktop_paths,
)
from i18n import tr
from network import close_game_match_connections
from updater import check_for_updates, show_windows_toast
from bg_tracker import BgBoardTracker


def enable_dpi_awareness():
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(2)
    except Exception:
        try:
            ctypes.windll.user32.SetProcessDPIAware()
        except Exception:
            pass


def ensure_borderless_compatible():
    opts = os.path.join(os.environ.get("LOCALAPPDATA", ""), "Blizzard", "Hearthstone", "options.txt")
    if os.path.exists(opts):
        try:
            with open(opts, "r", encoding="utf-8", errors="ignore") as f:
                lines = f.readlines()
            changed = False
            for i, line in enumerate(lines):
                if line.strip().lower().startswith("fullscreen="):
                    if line.strip().lower() == "fullscreen=true":
                        lines[i] = "fullscreen=False\n"
                        changed = True
            if changed:
                with open(opts, "w", encoding="utf-8") as f:
                    f.writelines(lines)
        except Exception:
            pass


def terminate_previous_instances():
    current_pid = os.getpid()
    for proc in psutil.process_iter(["pid", "name", "cmdline"]):
        try:
            if proc.info["pid"] == current_pid:
                continue
            name = (proc.info["name"] or "").lower()
            if (OVERLAY_EXE.lower() in name or "hs_reconnect.exe" in name):
                proc.kill()
            elif "python" in name:
                cmdline = [arg.lower() for arg in (proc.info["cmdline"] or [])]
                if any("overlay.py" in arg for arg in cmdline):
                    proc.kill()
        except (psutil.NoSuchProcess, psutil.AccessDenied, psutil.ZombieProcess):
            pass


def install_font_safely():
    fonts_dir = os.path.join(os.environ.get("WINDIR", r"C:\Windows"), "Fonts")
    dst_font_path = os.path.join(fonts_dir, FONT_FILENAME)

    if os.path.exists(dst_font_path):
        ctypes.windll.gdi32.AddFontResourceW(dst_font_path)
        return

    os.makedirs(APPDATA_DIR, exist_ok=True)
    temp_font_path = os.path.join(APPDATA_DIR, FONT_FILENAME)

    local_bundled = os.path.join(get_base_dir(), FONT_FILENAME)
    if os.path.exists(local_bundled):
        try:
            shutil.copy2(local_bundled, temp_font_path)
        except Exception:
            pass

    if not os.path.exists(temp_font_path):
        try:
            req = urllib.request.Request(FONT_GITHUB_URL, headers={"User-Agent": "Mozilla/5.0"})
            with urllib.request.urlopen(req, timeout=8) as resp:
                data = resp.read()
                if len(data) > 10000:
                    with open(temp_font_path, "wb") as f:
                        f.write(data)
        except Exception:
            pass

    if os.path.exists(temp_font_path):
        try:
            shutil.copy2(temp_font_path, dst_font_path)
            ctypes.windll.gdi32.AddFontResourceW(dst_font_path)
            font_title = os.path.splitext(FONT_FILENAME)[0] + " (TrueType)"
            with winreg.OpenKey(
                winreg.HKEY_LOCAL_MACHINE,
                r"SOFTWARE\Microsoft\Windows NT\CurrentVersion\Fonts",
                0,
                winreg.KEY_SET_VALUE,
            ) as key:
                winreg.SetValueEx(key, font_title, 0, winreg.REG_SZ, FONT_FILENAME)
            ctypes.windll.user32.SendMessageW(0xFFFF, 0x001D, 0, 0)
        except Exception:
            pass
        if os.path.exists(temp_font_path):
            try:
                ctypes.windll.gdi32.AddFontResourceExW(temp_font_path, 0x10, 0)
            except Exception:
                pass

class ReconnectOverlay:
    def __init__(self):
        self.root = tk.Tk()
        self.root.withdraw()
        self.root.overrideredirect(True)
        self.root.attributes("-topmost", True)
        self.root.attributes("-alpha", 0.88)
        self.root.configure(bg="#1e1e1e")

        self.config = self.load_config()
        self.is_locked = self.config.get("locked", False)
        default_anim = "rainbow" if self.config.get("glow_enabled", True) else "white_static"
        self.anim_mode = self.config.get("anim_mode", default_anim)
        if self.anim_mode not in ("rainbow", "gold_wave", "pulse", "white_static", "cream_static"):
            self.anim_mode = "rainbow"
        self.concede_joke = self.config.get("concede_joke", True)
        self.experimental_features = self.config.get("experimental_features", False)
        self.rel_x = self.config.get("rel_x", None)
        self.rel_y = self.config.get("rel_y", None)
        self.last_rect = None
        self.last_pos = None

        self.state_lock = threading.Lock()
        self.is_running, self.is_visible, self.is_paused, self.hs_was_running, self.game_loaded, self.is_dragging = False, False, False, False, False, False
        self.hs_start_time, self.tip_win, self.tip_after_id = 0.0, None, None
        self.stop_event = threading.Event()
        self._offset_x, self._offset_y, self.my_pid, self.tray_icon = 0, 0, os.getpid(), None

        self.hs_font = self.pick_hs_font()
        self.ui_scale = 1.0
        self.btn_bg = "#2b2b2b"
        self.letter_ids = []
        self.btn = tk.Canvas(self.root, width=136, height=34, bg=self.btn_bg, highlightthickness=0, cursor="hand2")
        self.btn.pack(side=tk.LEFT)
        self.render_button_text("RECONNECT", "#f5e6c8")

        self.btn.bind("<Button-1>", lambda e: self.start_reconnect_thread())
        self.btn.bind("<Enter>", lambda e: self.btn.config(bg="#3c3f41") if not self.is_running else None)
        self.btn.bind("<Enter>", lambda e: (self.btn.config(bg="#3c3f41") if not self.is_running else None, self.schedule_tip(self.btn, tr("tip_btn"))), add="+")
        self.btn.bind("<Leave>", lambda e: (self.btn.config(bg=self.btn_bg) if not self.is_running else None, self.hide_tip()))
        self.btn.bind("<ButtonPress>", lambda e: self.hide_tip(), add="+")

        lock_text = "🔒" if self.is_locked else "🔓"
        lock_color = "#1e7e34" if self.is_locked else "#c95b00"
        self.lock_btn = tk.Button(self.root, text=lock_text, font=("Segoe UI", 10), bg=lock_color, fg="#ffffff", relief="flat", padx=6, pady=6, cursor="hand2", takefocus=0, command=self.toggle_lock)
        self.lock_btn.pack(side=tk.LEFT)
        self.lock_btn.bind("<Enter>", lambda e: self.schedule_tip(self.lock_btn, tr("tip_lock")))
        self.lock_btn.bind("<Leave>", lambda e: self.hide_tip())

        self.btn.bind("<ButtonPress-3>", self.start_move)
        self.btn.bind("<B3-Motion>", self.do_move)
        self.btn.bind("<ButtonRelease-3>", self.end_move)
        self.btn.bind("<Control-ButtonPress-2>", lambda e: self.quit_app())
        self.lock_btn.bind("<Control-ButtonPress-2>", lambda e: self.quit_app())

        pass
        self.root.update_idletasks()
        self.set_no_activate()
        self.bg_tracker = BgBoardTracker(self.root, lambda: self.experimental_features)
        self.start_tray_icon()
        self.schedule_background_update_check()
        self.check_first_launch_shortcut()
        threading.Thread(target=self.watch_concede_log, daemon=True).start()
        self.schedule_rainbow_wave()
        self.check_active_window()

    def render_button_text(self, text: str, color: str = "#f5e6c8"):
        self.btn.delete("all")
        self.letter_ids.clear()
        s = getattr(self, "ui_scale", 1.0)
        fnt_size = max(6, int(round(11 * s)))
        btn_h = max(18, int(round(34 * s)))
        if getattr(self, "_cached_fnt_size", None) != fnt_size: self._cached_fnt = tkfont.Font(family=self.hs_font, size=fnt_size, weight="bold"); self._cached_fnt_size = fnt_size
        fnt = self._cached_fnt
        widths = [fnt.measure(ch) for ch in text]
        total_w = sum(widths) + max(0, len(text) - 1)
        canvas_w = max(int(round(90 * s)), total_w + int(round(16 * s)))
        self.btn.config(width=canvas_w, height=btn_h)
        if hasattr(self, 'lock_btn'): self.lock_btn.config(font=("Segoe UI", max(6, int(round(10 * s)))), padx=max(2, int(round(6 * s))), pady=max(2, int(round(5 * s))))
        x = (canvas_w - total_w) / 2
        for ch, w in zip(text, widths):
            tid = self.btn.create_text(x + w / 2, btn_h / 2, text=ch, font=fnt, fill=color)
            self.letter_ids.append(tid)
            x += w + 1

    def schedule_rainbow_wave(self):
        self.render_button_text("RECONNECT", "#f5e6c8")
        self.root.after(1500, self.run_rainbow_step, 0)

    def run_rainbow_step(self, step: int):
        if self.anim_mode in ("white_static", "cream_static"):
            static_col = "#ffffff" if self.anim_mode == "white_static" else "#f5e6c8"
            if len(self.letter_ids) != len("RECONNECT"):
                self.render_button_text("RECONNECT", static_col)
            else:
                for tid in self.letter_ids:
                    self.btn.itemconfig(tid, fill=static_col)
            self.root.after(600, self.run_rainbow_step, 0)
            return
        if self.is_running or not self.is_visible:
            self.root.after(600, self.run_rainbow_step, 0)
            return
        if len(self.letter_ids) != len("RECONNECT"):
            self.render_button_text("RECONNECT", "#f5e6c8")

        if self.anim_mode == "gold_wave":
            palette = ("#ffffff", "#ffe57f", "#ffd54f", "#ffb300", "#d4a045")
            head = (step % 15) - 3
            for i, tid in enumerate(self.letter_ids):
                dist = abs(i - head)
                col = palette[dist] if dist < len(palette) else "#a88f63"
                self.btn.itemconfig(tid, fill=col)
            self.root.after(80, self.run_rainbow_step, (step + 1) % 15)
            return

        if self.anim_mode == "pulse":
            import math
            phase = (math.sin(step * math.pi / 18.0) + 1.0) * 0.5
            r = int(212 + (255 - 212) * phase)
            g = int(160 + (236 - 160) * phase)
            b = int(69 + (179 - 69) * phase)
            col = f"#{r:02x}{g:02x}{b:02x}"
            for tid in self.letter_ids:
                self.btn.itemconfig(tid, fill=col)
            self.root.after(75, self.run_rainbow_step, (step + 1) % 36)
            return

        for i, tid in enumerate(self.letter_ids):
            hue = ((step - i * 2) % 36) / 36.0
            r, g, b = colorsys.hsv_to_rgb(hue, 0.72, 0.96)
            self.btn.itemconfig(tid, fill=f"#{int(r*255):02x}{int(g*255):02x}{int(b*255):02x}")
        self.root.after(95, self.run_rainbow_step, (step + 1) % 36)

    def schedule_background_update_check(self):
        check_for_updates(self.root, silent=True, notify_callback=self.on_update_found_toast)
        self.root.after(60 * 60 * 1000, self.schedule_background_update_check)

    def on_update_found_toast(self, latest_tag: str):
        if self.config.get("notified_tag") == latest_tag:
            return
        self.config["notified_tag"] = latest_tag
        self.save_config()
        title = f"{APP_NAME} — Вышло обновление {latest_tag}"
        msg = "Нажмите на значок в трее → Проверить обновления, чтобы установить"
        show_windows_toast(title, msg)
        if self.tray_icon:
            try:
                self.tray_icon.notify(msg, title)
            except Exception:
                pass

    def check_first_launch_shortcut(self):
        deleted = False
        for desktop in get_desktop_paths():
            lnk = os.path.join(desktop, SHORTCUT_NAME)
            if os.path.exists(lnk):
                try: os.remove(lnk); deleted = True
                except Exception: pass
        if deleted and not self.config.get("welcomed", False):
            self.config["welcomed"] = True
            self.save_config()
            self.root.after(200, lambda: messagebox.showinfo(APP_NAME, "Теперь можно играть", parent=self.root))

    def load_tray_image(self) -> Image.Image:
        ico_path = os.path.join(get_base_dir(), "icon.ico")
        if os.path.exists(ico_path):
            try: return Image.open(ico_path)
            except Exception: pass
        img = Image.new("RGBA", (64, 64), (30, 30, 30, 255))
        draw = ImageDraw.Draw(img)
        draw.ellipse((8, 8, 56, 56), fill=(201, 91, 0, 255))
        draw.text((22, 18), "HS", fill=(255, 255, 255, 255))
        return img

    def start_tray_icon(self):
        menu = pystray.Menu(
            pystray.MenuItem(tr("tray_ver", ver=APP_VERSION), None, enabled=False),
            pystray.MenuItem(tr("tray_upd"), lambda i, it: self.root.after(0, lambda: check_for_updates(self.root, silent=False))),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem(lambda it: tr("tray_resume") if self.is_paused else tr("tray_pause"), lambda i, it: self.root.after(0, self.toggle_pause)),
            pystray.MenuItem(tr("tray_reset"), lambda i, it: self.root.after(0, self.reset_position)),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem(
                "\u0410\u043d\u0438\u043c\u0430\u0446\u0438\u044f \u043a\u043d\u043e\u043f\u043a\u0438",
                pystray.Menu(
                    pystray.MenuItem("\u0420\u0430\u0434\u0443\u0436\u043d\u044b\u0439 \u043f\u0435\u0440\u0435\u043b\u0438\u0432", lambda i, it: self.root.after(0, lambda: self.set_anim_mode("rainbow")), checked=lambda it: self.anim_mode == "rainbow", radio=True),
                    pystray.MenuItem("\u0417\u043e\u043b\u043e\u0442\u0430\u044f \u0432\u043e\u043b\u043d\u0430 (HS)", lambda i, it: self.root.after(0, lambda: self.set_anim_mode("gold_wave")), checked=lambda it: self.anim_mode == "gold_wave", radio=True),
                    pystray.MenuItem("\u0417\u043e\u043b\u043e\u0442\u0430\u044f \u043f\u0443\u043b\u044c\u0441\u0430\u0446\u0438\u044f", lambda i, it: self.root.after(0, lambda: self.set_anim_mode("pulse")), checked=lambda it: self.anim_mode == "pulse", radio=True),
                    pystray.MenuItem("\u0421\u0442\u0430\u0442\u0438\u0447\u043d\u0430\u044f \u0431\u0435\u043b\u0430\u044f (\u043a\u0430\u043a \u0432 \u0438\u0433\u0440\u0435)", lambda i, it: self.root.after(0, lambda: self.set_anim_mode("white_static")), checked=lambda it: self.anim_mode == "white_static", radio=True),
                    pystray.MenuItem("\u0421\u0442\u0430\u0442\u0438\u0447\u043d\u0430\u044f \u043a\u0440\u0435\u043c\u043e\u0432\u0430\u044f", lambda i, it: self.root.after(0, lambda: self.set_anim_mode("cream_static")), checked=lambda it: self.anim_mode == "cream_static", radio=True),
                )
            ),
            pystray.MenuItem("Шутка при сдаче", lambda i, it: self.root.after(0, self.toggle_concede_joke), checked=lambda it: self.concede_joke),
            pystray.MenuItem("Включить экспериментальные функции", lambda i, it: self.root.after(0, self.toggle_experimental), checked=lambda it: self.experimental_features),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem(tr("tray_exit"), lambda i, it: self.root.after(0, self.quit_app)),
        )
        self.tray_icon = pystray.Icon(APP_NAME, self.load_tray_image(), f"{APP_NAME} v{APP_VERSION}", menu)
        threading.Thread(target=self.tray_icon.run, daemon=True).start()

    def toggle_pause(self):
        self.is_paused = not self.is_paused
        if self.is_paused and self.is_visible:
            self.root.withdraw(); self.is_visible = False
        if self.tray_icon: self.tray_icon.update_menu()

    def toggle_experimental(self):
        self.experimental_features = not self.experimental_features
        if not self.experimental_features:
            try: self.bg_tracker.hide_popup()
            except Exception: pass
        self.save_config()
        if self.tray_icon: self.tray_icon.update_menu()

    def set_anim_mode(self, mode: str):
        self.anim_mode = mode
        self.save_config()
        if self.tray_icon: self.tray_icon.update_menu()

    def toggle_concede_joke(self):
        self.concede_joke = not self.concede_joke
        self.save_config()
        if self.tray_icon: self.tray_icon.update_menu()

    def reset_position(self):
        self.is_locked, self.rel_x, self.rel_y, self.last_pos = False, None, None, None
        self.lock_btn.config(text="🔓", bg="#c95b00")
        self.save_config()

    def quit_app(self):
        self.stop_event.set(); self.save_config()
        if self.tray_icon:
            try: self.tray_icon.stop()
            except Exception: pass
        self.root.destroy(); os._exit(0)

    def pick_hs_font(self) -> str:
        available = tkfont.families(self.root)
        for target in ["Belwe", "Belwe Bold", "Belwe Bd BT", "Belwe Cyrillic", "Georgia", "Palatino Linotype"]:
            for fam in available:
                if target.lower() in fam.lower(): return fam
        return "Georgia"

    def set_no_activate(self):
        try:
            hwnd = ctypes.windll.user32.GetParent(self.root.winfo_id()) or self.root.winfo_id()
            style = ctypes.windll.user32.GetWindowLongW(hwnd, -20)
            ctypes.windll.user32.SetWindowLongW(hwnd, -20, style | 0x08000000 | 0x00000080)
        except Exception: pass

    def is_hs_process_running(self) -> bool:
        for proc in psutil.process_iter(["name"]):
            try:
                if proc.info["name"] and proc.info["name"].lower() == PROCESS_NAME.lower(): return True
            except Exception: pass
        return False

    def prompt_cheat_dialog(self):
        top = tk.Toplevel(self.root)
        top.withdraw()
        top.attributes("-topmost", True)
        try:
            ans = messagebox.askyesno(APP_NAME, "Будете играть с читом? :)))", parent=top)
        finally:
            try: top.destroy()
            except Exception: pass
        if not ans:
            self.quit_app()

    def schedule_tip(self, widget, text: str):
        self.hide_tip()
        if self.is_dragging: return
        self.tip_after_id = self.root.after(500, lambda: self.show_tip(widget, text))

    def show_tip(self, widget, text: str):
        if not self.is_visible or self.is_dragging: return
        self.hide_tip()
        self.tip_win = tw = tk.Toplevel(self.root)
        tw.withdraw(); tw.overrideredirect(True); tw.attributes("-topmost", True); tw.attributes("-alpha", 0.94)
        tk.Label(tw, text=text, justify=tk.LEFT, bg="#181818", fg="#f5e6c8", font=("Segoe UI", 9), padx=8, pady=5, bd=1, relief="solid").pack()
        tw.update_idletasks()
        x = max(4, min(widget.winfo_rootx(), self.root.winfo_screenwidth() - tw.winfo_reqwidth() - 4))
        y = max(4, widget.winfo_rooty() - tw.winfo_reqheight() - 6)
        tw.geometry(f"+{x}+{y}"); tw.deiconify()

    def hide_tip(self):
        if self.tip_after_id:
            try: self.root.after_cancel(self.tip_after_id)
            except Exception: pass
            self.tip_after_id = None
        if self.tip_win:
            try: self.tip_win.destroy()
            except Exception: pass
            self.tip_win = None

    def is_menu_loaded(self) -> bool:
        if self.game_loaded: return True
        if self.hs_start_time and (time.time() - self.hs_start_time > 15):
            self.game_loaded = True; return True
        power_log = self.find_power_log()
        if power_log and self.hs_start_time:
            try:
                mtime = os.path.getmtime(power_log)
                if mtime >= self.hs_start_time - 2 and os.path.getsize(power_log) > 0 and (time.time() - mtime > 3.0):
                    self.game_loaded = True; return True
            except Exception: pass
        return False

    def find_power_log(self) -> str | None:
        for proc in psutil.process_iter(["name", "exe"]):
            try:
                if proc.info["name"] and proc.info["name"].lower() == PROCESS_NAME.lower() and proc.info.get("exe"):
                    logs_root = os.path.join(os.path.dirname(proc.info["exe"]), "Logs")
                    if os.path.exists(logs_root):
                        subdirs = [os.path.join(logs_root, d) for d in os.listdir(logs_root) if os.path.isdir(os.path.join(logs_root, d))]
                        if subdirs:
                            log_path = os.path.join(max(subdirs, key=os.path.getmtime), "Power.log")
                            if os.path.exists(log_path): return log_path
            except Exception: pass
        return None

    def watch_concede_log(self):
        current_log, file_obj, last_trigger, bg_state = None, None, 0.0, {}
        try:
            while not self.stop_event.is_set():
                try:
                    latest_log = self.find_power_log()
                    if latest_log and latest_log != current_log:
                        if file_obj: file_obj.close()
                        current_log = latest_log
                        file_obj = open(current_log, "r", encoding="utf-8", errors="ignore")
                        file_obj.seek(0, os.SEEK_END)
                    if file_obj:
                        line = file_obj.readline()
                        if not line: time.sleep(0.2); continue
                        try: self.bg_tracker.feed_log_line(line, bg_state)
                        except Exception: pass
                        if self.concede_joke and "tag=PLAYSTATE value=CONCEDED" in line and (time.time() - last_trigger > 10) and not self.is_running:
                            last_trigger = time.time()
                            threading.Thread(target=self.show_loh_easter_egg, daemon=True).start()
                    else: time.sleep(1.0)
                except Exception: time.sleep(1.0)
        finally:
            if file_obj:
                try: file_obj.close()
                except Exception: pass

    def show_loh_easter_egg(self):
        with self.state_lock:
            if self.is_running: return
            self.is_running = True
        try:
            self.update_btn("лох :)", "#6f42c1"); time.sleep(3.0); self.update_btn("RECONNECT", "#2b2b2b")
        finally:
            with self.state_lock: self.is_running = False

    def load_config(self) -> dict:
        if os.path.exists(CONFIG_FILE):
            try:
                with open(CONFIG_FILE, "r", encoding="utf-8") as f: return json.load(f)
            except Exception: pass
        return {}

    def save_config(self):
        os.makedirs(APPDATA_DIR, exist_ok=True)
        try:
            with open(CONFIG_FILE, "w", encoding="utf-8") as f:
                json.dump({"rel_x": self.rel_x, "rel_y": self.rel_y, "locked": self.is_locked, "welcomed": self.config.get("welcomed", False), "notified_tag": self.config.get("notified_tag", ""), "anim_mode": self.anim_mode, "glow_enabled": self.anim_mode not in ("white_static", "cream_static"), "concede_joke": self.concede_joke, "experimental_features": self.experimental_features}, f, indent=4)
        except Exception: pass

    def toggle_lock(self):
        self.is_locked = not self.is_locked
        if self.is_locked:
            self.lock_btn.config(text="🔒", bg="#1e7e34")
        else: self.lock_btn.config(text="🔓", bg="#c95b00")
        self.save_config()

    def get_hs_window_info(self):
        try:
            user32 = ctypes.windll.user32
            hwnd = user32.GetForegroundWindow()
            if not hwnd: return False, None
            pid = ctypes.c_ulong()
            user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
            if pid.value == 0: return False, None
            if pid.value == self.my_pid: return True, self.last_rect
            if psutil.Process(pid.value).name().lower() != PROCESS_NAME.lower(): return False, None
            crect = wintypes.RECT()
            user32.GetClientRect(hwnd, ctypes.byref(crect))
            pt = wintypes.POINT(0, 0)
            user32.ClientToScreen(hwnd, ctypes.byref(pt))
            cw, ch = crect.right - crect.left, crect.bottom - crect.top
            if cw <= 0 or ch <= 0: return False, None
            return True, wintypes.RECT(pt.x, pt.y, pt.x + cw, pt.y + ch)
        except Exception:
            return False, None

    def check_active_window(self):
        delay = 16
        try:
            if self.is_paused:
                delay = 250
                return
            hs_running = self.is_hs_process_running()
            if hs_running and not self.hs_was_running:
                self.hs_was_running, self.game_loaded, self.hs_start_time = True, False, time.time()
                self.prompt_cheat_dialog()
            elif not hs_running:
                self.hs_was_running, self.game_loaded, self.last_pos = False, False, None
                if self.is_visible:
                    self.hide_tip(); self.root.withdraw(); self.is_visible = False
                delay = 300
                return
            if not self.is_menu_loaded():
                delay = 200
                return

            focused, rect = self.get_hs_window_info()
            try: self.bg_tracker.update_game_rect(bool(focused), rect)
            except Exception: pass
            if self.is_running or focused:
                if not self.is_visible:
                    self.root.deiconify()
                    self.is_visible = True
                if rect:
                    self.last_rect = rect
                    win_w = max(200, rect.right - rect.left)
                    win_h = max(150, rect.bottom - rect.top)
                    new_scale = round(win_h / 1080.0, 2)
                    if abs(new_scale - self.ui_scale) >= 0.03:
                        self.ui_scale = new_scale
                        self.render_button_text("RECONNECT", "#f5e6c8")
                    if not self.is_dragging:
                        self.root.update_idletasks()
                        ov_w = self.root.winfo_reqwidth()
                        ov_h = self.root.winfo_reqheight()
                        if self.rel_x is not None and self.rel_y is not None:
                            tx = rect.left + int(self.rel_x * win_w)
                            ty = rect.top + int(self.rel_y * win_h)
                        else:
                            tx = rect.right - int(win_h * 0.184)
                            ty = rect.bottom - int(win_h * 0.044) - ov_h
                        if self.last_pos != (tx, ty):
                            self.last_pos = (tx, ty)
                            self.root.geometry(f"+{tx}+{ty}")
                    hwnd = ctypes.windll.user32.GetParent(self.root.winfo_id()) or self.root.winfo_id()
                    ctypes.windll.user32.SetWindowPos(hwnd, -1, 0, 0, 0, 0, 0x0001 | 0x0002 | 0x0010)
            elif self.is_visible:
                self.hide_tip(); self.root.withdraw(); self.is_visible = False; self.last_pos = None
        except Exception:
            pass
        finally:
            self.root.after(delay, self.check_active_window)

    def start_move(self, event):
        self.is_dragging = True; self.hide_tip()
        if not self.is_locked: self._offset_x, self._offset_y = event.x, event.y

    def do_move(self, event):
        if not self.is_locked:
            nx = self.root.winfo_x() + event.x - self._offset_x
            ny = self.root.winfo_y() + event.y - self._offset_y
            self.root.geometry(f"+{nx}+{ny}")

    def end_move(self, event):
        self.is_dragging = False
        if not self.is_locked and self.last_rect:
            win_w = max(200, self.last_rect.right - self.last_rect.left)
            win_h = max(150, self.last_rect.bottom - self.last_rect.top)
            self.rel_x = round(max(0.0, min(0.95, (self.root.winfo_x() - self.last_rect.left) / win_w)), 4)
            self.rel_y = round(max(0.0, min(0.95, (self.root.winfo_y() - self.last_rect.top) / win_h)), 4)
            self.save_config()

    def start_reconnect_thread(self):
        if not self.is_running: threading.Thread(target=self.reconnect_logic, daemon=True).start()

    def reconnect_logic(self):
        with self.state_lock:
            if self.is_running: return
            self.is_running = True
        try:
            self.update_btn("RESETTING...", "#c95b00")
            if close_game_match_connections() == 0: self.update_btn("NOT IN MATCH", "#8b0000"); time.sleep(1.5)
            else: self.update_btn("DONE!", "#1e7e34"); time.sleep(1.0)
            self.update_btn("RECONNECT", "#2b2b2b")
        finally:
            with self.state_lock: self.is_running = False

    def update_btn(self, text: str, bg_color: str):
        self.root.after(0, lambda: (self.btn.config(bg=bg_color), self.render_button_text(text, "#f5e6c8")))

    def run(self): self.root.mainloop()


if __name__ == "__main__":
    enable_dpi_awareness()
    ensure_borderless_compatible()
    terminate_previous_instances()
    install_font_safely()
    ReconnectOverlay().run()
