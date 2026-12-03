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
                "tray_settings": "\u041d\u0430\u0441\u0442\u0440\u043e\u0439\u043a\u0438",
        "set_title": "{app} v{ver} \u2014 \u041d\u0430\u0441\u0442\u0440\u043e\u0439\u043a\u0438",
        "set_lang": "\u042f\u0437\u044b\u043a / Language:",
        "set_preview": "\u0412\u043d\u0435\u0448\u043d\u0438\u0439 \u0432\u0438\u0434 \u043a\u043d\u043e\u043f\u043a\u0438 RECONNECT",
        "set_anim_rainbow": "\u0420\u0430\u0434\u0443\u0436\u043d\u044b\u0439 \u043f\u0435\u0440\u0435\u043b\u0438\u0432",
        "set_anim_gold_wave": "\u0417\u043e\u043b\u043e\u0442\u0430\u044f \u0432\u043e\u043b\u043d\u0430 (Hearthstone)",
        "set_anim_pulse": "\u0417\u043e\u043b\u043e\u0442\u0430\u044f \u043f\u0443\u043b\u044c\u0441\u0430\u0446\u0438\u044f",
        "set_anim_white": "\u0421\u0442\u0430\u0442\u0438\u0447\u043d\u0430\u044f \u0431\u0435\u043b\u0430\u044f (\u043a\u0430\u043a \u0432 \u0438\u0433\u0440\u0435)",
        "set_anim_custom": "\u0421\u0432\u043e\u0439 \u0446\u0432\u0435\u0442",
        "set_pick_color": "\u0412\u044b\u0431\u0440\u0430\u0442\u044c \u0446\u0432\u0435\u0442...",
        "set_color_title": "\u0412\u044b\u0431\u043e\u0440 \u0446\u0432\u0435\u0442\u0430 \u043a\u043d\u043e\u043f\u043a\u0438",
        "set_autostart": "\u0417\u0430\u043f\u0443\u0441\u043a\u0430\u0442\u044c \u0432\u043c\u0435\u0441\u0442\u0435 \u0441 Windows",
        "set_joke": "\u0428\u0443\u0442\u043a\u0430 \u043f\u0440\u0438 \u0441\u0434\u0430\u0447\u0435 \u043c\u0430\u0442\u0447\u0430",
        "set_exp": "\u042d\u043a\u0441\u043f\u0435\u0440\u0438\u043c\u0435\u043d\u0442\u0430\u043b\u044c\u043d\u044b\u0435 \u0444\u0443\u043d\u043a\u0446\u0438\u0438 (\u0442\u0440\u0435\u043a\u0435\u0440 \u0411\u0413)",
        "set_pause": "\u041f\u0440\u0438\u043e\u0441\u0442\u0430\u043d\u043e\u0432\u0438\u0442\u044c \u0440\u0430\u0431\u043e\u0442\u0443",
        "set_resume": "\u0412\u043e\u0437\u043e\u0431\u043d\u043e\u0432\u0438\u0442\u044c \u0440\u0430\u0431\u043e\u0442\u0443",
        "set_reset": "\u0421\u0431\u0440\u043e\u0441\u0438\u0442\u044c \u043f\u043e\u0437\u0438\u0446\u0438\u044e",
        "set_check_upd": "\u041f\u0440\u043e\u0432\u0435\u0440\u0438\u0442\u044c \u043e\u0431\u043d\u043e\u0432\u043b\u0435\u043d\u0438\u044f",
        "set_save": "\u0421\u043e\u0445\u0440\u0430\u043d\u0438\u0442\u044c",
        "set_cancel": "\u041e\u0442\u043c\u0435\u043d\u0430",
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
        "inst_done": "\u041f\u0440\u043e\u0433\u0440\u0430\u043c\u043c\u0430 \u0443\u0441\u0442\u0430\u043d\u043e\u0432\u043b\u0435\u043d\u0430 \u0432:\n{dir}\n\n\u2022 \u042f\u0440\u043b\u044b\u043a \u00abHS Reconnect\u00bb \u0434\u043e\u0431\u0430\u0432\u043b\u0435\u043d \u043d\u0430 \u0420\u0430\u0431\u043e\u0447\u0438\u0439 \u0441\u0442\u043e\u043b \u0438 \u0432 \u043c\u0435\u043d\u044e \u00ab\u041f\u0443\u0441\u043a\u00bb.\n\u2022 \u0410\u0432\u0442\u043e\u0437\u0430\u043f\u0443\u0441\u043a \u043f\u0440\u0438 \u0432\u0445\u043e\u0434\u0435 \u0432 Windows \u043c\u043e\u0436\u043d\u043e \u0432\u043a\u043b\u044e\u0447\u0438\u0442\u044c \u0432 \u043d\u0430\u0441\u0442\u0440\u043e\u0439\u043a\u0430\u0445 \u043f\u0440\u043e\u0433\u0440\u0430\u043c\u043c\u044b.",
        "inst_start_uninst": "Удалить {app}.lnk",
        "uninst_t": "Удаление {app}",
        "uninst_q": "Полностью удалить {app} и все файлы программы с компьютера?",
        "uninst_done_t": "Удаление завершено",
        "uninst_done": "Программа {app} и все её компоненты были успешно удалены.",
    },
    "en": {
                "tray_settings": "Settings",
        "set_title": "{app} v{ver} ? Settings",
        "set_lang": "Language / \u042f\u0437\u044b\u043a:",
        "set_preview": "RECONNECT Button Appearance",
        "set_anim_rainbow": "Rainbow Wave",
        "set_anim_gold_wave": "Hearthstone Gold Wave",
        "set_anim_pulse": "Gold Pulse",
        "set_anim_white": "Static White (In-Game Style)",
        "set_anim_custom": "Custom Color",
        "set_pick_color": "Pick Color...",
        "set_color_title": "Choose Button Color",
        "set_autostart": "Run at Windows startup",
        "set_joke": "Match concede easter egg",
        "set_exp": "Experimental features (BG board tracker)",
        "set_pause": "Pause overlay",
        "set_resume": "Resume overlay",
        "set_reset": "Reset position",
        "set_check_upd": "Check for updates",
        "set_save": "Save",
        "set_cancel": "Cancel",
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
        "inst_done": "Installed to:\n{dir}\n\n\u2022 Shortcut \u00abHS Reconnect\u00bb has been added to your Desktop and Start Menu.\n\u2022 You can enable Windows startup anytime in the app Settings.",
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


def set_language(lang: str) -> str:
    global LANG
    LANG = lang if lang in TEXTS else detect_lang()
    return LANG


def get_language() -> str:
    return LANG
