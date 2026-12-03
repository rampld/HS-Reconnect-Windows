import ctypes
import os
import shutil
import subprocess
import sys
import time
import tkinter as tk
from tkinter import messagebox
import winreg
import psutil

from i18n import tr
from config import (
    APP_NAME, APPDATA_DIR, INSTALL_DIR, OVERLAY_EXE, SHORTCUT_NAME,
    TASK_NAME, UNINSTALL_REG_PATH, get_desktop_paths,
    get_start_menu_programs_dir, is_admin,
)


def elevate_if_needed():
    if not is_admin():
        params = " ".join(f'"{arg}"' for arg in sys.argv[1:])
        ctypes.windll.shell32.ShellExecuteW(None, "runas", sys.executable, params, None, 1)
        sys.exit(0)


def stop_overlay():
    for proc in psutil.process_iter(["name", "cmdline"]):
        try:
            name = (proc.info["name"] or "").lower()
            if OVERLAY_EXE.lower() in name or "hs_reconnect.exe" in name:
                proc.kill()
            elif "python" in name and any("overlay.py" in a.lower() for a in (proc.info["cmdline"] or [])):
                proc.kill()
        except Exception:
            pass
    time.sleep(0.6)


def remove_shortcuts_and_registry():
    subprocess.run(
        ["schtasks", "/Delete", "/TN", TASK_NAME, "/F"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        creationflags=subprocess.CREATE_NO_WINDOW,
    )
    for desktop in get_desktop_paths():
        lnk = os.path.join(desktop, SHORTCUT_NAME)
        if os.path.exists(lnk):
            try: os.remove(lnk)
            except Exception: pass

    start_menu_dir = os.path.join(get_start_menu_programs_dir(), APP_NAME)
    if os.path.exists(start_menu_dir):
        shutil.rmtree(start_menu_dir, ignore_errors=True)

    if os.path.exists(APPDATA_DIR):
        shutil.rmtree(APPDATA_DIR, ignore_errors=True)

    for access in (winreg.KEY_ALL_ACCESS, winreg.KEY_ALL_ACCESS | winreg.KEY_WOW64_64KEY):
        try:
            winreg.DeleteKeyEx(winreg.HKEY_LOCAL_MACHINE, UNINSTALL_REG_PATH, access, 0)
        except Exception:
            try: winreg.DeleteKey(winreg.HKEY_LOCAL_MACHINE, UNINSTALL_REG_PATH)
            except Exception: pass


def schedule_self_deletion():
    pid = os.getpid()
    ps_cmd = (
        f"Wait-Process -Id {pid} -ErrorAction SilentlyContinue; "
        f"Start-Sleep -Milliseconds 600; "
        f"Remove-Item -LiteralPath '{INSTALL_DIR}' -Recurse -Force -ErrorAction SilentlyContinue"
    )
    subprocess.Popen(
        ["powershell.exe", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps_cmd],
        cwd=os.environ.get("TEMP", "C:\\"),
        creationflags=subprocess.CREATE_NO_WINDOW,
    )


def main():
    elevate_if_needed()
    root = tk.Tk(); root.withdraw(); root.attributes("-topmost", True)
    if not messagebox.askyesno(f"Удаление {APP_NAME}", f"Полностью удалить {APP_NAME} и все файлы программы с компьютера?", parent=root):
        return
    stop_overlay()
    remove_shortcuts_and_registry()
    messagebox.showinfo("Удаление завершено", f"Программа {APP_NAME} и все её компоненты были успешно удалены.", parent=root)
    root.destroy()
    schedule_self_deletion()
    os._exit(0)


if __name__ == "__main__":
    main()
