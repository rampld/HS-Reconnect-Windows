import colorsys
import math
import os
import subprocess
import sys
import tkinter as tk
from tkinter import colorchooser, font as tkfont, messagebox
from config import APP_NAME, APP_VERSION, INSTALL_DIR, OVERLAY_EXE, TASK_NAME, is_admin
from i18n import get_language, set_language, tr
from updater import check_for_updates



def is_autostart_enabled() -> bool:
    res = subprocess.run(
        ["schtasks", "/Query", "/TN", TASK_NAME],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        creationflags=subprocess.CREATE_NO_WINDOW,
    )
    return res.returncode == 0


def set_autostart_enabled(enabled: bool, parent=None) -> bool:
    if enabled and not is_admin():
        msg = (
            "\u0414\u043b\u044f \u0432\u043a\u043b\u044e\u0447\u0435\u043d\u0438\u044f \u0430\u0432\u0442\u043e\u0437\u0430\u043f\u0443\u0441\u043a\u0430 \u0437\u0430\u043f\u0443\u0441\u0442\u0438\u0442\u0435 \u043f\u0440\u043e\u0433\u0440\u0430\u043c\u043c\u0443 \u043e\u0442 \u0438\u043c\u0435\u043d\u0438 \u0430\u0434\u043c\u0438\u043d\u0438\u0441\u0442\u0440\u0430\u0442\u043e\u0440\u0430."
            if get_language() == "ru" else
            "Please run HS Reconnect as Administrator to enable Windows startup."
        )
        messagebox.showerror(APP_NAME, msg, parent=parent)
        return False

    subprocess.run(
        ["schtasks", "/Delete", "/TN", TASK_NAME, "/F"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        creationflags=subprocess.CREATE_NO_WINDOW,
    )
    if enabled:
        exe_path = sys.executable if getattr(sys, "frozen", False) else os.path.join(INSTALL_DIR, OVERLAY_EXE)
        ps_task = (
            f"$action = New-ScheduledTaskAction -Execute '{exe_path}'; "
            f"$trigger = New-ScheduledTaskTrigger -AtLogOn; "
            f"$principal = New-ScheduledTaskPrincipal -UserId \"$env:USERDOMAIN\\$env:USERNAME\" -LogonType Interactive -RunLevel Highest; "
            f"$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit (New-TimeSpan -Days 0); "
            f"Register-ScheduledTask -TaskName '{TASK_NAME}' -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force"
        )
        res = subprocess.run(["powershell", "-NoProfile", "-Command", ps_task], creationflags=subprocess.CREATE_NO_WINDOW)
        return res.returncode == 0
    return True


def open_settings_dialog(app):
    if getattr(app, "settings_win", None) and app.settings_win.winfo_exists():
        app.settings_win.lift()
        app.settings_win.focus_force()
        return

    orig_mode = app.anim_mode
    orig_color = app.custom_color
    orig_joke = app.concede_joke
    orig_exp = app.experimental_features
    orig_lang = get_language()

    win = tk.Toplevel(app.root)
    app.settings_win = win
    win.title(tr("set_title", app=APP_NAME, ver=APP_VERSION))
    win.configure(bg="#181818")
    win.resizable(False, False)
    win.attributes("-topmost", True)

    w, h = 420, 600
    sx = (win.winfo_screenwidth() - w) // 2
    sy = (win.winfo_screenheight() - h) // 2
    win.geometry(f"{w}x{h}+{sx}+{sy}")

    lang_row = tk.Frame(win, bg="#181818")
    lang_row.pack(padx=24, pady=(12, 4), fill=tk.X)

    lbl_lang = tk.Label(lang_row, text=tr("set_lang"), bg="#181818", fg="#cccccc", font=("Segoe UI", 9))
    lbl_lang.pack(side=tk.LEFT)

    lang_var = tk.StringVar(value=get_language())

    def on_lang_switch():
        new_l = lang_var.get()
        set_language(new_l)
        app.language = new_l
        win.destroy()
        app.settings_win = None
        if hasattr(app, "refresh_tray_menu"):
            app.refresh_tray_menu()
        open_settings_dialog(app)

    for code, title in (("ru", "\u0420\u0443\u0441\u0441\u043a\u0438\u0439"), ("en", "English")):
        tk.Radiobutton(
            lang_row, text=title, variable=lang_var, value=code, command=on_lang_switch,
            bg="#181818", fg="#f5e6c8", selectcolor="#2a2a2a", activebackground="#181818",
            activeforeground="#ffffff", font=("Segoe UI", 9, "bold"),
        ).pack(side=tk.LEFT, padx=(10, 0))

    tk.Frame(win, bg="#303030", height=1).pack(fill=tk.X, padx=20, pady=6)

    tk.Label(
        win, text=tr("set_preview"),
        bg="#181818", fg="#f5e6c8", font=("Segoe UI", 10, "bold"),
    ).pack(pady=(4, 6))

    preview_frame = tk.Frame(win, bg="#0d0d0d", bd=1, relief="solid", padx=24, pady=12)
    preview_frame.pack(padx=20, fill=tk.X)

    prev_canvas = tk.Canvas(preview_frame, width=210, height=38, bg="#0d0d0d", highlightthickness=0)
    prev_canvas.pack()

    prev_fnt = tkfont.Font(family=app._cached_fnt.cget("family"), size=14, weight="bold")
    letters = "RECONNECT"
    widths = [prev_fnt.measure(ch) for ch in letters]
    total_w = sum(widths) + (len(letters) - 1)
    px = (210 - total_w) / 2
    prev_ids = []
    for ch, lw in zip(letters, widths):
        tid = prev_canvas.create_text(px + lw / 2, 19, text=ch, font=prev_fnt, fill="#ffffff")
        prev_ids.append(tid)
        px += lw + 1

    mode_var = tk.StringVar(value=app.anim_mode)
    color_var = tk.StringVar(value=app.custom_color)
    joke_var = tk.BooleanVar(value=app.concede_joke)
    exp_var = tk.BooleanVar(value=app.experimental_features)
    auto_var = tk.BooleanVar(value=is_autostart_enabled())

    def on_mode_change(*_):
        app.anim_mode = mode_var.get()
        app.custom_color = color_var.get()

    modes_box = tk.Frame(win, bg="#181818")
    modes_box.pack(padx=24, pady=(10, 2), fill=tk.X)

    options = [
        ("rainbow", tr("set_anim_rainbow")),
        ("gold_wave", tr("set_anim_gold_wave")),
        ("pulse", tr("set_anim_pulse")),
        ("white_static", tr("set_anim_white")),
        ("custom_static", tr("set_anim_custom")),
    ]
    for val, label in options:
        tk.Radiobutton(
            modes_box, text=label, variable=mode_var, value=val, command=on_mode_change,
            bg="#181818", fg="#e0e0e0", selectcolor="#2a2a2a", activebackground="#181818",
            activeforeground="#ffffff", font=("Segoe UI", 9), anchor="w",
        ).pack(fill=tk.X, pady=1)

    color_row = tk.Frame(modes_box, bg="#181818")
    color_row.pack(fill=tk.X, padx=(22, 0), pady=(2, 4))

    swatch = tk.Label(color_row, bg=color_var.get(), width=3, relief="solid", bd=1)
    swatch.pack(side=tk.LEFT)

    def pick_custom_color():
        chosen = colorchooser.askcolor(color=color_var.get(), title=tr("set_color_title"), parent=win)
        if chosen and chosen[1]:
            color_var.set(chosen[1])
            swatch.config(bg=chosen[1])
            mode_var.set("custom_static")
            on_mode_change()

    tk.Button(
        color_row, text=tr("set_pick_color"), command=pick_custom_color,
        bg="#2b2b2b", fg="#ffffff", activebackground="#3c3c3c", activeforeground="#ffffff",
        relief="flat", padx=10, pady=2, font=("Segoe UI", 8),
    ).pack(side=tk.LEFT, padx=8)

    tk.Frame(win, bg="#303030", height=1).pack(fill=tk.X, padx=20, pady=6)

    chk_box = tk.Frame(win, bg="#181818")
    chk_box.pack(padx=24, fill=tk.X)

    tk.Checkbutton(
        chk_box, text=tr("set_autostart"), variable=auto_var,
        bg="#181818", fg="#e0e0e0", selectcolor="#2a2a2a", activebackground="#181818",
        activeforeground="#ffffff", font=("Segoe UI", 9), anchor="w",
    ).pack(fill=tk.X)

    tk.Checkbutton(
        chk_box, text=tr("set_joke"), variable=joke_var,
        bg="#181818", fg="#e0e0e0", selectcolor="#2a2a2a", activebackground="#181818",
        activeforeground="#ffffff", font=("Segoe UI", 9), anchor="w",
    ).pack(fill=tk.X)

    tk.Checkbutton(
        chk_box, text=tr("set_exp"), variable=exp_var,
        bg="#181818", fg="#e0e0e0", selectcolor="#2a2a2a", activebackground="#181818",
        activeforeground="#ffffff", font=("Segoe UI", 9), anchor="w",
    ).pack(fill=tk.X)

    tk.Frame(win, bg="#303030", height=1).pack(fill=tk.X, padx=20, pady=8)

    actions_box = tk.Frame(win, bg="#181818")
    actions_box.pack(padx=24, fill=tk.X)

    pause_btn = tk.Button(
        actions_box,
        text=tr("set_resume") if app.is_paused else tr("set_pause"),
        bg="#2b2b2b", fg="#ffffff", activebackground="#3c3c3c", activeforeground="#ffffff",
        relief="flat", padx=10, pady=4, font=("Segoe UI", 8),
    )

    def on_toggle_pause():
        app.toggle_pause()
        pause_btn.config(text=tr("set_resume") if app.is_paused else tr("set_pause"))

    pause_btn.config(command=on_toggle_pause)
    pause_btn.pack(side=tk.LEFT, expand=True, fill=tk.X, padx=(0, 4))

    tk.Button(
        actions_box, text=tr("set_reset"), command=app.reset_position,
        bg="#2b2b2b", fg="#ffffff", activebackground="#3c3c3c", activeforeground="#ffffff",
        relief="flat", padx=10, pady=4, font=("Segoe UI", 8),
    ).pack(side=tk.LEFT, expand=True, fill=tk.X, padx=(4, 0))

    tk.Button(
        win, text=tr("set_check_upd"), command=lambda: check_for_updates(win, silent=False),
        bg="#243447", fg="#8ecae6", activebackground="#2f455e", activeforeground="#ffffff",
        relief="flat", padx=12, pady=5, font=("Segoe UI", 8, "bold"),
    ).pack(padx=24, pady=(6, 2), fill=tk.X)

    def animate_preview(step=0):
        if not win.winfo_exists():
            return
        m = mode_var.get()
        if m in ("white_static", "cream_static", "custom_static"):
            col = "#ffffff" if m == "white_static" else ("#f5e6c8" if m == "cream_static" else color_var.get())
            for tid in prev_ids:
                prev_canvas.itemconfig(tid, fill=col)
        elif m == "gold_wave":
            palette = ("#ffffff", "#ffe57f", "#ffd54f", "#ffb300", "#d4a045")
            head = (step % 15) - 3
            for i, tid in enumerate(prev_ids):
                dist = abs(i - head)
                col = palette[dist] if dist < len(palette) else "#a88f63"
                prev_canvas.itemconfig(tid, fill=col)
        elif m == "pulse":
            phase = (math.sin(step * math.pi / 18.0) + 1.0) * 0.5
            r = int(212 + (255 - 212) * phase)
            g = int(160 + (236 - 160) * phase)
            b = int(69 + (179 - 69) * phase)
            col = f"#{r:02x}{g:02x}{b:02x}"
            for tid in prev_ids:
                prev_canvas.itemconfig(tid, fill=col)
        else:
            for i, tid in enumerate(prev_ids):
                hue = ((step - i * 2) % 36) / 36.0
                r, g, b = colorsys.hsv_to_rgb(hue, 0.72, 0.96)
                prev_canvas.itemconfig(tid, fill=f"#{int(r*255):02x}{int(g*255):02x}{int(b*255):02x}")
        win.after(85, animate_preview, (step + 1) % 36)

    animate_preview(0)

    btn_row = tk.Frame(win, bg="#181818")
    btn_row.pack(pady=(12, 12))

    def on_save():
        app.language = lang_var.get()
        set_language(app.language)
        app.anim_mode = mode_var.get()
        app.custom_color = color_var.get()
        set_autostart_enabled(auto_var.get(), parent=win)
        app.concede_joke = joke_var.get()
        app.experimental_features = exp_var.get()
        if not app.experimental_features:
            try:
                app.bg_tracker.hide_popup()
            except Exception:
                pass
        if hasattr(app, "refresh_tray_menu"):
            app.refresh_tray_menu()
        app.save_config()
        win.destroy()

    def on_cancel():
        app.language = orig_lang
        set_language(orig_lang)
        if hasattr(app, "refresh_tray_menu"):
            app.refresh_tray_menu()
        app.anim_mode = orig_mode
        app.custom_color = orig_color
        app.concede_joke = orig_joke
        app.experimental_features = orig_exp
        win.destroy()

    win.protocol("WM_DELETE_WINDOW", on_cancel)

    tk.Button(
        btn_row, text=tr("set_save"), command=on_save,
        bg="#c95b00", fg="#ffffff", activebackground="#e06800", activeforeground="#ffffff",
        relief="flat", padx=18, pady=5, font=("Segoe UI", 9, "bold"),
    ).pack(side=tk.LEFT, padx=8)

    tk.Button(
        btn_row, text=tr("set_cancel"), command=on_cancel,
        bg="#2b2b2b", fg="#cccccc", activebackground="#3c3c3c", activeforeground="#ffffff",
        relief="flat", padx=16, pady=5, font=("Segoe UI", 9),
    ).pack(side=tk.LEFT, padx=8)
