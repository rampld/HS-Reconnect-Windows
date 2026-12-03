import ctypes
from ctypes import wintypes
import os
import sys

APP_NAME = "HS Reconnect"
APP_VERSION = "1.0.17"
GITHUB_REPO = "rampld/HS-reconnector"
PROCESS_NAME = "Hearthstone.exe"
INSTALL_DIR = r"C:\Program Files\HS Reconnect"
OVERLAY_EXE = "overlay.exe"
OTA_BIN_NAME = "hs_overlay_ota.bin"
UNINSTALL_EXE = "uninstall.exe"
TASK_NAME = "HS_Reconnect_Auto"
SHORTCUT_NAME = "HS Reconnect.lnk"

APPDATA_DIR = os.path.join(os.environ.get("APPDATA", os.path.expanduser("~")), APP_NAME)
CONFIG_FILE = os.path.join(APPDATA_DIR, "config.json")

FONT_GITHUB_URL = "https://raw.githubusercontent.com/HearthSim/Hearthstone-Deck-Tracker/master/Hearthstone%20Deck%20Tracker/Resources/belwe-bd-bt-bold.ttf"
FONT_FILENAME = "belwe-bd-bt-bold.ttf"
UNINSTALL_REG_PATH = r"SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\HSReconnect"


def get_base_dir() -> str:
    if getattr(sys, "frozen", False):
        return os.path.dirname(os.path.abspath(sys.executable))
    return os.path.dirname(os.path.abspath(__file__))


def get_bundled_path(filename: str) -> str:
    if hasattr(sys, "_MEIPASS"):
        return os.path.join(sys._MEIPASS, filename)
    return os.path.join(get_base_dir(), filename)


def is_admin() -> bool:
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception:
        return False


def get_known_folder_path(folder_id_str: str) -> str | None:
    class GUID(ctypes.Structure):
        _fields_ = [
            ("Data1", wintypes.DWORD),
            ("Data2", wintypes.WORD),
            ("Data3", wintypes.WORD),
            ("Data4", wintypes.BYTE * 8),
        ]

    try:
        guid = GUID()
        ctypes.windll.ole32.CLSIDFromString(folder_id_str, ctypes.byref(guid))
        path_ptr = ctypes.c_wchar_p()
        res = ctypes.windll.shell32.SHGetKnownFolderPath(
            ctypes.byref(guid), 0, None, ctypes.byref(path_ptr)
        )
        if res == 0 and path_ptr.value:
            path = path_ptr.value
            ctypes.windll.ole32.CoTaskMemFree(path_ptr)
            return path
    except Exception:
        pass
    return None


def get_desktop_paths() -> list[str]:
    paths = set()
    known = get_known_folder_path("{B4BFCC3A-DB2C-424C-B029-7FE99A87C641}")
    if known and os.path.exists(known):
        paths.add(known)
    for sub in ["Desktop", os.path.join("OneDrive", "Desktop")]:
        p = os.path.join(os.environ.get("USERPROFILE", ""), sub)
        if os.path.exists(p):
            paths.add(p)
    return list(paths)


def get_start_menu_programs_dir() -> str:
    known = get_known_folder_path("{A77F5D77-2E2B-44C3-A6A2-ABA601054A51}")
    if known and os.path.exists(known):
        return known
    return os.path.join(os.environ.get("APPDATA", ""), r"Microsoft\Windows\Start Menu\Programs")
