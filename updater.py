import os
import subprocess
import sys
import tempfile
import threading
from tkinter import messagebox

from config import APP_NAME, APP_VERSION, GITHUB_REPO, INSTALL_DIR, OTA_BIN_NAME, OVERLAY_EXE
from i18n import tr


def parse_version(tag: str) -> tuple[int, ...]:
    clean = tag.strip().lstrip("vV")
    parts = []
    for p in clean.split("."):
        num = "".join(ch for ch in p if ch.isdigit())
        parts.append(int(num) if num else 0)
    return tuple(parts)


def run_curl(args: list[str], timeout: int = 15) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["curl.exe", "-sSLk", "-A", "Mozilla/5.0", "--connect-timeout", "10", *args],
        capture_output=True,
        text=True,
        timeout=timeout,
        creationflags=subprocess.CREATE_NO_WINDOW,
    )


def fetch_latest_tag() -> str:
    url = f"https://github.com{GITHUB_REPO}/releases/latest"
    res = run_curl(["-o", "NUL", "-w", "%{url_effective}", url])
    if res.returncode != 0:
        res = run_curl(["--doh-url", "https://dns.google/dns-query", "-o", "NUL", "-w", "%{url_effective}", url])
    if res.returncode != 0:
        raise RuntimeError(res.stderr.strip() or f"curl error {res.returncode}")

    final_url = res.stdout.strip()
    if "/releases/tag/" in final_url:
        return final_url.split("/releases/tag/")[-1].strip("/")
    raise RuntimeError("Releases not found")


def show_windows_toast(title: str, message: str):
    try:
        t_esc = title.replace("'", "''").replace('"', '')
        m_esc = message.replace("'", "''").replace('"', '')
        ps_script = (
            "[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] > $null;"
            "$tpl = [Windows.UI.Notifications.ToastNotificationManager]::GetTemplateContent([Windows.UI.Notifications.ToastTemplateType]::ToastText02);"
            "$nodes = $tpl.GetElementsByTagName('text');"
            f"$nodes.Item(0).AppendChild($tpl.CreateTextNode('{t_esc}')) > $null;"
            f"$nodes.Item(1).AppendChild($tpl.CreateTextNode('{m_esc}')) > $null;"
            "$toast = [Windows.UI.Notifications.ToastNotification]::new($tpl);"
            "[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier('{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\\WindowsPowerShell\\v1.0\\powershell.exe').Show($toast);"
        )
        subprocess.Popen(
            ["powershell.exe", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps_script],
            creationflags=subprocess.CREATE_NO_WINDOW,
        )
    except Exception:
        pass


def check_for_updates(root, silent: bool = True, notify_callback=None):
    def worker():
        try:
            latest_tag = fetch_latest_tag()
            if parse_version(latest_tag) <= parse_version(APP_VERSION):
                if not silent:
                    root.after(0, lambda: messagebox.showinfo(APP_NAME, tr("upd_latest", ver=APP_VERSION), parent=root))
                return

            download_url = f"https://github.com{GITHUB_REPO}/releases/download/{latest_tag}/{OTA_BIN_NAME}"

            if silent:
                if notify_callback:
                    root.after(0, lambda: notify_callback(latest_tag))
                else:
                    show_windows_toast(
                        f"{APP_NAME} — Доступно обновление {latest_tag}",
                        "Откройте меню трея → Проверить обновления, чтобы установить",
                    )
                return

            def ask_and_apply():
                ans = messagebox.askyesno(
                    tr("upd_title", app=APP_NAME),
                    tr("upd_avail", new=latest_tag, cur=APP_VERSION),
                    parent=root,
                )
                if ans:
                    threading.Thread(target=download_and_replace, args=(download_url, root), daemon=True).start()

            root.after(0, ask_and_apply)
        except Exception as err:
            if not silent:
                msg = str(err)
                root.after(0, lambda: messagebox.showwarning(APP_NAME, tr("upd_check_err", err=msg), parent=root))

    threading.Thread(target=worker, daemon=True).start()


def download_and_replace(url: str, root):
    try:
        tmp_exe = os.path.join(tempfile.gettempdir(), "overlay_update.exe")
        if os.path.exists(tmp_exe):
            os.remove(tmp_exe)

        res = run_curl(["-w", "%{http_code}", "-o", tmp_exe, url], timeout=60)
        http_code = res.stdout.strip()
        if res.returncode != 0 or http_code != "200" or not os.path.exists(tmp_exe) or os.path.getsize(tmp_exe) < 100_000:
            if os.path.exists(tmp_exe):
                os.remove(tmp_exe)
            res = run_curl(["--doh-url", "https://dns.google/dns-query", "-w", "%{http_code}", "-o", tmp_exe, url], timeout=60)
            http_code = res.stdout.strip()

        if not os.path.exists(tmp_exe) or os.path.getsize(tmp_exe) < 100_000:
            detail = res.stderr.strip() or f"HTTP {http_code} ({url})"
            raise RuntimeError(detail)

        target_exe = sys.executable if getattr(sys, "frozen", False) else os.path.join(INSTALL_DIR, OVERLAY_EXE)
        bat_path = os.path.join(tempfile.gettempdir(), "hs_reconnect_update.bat")
        bat_code = (
            "@echo off\r\n"
            "set \"_PYI_PARENT_PROCESS_LEVEL=\"\r\n"
            "set \"_PYI_APPLICATION_HOME_DIR=\"\r\n"
            "set \"_PYI_ARCHIVE_FILE=\"\r\n"
            "timeout /t 2 /nobreak > nul\r\n"
            f'taskkill /F /IM "{OVERLAY_EXE}" > nul 2>&1\r\n'
            "timeout /t 1 /nobreak > nul\r\n"
            f'move /Y "{tmp_exe}" "{target_exe}" > nul\r\n'
            f'schtasks /Run /TN "HS_Reconnect_Auto" > nul 2>&1 || start "" "{target_exe}"\r\n'
            'del "%~f0"\r\n'
        )
        with open(bat_path, "w", encoding="cp866") as f:
            f.write(bat_code)

        subprocess.Popen(["cmd.exe", "/c", bat_path], creationflags=subprocess.CREATE_NO_WINDOW)
        os._exit(0)
    except Exception as err:
        msg = str(err)
        root.after(0, lambda: messagebox.showerror(APP_NAME, tr("upd_dl_err", err=msg), parent=root))
