# Локальный архив релизов

Здесь хранятся опубликованные версии SkipNetMobile. Каталоги версий, APK,
исходники и git bundle **не коммитятся** в репозиторий — они существуют
только на этой машине. В git отслеживается лишь этот файл.

## Структура

```
release/
  README.md                    # этот файл (tracked)
  LATEST.txt                   # тег, commit и SHA-256 последнего релиза
  v1.1.0/
    SkipNetMobile-1.1.0.apk    # подписанный APK, как на GitHub
    RELEASE_NOTES.md           # текст GitHub Release
    CHANGELOG.md               # changelog на момент релиза
    LICENSE
    NOTICE
    source-v1.1.0.zip          # исходники (git archive + сабмодули движков)
    SkipNetMobile-v1.1.0.bundle
    manifest.json              # версия, commit, пины сабмодулей, файлы
    SHA256SUMS.txt             # контрольные суммы всех файлов
```

`source-vX.Y.Z.zip` содержит не только код приложения, но и зафиксированные
в теге исходники сабмодулей `third_party/byedpi` и
`third_party/hev-socks5-tunnel` (включая вложенные `hev-task-system`, `yaml`,
`lwip`, `hev-socks5-core`). `git archive` сам по себе кладёт вместо
сабмодулей пустые заглушки, поэтому архиватор добавляет их отдельно и
записывает точные коммиты в `manifest.json` → `submodules`.

## Как создать архив

```powershell
# После публикации релиза на GitHub
.\scripts\archive-release.ps1 -Version 1.1.0

# Или сразу из локально собранного подписанного APK
.\scripts\archive-release.ps1 -Version 1.1.0 `
  -FromLocalApk .\app\build\outputs\apk\release\app-release.apk `
  -ExpectedApkSha256 <sha256>
```

## Как проверить архив

```powershell
.\scripts\verify-release-archive.ps1 -Version 1.1.0
```

Проверяются контрольные суммы, подпись APK (если найден `apksigner`),
git bundle, целостность и полнота `source-vX.Y.Z.zip`, соответствие
зафиксированных коммитов сабмодулей текущему checkout. Скрипт завершается с
ошибкой, если в архиве оказались `*.jks`, `keystore.properties` или другие
секреты.

## Восстановление репозитория из bundle

```powershell
git clone SkipNetMobile-v1.1.0.bundle SkipNetMobile-restored
cd SkipNetMobile-restored
git submodule update --init --recursive
```

Сабмодули в bundle не входят: bundle хранит только gitlink-коммиты. Полные
исходники движков лежат в `source-vX.Y.Z.zip`.

## Правила

- Не коммитить содержимое `release/v*/` в git.
- Не удалять архивы вручную: сначала сверяйтесь с GitHub Release.
- Для каждого нового релиза запускать `archive-release.ps1` и затем
  `verify-release-archive.ps1`.
- Опубликованный тег никогда не перемещается: новая версия — новый тег.
