# Сборка APK

## Проверенная конфигурация
- JDK 17
- Android SDK Platform 35 и Build Tools 35.0.0
- Gradle Wrapper 8.9

Команда из корня проекта:

```sh
./gradlew testDebugUnitTest assembleDebug
```

В Windows используйте `gradlew.bat testDebugUnitTest assembleDebug`.

APK: `app/build/outputs/apk/debug/app-debug.apk`, в GitHub Actions это артефакт `apk`.

## Ключ подписи
Чтобы новый APK из GitHub Actions устанавливался поверх старого, нужен постоянный ключ. Создать один раз (нужен JDK; `base64 -w0` работает в Linux и Git Bash):

```sh
keytool -genkeypair -keystore app.keystore -alias smartreminder -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 app.keystore
```

В GitHub: Settings → Secrets and variables → Actions добавить `KEYSTORE_BASE64` (вывод второй команды), `KEYSTORE_PASSWORD` и `KEY_ALIAS` (`smartreminder`). Файл и пароль сохраните отдельно и не загружайте в репозиторий.

Без этих секретов APK подписывается временным ключом. Переход на постоянный ключ один раз потребует удалить старое приложение, при этом локальные задачи сотрутся.
