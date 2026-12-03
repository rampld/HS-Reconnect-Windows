import os
import shutil
import subprocess
import time
import tkinter as tk
from tkinter import messagebox
import winreg
import psutil

from i18n import tr
from config import (
    APP_NAME, INSTALL_DIR, OVERLAY_EXE, SHORTCUT_NAME, TASK_NAME,
    UNINSTALL_EXE, UNINSTALL_REG_PATH, get_bundled_path,
    get_desktop_paths, get_start_menu_programs_dir, is_admin,
)


def stop_running_processes():
    for proc in psutil.process_iter(["name", "cmdline"]):
        try:
            name = (proc.info["name"] or "").lower()
            if (OVERLAY_EXE.lower() in name or "hs_reconnect.exe" in name) or UNINSTALL_EXE.lower() in name:
                proc.kill()
            elif "python" in name and any("overlay.py" in a.lower() for a in (proc.info["cmdline"] or [])):
                proc.kill()
        except Exception:
            pass
    time.sleep(0.7)


def safe_copy_file(src: str, dst: str, retries: int = 5):
    for i in range(retries):
        try:
            shutil.copy2(src, dst)
            return
        except PermissionError:
            if i == retries - 1: raise
            time.sleep(0.5)


def create_shortcut(target_path: str, shortcut_path: str, icon_path: str, working_dir: str, arguments: str = "", run_as_admin: bool = False):
    ps_script = f"$WshShell = New-Object -comObject WScript.Shell; $Shortcut = $WshShell.CreateShortcut('{shortcut_path}'); $Shortcut.TargetPath = '{target_path}'; $Shortcut.WorkingDirectory = '{working_dir}';"
    if arguments: ps_script += f" $Shortcut.Arguments = '{arguments}';"
    if os.path.exists(icon_path): ps_script += f" $Shortcut.IconLocation = '{icon_path}';"
    ps_script += " $Shortcut.Save()"
    subprocess.run(["powershell", "-NoProfile", "-Command", ps_script], creationflags=subprocess.CREATE_NO_WINDOW)
    if run_as_admin and os.path.exists(shortcut_path):
        with open(shortcut_path, "r+b") as f:
            data = bytearray(f.read())
            if len(data) > 21:
                data[21] |= 0x20
                f.seek(0)
                f.write(data)


def register_autostart_task(exe_path: str):
    subprocess.run(["schtasks", "/Delete", "/TN", TASK_NAME, "/F"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=subprocess.CREATE_NO_WINDOW)
    ps_task = (
        f"$action = New-ScheduledTaskAction -Execute '{exe_path}'; "
        f"$trigger = New-ScheduledTaskTrigger -AtLogOn; "
        f"$principal = New-ScheduledTaskPrincipal -UserId \"$env:USERDOMAIN\\$env:USERNAME\" -LogonType Interactive -RunLevel Highest; "
        f"$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit (New-TimeSpan -Days 0); "
        f"Register-ScheduledTask -TaskName '{TASK_NAME}' -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force"
    )
    subprocess.run(["powershell", "-NoProfile", "-Command", ps_task], creationflags=subprocess.CREATE_NO_WINDOW)


def register_in_windows_apps(uninstall_exe_path: str, icon_path: str):
    try:
        with winreg.CreateKey(winreg.HKEY_LOCAL_MACHINE, UNINSTALL_REG_PATH) as key:
            winreg.SetValueEx(key, "DisplayName", 0, winreg.REG_SZ, APP_NAME)
            winreg.SetValueEx(key, "DisplayIcon", 0, winreg.REG_SZ, icon_path)
            winreg.SetValueEx(key, "InstallLocation", 0, winreg.REG_SZ, INSTALL_DIR)
            winreg.SetValueEx(key, "UninstallString", 0, winreg.REG_SZ, f'"{uninstall_exe_path}"')
            winreg.SetValueEx(key, "Publisher", 0, winreg.REG_SZ, APP_NAME)
            winreg.SetValueEx(key, "NoModify", 0, winreg.REG_DWORD, 1)
            winreg.SetValueEx(key, "NoRepair", 0, winreg.REG_DWORD, 1)
    except Exception:
        pass


def main():
    root = tk.Tk(); root.withdraw(); root.attributes("-topmost", True)
    if not is_admin():
        messagebox.showerror("Ошибка прав доступа", "Запустите установщик от имени администратора!")
        return

    src_overlay, src_uninstall, src_icon = get_bundled_path(OVERLAY_EXE), get_bundled_path(UNINSTALL_EXE), get_bundled_path("icon.ico")
    if not os.path.exists(src_overlay) or not os.path.exists(src_uninstall):
        messagebox.showerror("Ошибка", "Внутри установщика не найдены файлы программы!")
        return

    stop_running_processes()
    os.makedirs(INSTALL_DIR, exist_ok=True)
    dst_overlay, dst_uninstall, dst_icon = os.path.join(INSTALL_DIR, OVERLAY_EXE), os.path.join(INSTALL_DIR, UNINSTALL_EXE), os.path.join(INSTALL_DIR, "icon.ico")

    safe_copy_file(src_overlay, dst_overlay)
    safe_copy_file(src_uninstall, dst_uninstall)
    if os.path.exists(src_icon): safe_copy_file(src_icon, dst_icon)

    register_autostart_task(dst_overlay)
    register_in_windows_apps(dst_uninstall, dst_icon)

    desktops = get_desktop_paths()
    if desktops:
        create_shortcut(dst_overlay, os.path.join(desktops[0], SHORTCUT_NAME), dst_icon, INSTALL_DIR, run_as_admin=True)

    start_menu_dir = os.path.join(get_start_menu_programs_dir(), APP_NAME)
    os.makedirs(start_menu_dir, exist_ok=True)
    create_shortcut("schtasks.exe", os.path.join(start_menu_dir, f"{APP_NAME}.lnk"), dst_icon, INSTALL_DIR, arguments=f'/Run /TN "{TASK_NAME}"')
    create_shortcut(dst_uninstall, os.path.join(start_menu_dir, f"Удалить {APP_NAME}.lnk"), dst_icon, INSTALL_DIR, run_as_admin=True)

    messagebox.showinfo(
        "Установка завершена",
        f"Программа установлена в:\n{INSTALL_DIR}\n\n"
        "• На Рабочем столе создан одноразовый ярлык «HS Reconnect».\n"
        "• В меню «Пуск» добавлен постоянный ярлык для повторного запуска.\n"
        "• Деинсталлятор находится в папке программы и в «Установке и удалении программ».",
    )


if __name__ == "__main__":
    main()
