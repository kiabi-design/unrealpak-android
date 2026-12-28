# UnrealPak для Android (arm64, Android 11+)
1. Залейте содержимое архива в репозиторий GitHub (вместе с папкой .github).
2. Actions → APK → скачайте артефакт UnrealPak-apk.
3. При запуске разрешите «Доступ ко всем файлам». Результаты: папка UnrealPak в памяти телефона.

Oodle: библиотека закрытая и в APK не входит. Нужна своя Android arm64 `.so` с функциями OodleLZ_*.
Движки: trumank/repak и trumank/retoc (лицензии в их репозиториях).
