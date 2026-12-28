# SmartReminder 0.3

Android-приложение на Kotlin, Jetpack Compose, Room и AlarmManager. `minSdk 26`, `targetSdk 35`, `compileSdk 35`; Java 17.

## Состояние этой сборки
- `versionCode=3`, `versionName=0.3`; `testDebugUnitTest` и `assembleDebug` завершились успешно на JDK 17 и Android SDK 35.
- Успешно прошли 7 unit-тестов чистой логики расписания.
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.
- Adaptive launcher icon: золотистый фон и красный колокольчик; обычные и срочные каналы `normal_v3` / `urgent_v3` воспроизводят общий мелодичный ресурс `notification_chime.wav`.
- Подпись нового APK совпадает с APK 0.2 из прежнего архива, поэтому обновление поверх именно этой сборки совместимо. Для иной сборки совместимость подписи не подтверждена.
- Физическая установка и проверки Android-уведомлений на устройстве не выполнялись.

Передано в `MANUS_HANDOFF.md`, `FIXES.md`, `TODO.md`, `BUILD.md`.
