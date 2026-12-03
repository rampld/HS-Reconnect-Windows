import ctypes
import locale


def detect_lang() -> str:
    try:
        lang_id = ctypes.windll.kernel32.GetUserDefaultUILanguage()
        primary = lang_id & 0x3FF
        # Русский (0x19), Украинский (0x22), Белорусский (0x23), Казахский (0x3F) -> ru
        if primary in (0x19, 0x22, 0x23, 0x3F):
            return "ru"
    except Exception:
        pass
    try:
        sys_loc = (locale.getdefaultlocale()[0] or "").lower()
        if sys_loc.startswith(("ru", "uk", "be", "kk")):
            return "ru"
    except Exception:
        pass
    return "en"


LANG = detect_lang()

TEXTS = {
    "ru": {
        "can_play": "Теперь можно играть",
        "tip_btn": "ЛКМ — Реконнект\nПКМ — Двигать кнопку\nCtrl + СКМ — Выход",
        "tip_lock": "Закрепить / открепить позицию",
        "tray_ver": "Версия: {ver}",
        "tray_upd": "Проверить обновления",
        "tray_resume": "Возобновить оверлей",
        "tray_pause": "Пауза оверлея",
        "tray_reset": "Сбросить позицию окна",
        "tray_exit": "Выход (Ctrl + СКМ)",
        "cheat_q": "Будете играть с читом? :)))",
        "concede_egg": "лох :)",
        "upd_latest": "У вас установлена актуальная версия ({ver}).",
        "upd_title": "{app} — Обновление",
        "upd_avail": "Доступна новая версия {new} (текущая: {cur}).\nСкачать и установить сейчас?",
        "upd_check_err": "Не удалось проверить обновления:\n{err}",
        "upd_dl_err": "Ошибка при скачивании обновления:\n{err}",
        "inst_admin_t": "Ошибка прав доступа",
        "inst_admin": "Запустите установщик от имени администратора!",
        "inst_err_t": "Ошибка",
        "inst_missing": "Внутри установщика не найдены файлы программы!",
        "inst_done_t": "Установка завершена",
        "inst_done": "Программа установлена в:\n{dir}\n\n• На Рабочем столе создан одноразовый ярлык «HS Reconnect».\n• В меню «Пуск» добавлен постоянный ярлык для повторного запуска.\n• Деинсталлятор находится в папке программы и в «Установке и удалении программ».",
        "inst_start_uninst": "Удалить {app}.lnk",
        "uninst_t": "Удаление {app}",
        "uninst_q": "Полностью удалить {app} и все файлы программы с компьютера?",
        "uninst_done_t": "Удаление завершено",
        "uninst_done": "Программа {app} и все её компоненты были успешно удалены.",
    },
    "en": {
        "can_play": "You can play now",
        "tip_btn": "LMB — Reconnect\nRMB — Move button\nCtrl + MMB — Exit",
        "tip_lock": "Lock / unlock position",
        "tray_ver": "Version: {ver}",
        "tray_upd": "Check for updates",
        "tray_resume": "Resume overlay",
        "tray_pause": "Pause overlay",
        "tray_reset": "Reset window position",
        "tray_exit": "Exit (Ctrl + MMB)",
        "cheat_q": "Are you going to play with a cheat? :)))",
        "concede_egg": "loser :)",
        "upd_latest": "You have the latest version installed ({ver}).",
        "upd_title": "{app} — Update",
        "upd_avail": "A new version {new} is available (current: {cur}).\nDownload and install now?",
        "upd_check_err": "Failed to check for updates:\n{err}",
        "upd_dl_err": "Error downloading update:\n{err}",
        "inst_admin_t": "Access Denied",
        "inst_admin": "Please run the installer as Administrator!",
        "inst_err_t": "Error",
        "inst_missing": "Program files not found inside the installer!",
        "inst_done_t": "Installation Complete",
        "inst_done": "Installed to:\n{dir}\n\n• A one-time shortcut «HS Reconnect» was created on your Desktop.\n• A permanent shortcut was added to the Start Menu.\n• Uninstaller is located in the program folder and Windows Apps & Features.",
        "inst_start_uninst": "Uninstall {app}.lnk",
        "uninst_t": "Uninstall {app}",
        "uninst_q": "Completely remove {app} and all its files from your computer?",
        "uninst_done_t": "Uninstall Complete",
        "uninst_done": "{app} and all its components have been successfully removed.",
    },
}


def tr(key: str, **kwargs) -> str:
    text = TEXTS.get(LANG, TEXTS["en"]).get(key, TEXTS["en"].get(key, key))
    return text.format(**kwargs) if kwargs else text
