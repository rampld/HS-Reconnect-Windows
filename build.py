import base64
import os
import re
import shutil
import subprocess
import sys

REPO = "rampld/HS-Reconnect-Windows-Android"
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
CONFIG_PATH = os.path.join(BASE_DIR, "config.py")
DIST_DIR = os.path.join(BASE_DIR, "dist")
ICON_PATH = os.path.join(BASE_DIR, "icon.ico")


def ask_patch_notes(version: str) -> str:
    notes_file = os.path.join(BASE_DIR, "patch_notes.txt")
    if os.path.exists(notes_file):
        with open(notes_file, "r", encoding="utf-8") as f:
            text = f.read().strip()
        if text:
            print(f"[Патчноут] Загружен из patch_notes.txt ({len(text)} симв.)")
            return text
    return f"Release {version}"


def get_or_bump_version(bump: bool = True) -> str:
    with open(CONFIG_PATH, "r", encoding="utf-8") as f:
        content = f.read()

    match = re.search(r'APP_VERSION\s*=\s*["\'](\d+)\.(\d+)\.(\d+)["\']', content)
    if not match:
        raise RuntimeError("Не найдена строка APP_VERSION в config.py")

    major, minor, patch = int(match.group(1)), int(match.group(2)), int(match.group(3))
    if not bump:
        return f"{major}.{minor}.{patch}"

    new_version = f"{major}.{minor}.{patch + 1}"
    new_content = re.sub(
        r'APP_VERSION\s*=\s*["\']\d+\.\d+\.\d+["\']',
        f'APP_VERSION = "{new_version}"',
        content,
        count=1,
    )
    with open(CONFIG_PATH, "w", encoding="utf-8") as f:
        f.write(new_content)

    print(f"[1/4] Версия обновлена: {major}.{minor}.{patch} -> {new_version}")
    return new_version


def build_executables():
    print("[2/4] Сборка overlay.exe, hs_overlay_ota.bin, uninstall.exe и HS_Reconnect_Windows.exe...")
    if os.path.exists(DIST_DIR):
        shutil.rmtree(DIST_DIR)

    pyi = [sys.executable, "-m", "PyInstaller", "--noconfirm", "--clean", "--onefile", "--windowed"]
    icon_arg = [f"--icon={ICON_PATH}"] if os.path.exists(ICON_PATH) else []

    subprocess.run(pyi + ["--paths=.", "--add-data=icon.ico;.", "--hidden-import=updater", "--hidden-import=settings_ui", "--hidden-import=bg_tracker", "--hidden-import=network", "--hidden-import=i18n", "--hidden-import=config", "--name=overlay"] + icon_arg + ["overlay.py"], cwd=BASE_DIR, check=True)

    overlay_exe = os.path.join(DIST_DIR, "overlay.exe")
    ota_bin = os.path.join(DIST_DIR, "hs_overlay_ota.bin")
    shutil.copy2(overlay_exe, ota_bin)

    add_data = [f"--add-data={overlay_exe};."]
    if os.path.exists(os.path.join(BASE_DIR, "uninstaller.py")):
        subprocess.run(pyi + ["--name=uninstall"] + icon_arg + ["uninstaller.py"], cwd=BASE_DIR, check=True)
        add_data.append(f"--add-data={os.path.join(DIST_DIR, 'uninstall.exe')};.")

    installer_script = None
    for candidate in ("installer.py", "setup.py", "install.py"):
        if os.path.exists(os.path.join(BASE_DIR, candidate)):
            installer_script = candidate
            break
    if not installer_script:
        raise RuntimeError(f"Не найден файл установщика! Файлы в папке: {os.listdir(BASE_DIR)}")

    subprocess.run(
        pyi + ["--uac-admin", "--name=HS_Reconnect_Windows"] + icon_arg + add_data + [installer_script],
        cwd=BASE_DIR,
        check=True,
    )


def update_github_version(version: str):
    print(f"[3/4] Обновляем файл VERSION на GitHub до {version} и запускаем сборку Android...")
    res = subprocess.run(
        ["gh", "api", f"repos/{REPO}/contents/VERSION", "--jq", ".sha"],
        capture_output=True,
        text=True,
        check=True,
    )
    sha = res.stdout.strip()
    b64_content = base64.b64encode(f"{version}\n".encode("utf-8")).decode("ascii")

    subprocess.run(
        [
            "gh", "api", "--method", "PUT", f"repos/{REPO}/contents/VERSION",
            "-f", f"message=Release {version}",
            "-f", f"content={b64_content}",
            "-f", f"sha={sha}",
        ],
        stdout=subprocess.DEVNULL,
        check=True,
    )
    subprocess.run(["gh", "workflow", "run", "Build and Release", "--repo", REPO], check=False)


def publish_release(version: str, notes: str):
    print(f"[4/4] Создаём релиз {version} с патчноутом и загружаем файлы из dist...")
    windows_exe = os.path.join(DIST_DIR, "HS_Reconnect_Windows.exe")
    ota_bin = os.path.join(DIST_DIR, "hs_overlay_ota.bin")

    subprocess.run(
        ["gh", "release", "create", version, "--repo", REPO, "--title", f"HS Reconnect {version}", "--notes", notes],
        check=False,
    )
    subprocess.run(
        ["gh", "release", "edit", version, "--repo", REPO, "--notes", notes],
        check=False,
    )
    subprocess.run(
        ["gh", "release", "upload", version, windows_exe, "--repo", REPO, "--clobber"],
        check=True,
    )
    subprocess.run(["gh", "release", "create", "ota-storage", "--repo", REPO, "--title", "OTA Storage (Internal)", "--notes", "Internal OTA binary storage", "--prerelease"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    subprocess.run(
        ["gh", "release", "upload", "ota-storage", ota_bin, "--repo", REPO, "--clobber"],
        check=True,
    )
    print(f"\nГОТОВО! Релиз {version} опубликован с патчноутом на GitHub.")


if __name__ == "__main__":
    bump = "--no-bump" not in sys.argv
    ver = get_or_bump_version(bump=bump)
    notes = ask_patch_notes(ver)
    if "--publish-only" not in sys.argv:
        build_executables()
    update_github_version(ver)
    publish_release(ver, notes)
