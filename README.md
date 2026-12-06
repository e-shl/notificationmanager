# Notification Manager

[Русский](#русский) | [English](#english)

---

## Русский

Локальный менеджер и фильтр уведомлений для Android с поддержкой **Shizuku** (без root-прав).

### Возможности

* **Шторка** — просмотр активных и недавних уведомлений из истории системы, быстрое усыпление или переход в конструктор правил из любого пуша.
* **Конструктор Regex-правил** — фильтрация по пакету, заголовку, тексту, каналу, ключу и категории (`AND` / `OR`), исключения (whitelist), встроенная песочница проверки и быстрая клавиатура regex-символов.
* **Режим сна (Snooze)** — автоматическое усыпление уведомлений по правилам на 100 лет и ручное усыпление без потери пушей (они остаются в списке и могут быть разбужены в любой момент).
* **Интеграция с Shizuku** — перехват и пробуждение системных уведомлений через `dumpsys notification` и `cmd notification`, а также автоодобрение перехватчиков.
* **Резервное копирование** — экспорт и импорт правил и спящих уведомлений в единый JSON-файл, локализация UI (RU / EN).

### Сборка и установка

    ./gradlew assembleRelease

> **Примечание по установке:** на Android 13+ при установке стороннего APK с доступом к уведомлениям Google Play Защита может блокировать установку из проводника. Устанавливайте сборку через **ADB** (`adb install -r app/build/outputs/apk/release/app-release.apk`) или через установщик с поддержкой **Shizuku** (например, *Install with Options*).

---

## English

Local Android notification manager and regex filter powered by **Shizuku** (no root required).

### Features

* **Shade** — view active and recent system notifications, quickly snooze items, or jump straight into the rule builder from any notification.
* **Regex Rule Builder** — filter by package, title, text, channel, key, and category (`AND` / `OR`), whitelist exceptions, built-in testing sandbox, and a quick regex symbol keyboard.
* **Snooze Mode** — automatically snooze matching notifications for 100 years or snooze them manually without losing data (wake them up anytime).
* **Shizuku Integration** — inspect and wake system-snoozed notifications via `dumpsys notification` and `cmd notification`, plus auto-approve notification listeners.
* **Backup & Localization** — export and import rules and snoozed items in a single JSON file, full RU / EN interface localization.

### Build & Install

    ./gradlew assembleRelease

> **Installation note:** on Android 13+, Google Play Protect may block sideloading APKs that request `NotificationListenerService`. Install via **ADB** (`adb install -r app/build/outputs/apk/release/app-release.apk`) or a **Shizuku**-backed installer (such as *Install with Options*).
