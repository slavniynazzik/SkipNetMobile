# Changelog

Все заметные изменения проекта. Формат основан на
[Keep a Changelog](https://keepachangelog.com/ru/1.1.0/),
версии — по [Semantic Versioning](https://semver.org/lang/ru/).

## [1.0.0] — 2026-12-07

### Добавлено

- локальный MTProto‑прокси для Android с foreground‑сервисом;
- obfuscated handshake, media/test‑DC и транспорты abridged / intermediate /
  padded‑intermediate;
- прямое WebSocket‑подключение к Telegram DC с SNI и domain fronting;
- Cloudflare fallback через edge‑IP с нужным `kws`‑доменом в Host/SNI;
- автоматический выбор `wss://` / `ws://` по статистике успехов и переход на
  порт 80 при блокировке TLS к Cloudflare;
- нарастающие таймауты подключения и «липкий» fallback;
- DoH‑резолвинг CF‑доменов как дополнительный путь;
- автообновление списка CF‑доменов с GitHub (раз в сутки и по кнопке) с
  кэшированием, зеркалами и применением на лету;
- TCP fallback на IP дата‑центров;
- приём старых секретов из прежних `tg://proxy`‑ссылок;
- интерфейс в стиле SkipNet: вкладки «Прокси», «Параметры», «Логи», «Инфо»;
- журнал, статистика и настройки порта/маршрутов/CF‑доменов/секрета;
- unit‑ и интеграционные тесты ядра;
- CI‑сборка GitHub Actions.
