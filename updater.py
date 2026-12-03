import json
import os
import subprocess
import sys
import tempfile
import threading
import urllib.request
from tkinter import messagebox

from config import APP_NAME, APP_VERSION, GITHUB_REPO, INSTALL_DIR, OTA_BIN_NAME, OVERLAY_EXE
from i18n import tr

DOH_GOOGLE = "https://" + "dns.google" + "/dns-query"
DOH_CF = "https://" + "cloudflare-dns.com" + "/dns-query"
DOH_RESOLVE_JSON = "https://" + "dns.google" + "/resolve?name={host}&type=A"


def parse_version(tag: str) -> tuple[int, ...]:
    clean = tag.strip().lstrip("vV")
    parts = []
    for p in clean.split("."):
        num = "".join(ch for ch in p if ch.isdigit())
        parts.append(int(num) if num else 0)
    return tuple(parts)


def resolve_via_doh(host: str) -> str | None:
    try:
        req = urllib.request.Request(DOH_RESOLVE_JSON.format(host=host), headers={"Accept": "application/dns-json", "User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(req, timeout=6) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        for ans in data.get("Answer", []):
            if ans.get("type") == 1 and ans.get("data"):
                return ans["data"]
    except Exception:
        pass
    return None


def build_resolve_args() -> list[str]:
    args = []
    for h in ("github.com", "://githubusercontent.com", "://githubusercontent.com"):
        ip = resolve_via_doh(h)
        if ip:
            args += ["--resolve", f"{h}:443:{ip}"]
    return args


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
    attempts = [
        ["-o", "NUL", "-w", "%{url_effective}", url],
        ["--doh-url", DOH_GOOGLE, "-o", "NUL", "-w", "%{url_effective}", url],
        ["--doh-url", DOH_CF, "-o", "NUL", "-w", "%{url_effective}", url],
    ]
    last_err = ""
    for cmd in attempts:
        res = run_curl(cmd)
        if res.returncode == 0 and "/releases/tag/" in res.stdout:
            return res.stdout.strip().split("/releases/tag/")[-1].strip("/")
        last_err = res.stderr.strip() or f"curl error {res.returncode}"

    res_args = build_resolve_args()
    if res_args:
        res = run_curl([*res_args, "-o", "NUL", "-w", "%{url_effective}", url])
        if res.returncode == 0 and "/releases/tag/" in res.stdout:
            return res.stdout.strip().split("/releases/tag/")[-1].strip("/")
        last_err = res.stderr.strip() or last_err

    raise RuntimeError(last_err or "Releases not found")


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
                        f"{APP_NAME} ? ???????? ?????????? {latest_tag}",
                        "???????? ???? ???? ? ????????? ??????????, ????? ??????????",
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
        attempts = [
            ["-w", "%{http_code}", "-o", tmp_exe, url],
            ["--doh-url", DOH_GOOGLE, "-w", "%{http_code}", "-o", tmp_exe, url],
            ["--doh-url", DOH_CF, "-w", "%{http_code}", "-o", tmp_exe, url],
        ]
        res = None
        http_code = ""
        for cmd in attempts:
            if os.path.exists(tmp_exe):
                os.remove(tmp_exe)
            res = run_curl(cmd, timeout=60)
            http_code = res.stdout.strip()
            if res.returncode == 0 and http_code == "200" and os.path.exists(tmp_exe) and os.path.getsize(tmp_exe) >= 100_000:
                break

        if not os.path.exists(tmp_exe) or os.path.getsize(tmp_exe) < 100_000:
            res_args = build_resolve_args()
            if res_args:
                if os.path.exists(tmp_exe):
                    os.remove(tmp_exe)
                res = run_curl([*res_args, "-w", "%{http_code}", "-o", tmp_exe, url], timeout=60)
                http_code = res.stdout.strip()

        if not os.path.exists(tmp_exe) or os.path.getsize(tmp_exe) < 100_000:
            detail = (res.stderr.strip() if res else "") or f"HTTP {http_code} ({url})"
            raise RuntimeError(detail)

        target_exe = sys.executable if getattr(sys, "frozen", False) else os.path.join(INSTALL_DIR, OVERLAY_EXE)
        bat_path = os.path.join(tempfile.gettempdir(), "hs_reconnect_update.bat")
        bat_code = (
            "@echo off
"
            "set "_PYI_PARENT_PROCESS_LEVEL="
"
            "set "_PYI_APPLICATION_HOME_DIR="
"
            "set "_PYI_ARCHIVE_FILE="
"
            "timeout /t 2 /nobreak > nul
"
            f'taskkill /F /IM "{OVERLAY_EXE}" > nul 2>&1
'
            "timeout /t 1 /nobreak > nul
"
            f'move /Y "{tmp_exe}" "{target_exe}" > nul
'
            f'schtasks /Run /TN "HS_Reconnect_Auto" > nul 2>&1 || start "" "{target_exe}"
'
            'del "%~f0"
'
        )
        with open(bat_path, "w", encoding="cp866") as f:
            f.write(bat_code)

        subprocess.Popen(["cmd.exe", "/c", bat_path], creationflags=subprocess.CREATE_NO_WINDOW)
        os._exit(0)
    except Exception as err:
        msg = str(err)
        root.after(0, lambda: messagebox.showerror(APP_NAME, tr("upd_dl_err", err=msg), parent=root))
