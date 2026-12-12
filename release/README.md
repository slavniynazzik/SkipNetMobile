# Локальный архив релизов

Здесь хранятся копии опубликованных версий SkipNetMobile. Каталоги версий,
APK, исходники и git bundle **не коммитятся** в репозиторий — они остаются
на этом компьютере. В git попадает только этот файл.

## Структура

```
release/
  README.md                  # этот файл (tracked)
  LATEST.txt                 # тег, commit и SHA-256 последнего архива
  v1.0.0/
    SkipNetMobile-1.0.0.apk  # подписанный APK, как на GitHub
    RELEASE_NOTES.md         # текст GitHub Release
    CHANGELOG.md             # changelog на момент релиза
    LICENSE
    NOTICE
    source-v1.0.0.zip        # исходники тега (git archive)
    skipnetmobile-1.0.0.bundle
    manifest.json            # версия, commit, дата, размеры, хеши
    SHA256SUMS.txt           # контрольные суммы всех файлов
```

## Как создать архив

```powershell
# после публикации релиза на GitHub
.\scripts\archive-release.ps1 -Version 1.1.0

# с локально собранным APK
.\scripts\archive-release.ps1 -Version 1.1.0 -FromLocalApk .\app\build\outputs\apk\release\app-release.apk
```

## Как проверить архив

```powershell
.\scripts\verify-release-archive.ps1 -Version 1.1.0
```

Проверяются хеши, подпись APK (если найден `apksigner`), git bundle и
целостность zip. Скрипт завершается с ошибкой, если в архиве оказались
`*.jks`, `keystore.properties` или другие секреты.

## Восстановление репозитория из bundle

```powershell
git clone skipnetmobile-1.1.0.bundle SkipNetMobile-restored
```

## Правила

- Не коммитить содержимое `release/v*/` в git.
- Не удалять архивы вручную без необходимости: это резервная копия.
- Для каждого нового тега запускать `archive-release.ps1` и затем
  `verify-release-archive.ps1`.
