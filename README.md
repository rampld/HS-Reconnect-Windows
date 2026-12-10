                                                                       ***временно проект заморожен***


Реконект больше работать не будет, разработчики закрыли дыры на серверах. Теперь за игру можно нажать реконект всего один раз, после этого на сервер не пускает без перезахода в игру. Пока что не знаю что делать дальше, буду думать. временно проект заморожен

# ⚡ HS Reconnect (Windows & Android)

<p align="center">
  <img src="preview.gif" alt="HS Reconnect Demo" width="800">
</p>

🌐 **[Русский](#-русский)** | **[English](#-english)** | 📦 **[Скачать актуальную версию (Releases)](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**

---

## 🇷🇺 Русский

Лёгкий и умный оверлей для мгновенного переподключения (реконнекта) к матчу в **Hearthstone** без закрытия игры и разрыва соединения с Battle.net. **Идеально подходит для Полей сражений (Battlegrounds)** — позволяет моментально пропускать долгие анимации боя и получать максимум времени на ход в таверне.

* 📦 **Страница актуального релиза:** **[Перейти в Releases](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**
* 💻 **Windows (ПК):** скачайте **`HS_Reconnect_Windows.exe`** на **[странице релиза](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**
* 📱 **Android (Телефон / Эмулятор):** скачайте **`HS_Reconnect_Android.apk`** на **[странице релиза](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**

### 💻 Установка и возможности (Windows)
1. Перейдите на **[страницу релиза](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**, скачайте **`HS_Reconnect_Windows.exe`** и запустите от имени администратора.
2. Запустите ярлык **HS Reconnect** на Рабочем столе (программа автоматически добавится в автозагрузку Windows и один раз покажет подтверждение готовности).
3. Откройте **Hearthstone** — кнопка `RECONNECT` появится над рамкой золота после загрузки главного меню и автоматически скроется при выходе из игры.

* **Левая кнопка мыши (ЛКМ)** — мгновенный реконнект текущего матча без разрыва Battle.net.
* **Правая кнопка мыши (ПКМ, зажать и тащить)** — переместить кнопку в любое удобное место (`🔓` / `🔒` — зафиксировать позицию).
* **Ctrl + Средняя кнопка мыши (СКМ)** — закрыть оверлей (повторный запуск через **Пуск → HS Reconnect**).
* **Настройки в системном трее** — в меню значка в трее можно отключить **переливающуюся подсветку кнопки** и **уведомление-шутку при сдаче матча**.
* **Уведомления в Центре уведомлений Windows** — программа каждый час проверяет новые релизы на GitHub (включая резервную проверку через DNS-over-HTTPS) и присылает системное уведомление при выходе обновления.

### 📱 Установка и возможности (Android)
1. Перейдите на **[страницу релиза](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**, скачайте **`HS_Reconnect_Android.apk`** и установите на смартфон или эмулятор (совместимо со всеми устройствами от **2019 года выпуска**, **Android 9.0 – 15**, 32-bit и 64-bit, а также BlueStacks / LDPlayer).
2. Откройте **HS Reconnect** и нажмите **«ЗАПУСТИТЬ ОВЕРЛЕЙ»**.
3. Подтвердите 2 системных разрешения:
   * **Поверх других окон** (для отображения плавающей кнопки и индикатора в игре).
   * **Локальный VPN-мост** (работает полностью локально на устройстве без отправки данных в сеть и без Root-прав; поддерживает пул потоков UDP/DNS, поэтому игра не зависает на проверке обновлений).
4. После нажатия **«ЗАПУСТИТЬ ОВЕРЛЕЙ»** игра **Hearthstone** запустится автоматически — кнопка `RECONNECT` появится в правом нижнем углу после загрузки главного меню, а справа от значка друзей появится круглый индикатор статуса.

* **Короткое нажатие по кнопке `RECONNECT`** — мгновенный реконнект текущего матча.
* **Круглый индикатор статуса (справа от значка друзей):**
  * 🟢 **Ярко-зелёный** — реконнектор активен и готов к работе (нажатие запускает пружинящую анимацию и забавный звук утки 🦆 без перезагрузки моста).
  * 🔴 **Ярко-красный** — реконнектор приостановлен из-за включения стороннего VPN (например, когда вы включали VPN для Telegram во время матча). Нажатие на красный кружок прямо поверх игры в 1 тап возвращает канал реконнектору.
* **Перетаскивание 1 пальцем** — плавное перемещение кнопки `RECONNECT` и круглого индикатора в любое место экрана (когда замок открыт `🔓`).
* **Щипок / разведение 2 пальцами** — изменение размера кнопки `RECONNECT` (при открытом замке `🔓`).
* **Настройки на главном экране** — переключатели для отключения **подсветки кнопки `RECONNECT`** и **уведомления-шутки при сдаче**.
* **Умное энергосбережение и автовыключение:**
  * Приложение **не запускается само** при включении/перезагрузке телефона и не тратит батарею в простое.
  * При полном закрытии **Hearthstone** оверлей и локальный VPN-мост автоматически выключаются и убирают уведомление из шторки.
  * При переключении из игры на другое приложение или рабочий стол кнопки скрываются и снова появляются при возврате в игру.
* **Push-уведомления об обновлениях (`WorkManager`)** — даже когда оверлей выключен, лёгкий фоновый планировщик проверяет новые релизы и присылает уведомление *«Вышло новое обновление — нажми, чтобы установить»*.
* **Кнопка «ОПТИМИЗИРОВАТЬ ИГРУ»** — выгружает лишние фоновые процессы, освобождает ОЗУ с точным отчётом, удаляет старые `.apk` и открывает настройки хранилища Hearthstone для очистки кэша без удаления патчей.
* **Управление в шторке уведомлений** — быстрые кнопки **«Пауза»**, **«Перезагрузка»** и **«Выключить»**.

> 💡 **Рекомендации для Samsung, Xiaomi, POCO, Huawei:**
> * Чтобы система не закрывала оверлей во время длинной партии, откройте *Настройки → Приложения → HS Reconnect → Батарея (Контроль активности)* и выберите **«Нет ограничений»**.

### 🐛 Сообщить об ошибке / Обратная связь
Если вы столкнулись с багом, сбоем или у вас есть идеи по улучшению программы — напишите разработчику:
* **ВКонтакте:** **[vk.ru/brad1995](https://vk.ru/brad1995)**
* **Telegram:** **[@Rampald](https://t.me/Rampald)**


---


### 🧲 Перетаскивание и фиксация кнопки

Кнопку `RECONNECT` можно свободно **перетаскивать в любое удобное место экрана** (правой кнопкой мыши на ПК или зажатием пальца на Android) и **закрепить замочком `🔒`**, чтобы случайно не сдвинуть её во время напряжённого хода:

<p align="center">
  <img src="hs_drag_clean.gif" alt="HS Reconnect Drag & Lock" width="880">
</p>

---


### ⚙️ Окно настроек и кастомизация

Меню в системном трее максимально упрощено (**Версия**, **Настройки**, **Выход**), а все параметры собраны в одном окне с **живым предпросмотром кнопки `RECONNECT`**:

- **5 режимов подсветки и цвета:** Радужный перелив, Золотая волна (Hearthstone), Золотая пульсация, **Статичная белая (как в игре)** или **Свой цвет** из палитры.
- **Игровые модули:** включение/отключение шутки при сдаче матча и экспериментального трекера столов Полей сражений.
- **Управление и обновления:** пауза оверлея, сброс координат кнопки и ручная проверка обновлений в один клик.

<p align="center">
  <img src="hs_settings_live.gif" alt="HS Reconnect Settings" width="760">
</p>

---

## 🇬🇧 English

A lightweight and smart overlay utility for instant match reconnection in **Hearthstone** without closing the game or disconnecting from Battle.net. **Perfect for Battlegrounds** — skip long combat animations instantly and maximize your tavern turn timer.

* 📦 **Latest Release Page:** **[Open Releases](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**
* 💻 **Windows (PC):** download **`HS_Reconnect_Windows.exe`** from the **[Releases page](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**
* 📱 **Android (Phone / Emulator):** download **`HS_Reconnect_Android.apk`** from the **[Releases page](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**

### 💻 Windows Installation & Features
1. Open the **[Releases page](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**, download **`HS_Reconnect_Windows.exe`**, and run it as Administrator.
2. Launch the **HS Reconnect** shortcut on your Desktop (it automatically registers in Windows Startup and shows a one-time ready confirmation).
3. Open **Hearthstone** — the `RECONNECT` button will appear above the gold frame once the main menu loads and will hide automatically when you exit the game.

* **Left-Click (LMB)** — instantly reconnect the current match without dropping Battle.net.
* **Right-Click (RMB, hold & drag)** — move the button anywhere on screen (`🔓` / `🔒` — lock position).
* **Ctrl + Middle-Click (MMB)** — close the overlay (relaunch anytime via **Start Menu → HS Reconnect**).
* **System Tray Settings** — toggle the **button glow animation** and the **concede joke notification** directly from the tray menu.
* **Windows Action Center Notifications** — checks for new GitHub releases hourly (with DNS-over-HTTPS fallback) and sends a native Windows toast notification when an update is available.

### 📱 Android Installation & Features
1. Open the **[Releases page](https://github.com/rampld/HS-Reconnect-Windows-Android/releases/latest)**, download **`HS_Reconnect_Android.apk`**, and install it on your smartphone or emulator (compatible with all Android devices since **2019**, **Android 9.0 – 15**, 32-bit & 64-bit, plus BlueStacks / LDPlayer).
2. Open **HS Reconnect** and tap **"START OVERLAY"**.
3. Grant the 2 required system permissions when prompted:
   * **Display over other apps** (to render the floating button and status dot over the game).
   * **Local VPN bridge** (runs 100% locally on your device with zero external traffic routing, no Root required, and pooled UDP/DNS forwarding so the game never hangs on update checks).
4. Once started, **Hearthstone** launches automatically — the `RECONNECT` button appears in the bottom-right corner after the main menu loads, along with a circular status indicator next to the friends icon.

* **Single Tap on `RECONNECT`** — instantly reconnect the current match.
* **Circular Status Indicator (to the right of the Friends icon):**
  * 🟢 **Bright Green** — reconnector is active and ready (tapping plays a spring animation and a fun duck quack sound 🦆 without restarting the bridge).
  * 🔴 **Bright Red** — reconnector is paused because a third-party VPN is active (e.g., when switching to a VPN for messaging mid-match). Tap the red circle right over the game to reclaim the VPN slot in one tap.
* **1-Finger Drag** — smoothly move both the `RECONNECT` button and the status circle anywhere on screen (while unlocked `🔓`).
* **2-Finger Pinch / Spread** — resize the `RECONNECT` button (while unlocked `🔓`).
* **Main Screen Settings** — toggle switches to disable the **`RECONNECT` button glow** and **concede joke notification**.
* **Smart Battery Saving & Auto-Shutdown:**
  * Does **not** auto-start on device boot, ensuring zero idle battery drain.
  * Automatically shuts down the overlay and local VPN bridge and clears the notification once **Hearthstone** is closed.
  * Hides cleanly when switching to another app or the home screen and reappears automatically upon returning to the game.
* **Update Push Notifications (`WorkManager`)** — even when the overlay is turned off, a lightweight background worker checks for new releases and sends a *"New update available — tap to install"* notification.
* **"OPTIMIZE GAME" button** — kills idle background processes, frees up RAM with a detailed report, cleans old `.apk` installers, and opens Hearthstone's storage settings to clear cache without redownloading patches.
* **Notification Shade Controls** — quick **Pause**, **Restart**, and **Turn Off** actions.

> 💡 **Tips for Samsung, Xiaomi, POCO, Huawei users:**
> * To prevent the system from killing the overlay during long matches, go to *Settings → Apps → HS Reconnect → Battery* and select **"Unrestricted"**.

### 🐛 Bug Reports & Feedback
Found a bug, crash, or have a feature suggestion? Contact the developer directly:
* **VK:** **[vk.ru/brad1995](https://vk.ru/brad1995)**
* **Telegram:** **[@Rampald](https://t.me/Rampald)**


### 🧲 Dragging & Locking the Button

You can freely **drag the `RECONNECT` button anywhere on the screen** (Right-Click drag on Windows or touch-drag on Android) and **lock its position with the `🔒` button** so you never move it by accident during a match:

<p align="center">
  <img src="hs_drag_clean.gif" alt="HS Reconnect Drag & Lock" width="880">
</p>


### ⚙️ Settings Window & Customization

The system tray menu is kept clean with just 3 items (**Version**, **Settings**, **Exit**), while all options live inside a dedicated window with a **live `RECONNECT` button preview**:

- **5 Button Animation & Color Modes:** Rainbow Wave, Hearthstone Gold Wave, Gold Pulse, **Static White (In-Game Style)**, or **Custom Color** via the system color picker.
- **Extra Features:** Toggle the match concede easter egg and the experimental Battlegrounds opponent board tracker.
- **Quick Controls:** Pause/resume the overlay, reset button position, and check for OTA updates in one click.

<p align="center">
  <img src="hs_settings_live.gif" alt="HS Reconnect Settings" width="760">
</p>
