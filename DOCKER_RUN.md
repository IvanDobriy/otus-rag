# Как проверить RAG в Docker на Linux

> [AI-generated]

Цель проверки — получить ответ от контейнера ветки `release` на порту **8000** и увидеть его в журнале. Java и Gradle работают внутри Docker. Ollama с моделями работает на компьютере.

В [docker-compose.yml](docker-compose.yml) задано `network_mode: host`. В режиме host контейнер использует сеть Linux-хоста. API привязан к 127.0.0.1, менять настройки доступа Ollama не нужно. Для Docker Desktop и удалённого Docker эта инструкция не проверялась.

## 1. Проверьте окружение

Откройте терминал Bash и перейдите в корень проекта. Если проект лежит в другом месте, замените путь.

```bash
cd /home/irma/ai_workspace/otus/otus-rag
git branch --show-current
docker info --format '{{.ServerVersion}}'
docker compose version
curl -fsS http://127.0.0.1:11434/api/tags
ollama list
ss -ltn 'sport = :8000'
```

Ожидается ветка `release`, доступный Docker Engine и Docker Compose. В выводе `ss` должна быть только шапка. Если порт занят, выберите свободный в `SERVER_PORT` в `docker-compose.yml` и замените 8000 в командах ниже.

Нужны модели `qwen3:4b-instruct` и `bge-m3`. На этой машине обе уже установлены. Скачивайте только отсутствующие модели.

```bash
ollama pull qwen3:4b-instruct
ollama pull bge-m3
```

Если Ollama не отвечает, запустите службу командой `sudo systemctl start ollama` и повторите проверку. При работающей службе второй процесс `ollama serve` не нужен.

## 2. Соберите и запустите контейнер

Из корня проекта выполните

```bash
mkdir -p logs
docker compose config --quiet
docker compose up -d --build rag
docker compose ps
docker compose logs -f --tail=80 rag
```

При первой сборке нужен интернет для загрузки образов, Gradle и зависимостей. Затем сервис читает корпус из `docs/` и создаёт векторный индекс. Первый запуск может занять несколько минут. Дождитесь строки `Started RagApplication`. Нажмите **Ctrl+C** для выхода из просмотра журнала. Контейнер продолжит работу.

В режиме host колонка PORTS может быть пустой. Проверьте доступность API без запуска генерации.

```bash
curl -sS -o /dev/null -w 'HTTP %{http_code}\n' http://127.0.0.1:8000/ask
```

**HTTP 405** здесь ожидаем. Сервис отвечает, а для вопроса требуется POST.

## 3. Задайте вопрос по двум документам

```bash
curl -sS --max-time 310 \
  -H 'Content-Type: text/plain; charset=UTF-8' \
  --data-binary 'Сколько полных лет было Инне Игоревне Хордовой в день запуска аппарата «Периметр-1»?' \
  -w '\nHTTP %{http_code} · %{time_total} с\n' \
  http://127.0.0.1:8000/ask
```

Ожидаемый результат — **HTTP 200, 31 год и два источника**. Формулировка ответа может отличаться. Проверьте даты вручную.

| Документ | Что нужно найти |
|---|---|
| [Биография Инны Хордовой](docs/04_persony/hordova_inna_igorevna.md) | Родилась 26 ноября 1979 года |
| [Паспорт Периметра-1](docs/08_specifikacii/perimetr-1_pasport.md) | Запуск 8 апреля 2011 года |

День рождения в 2011 году ещё не наступил. Число 31 — эталон для самостоятельной проверки. Код 200 сам по себе не подтверждает правильность ответа.

## 4. Проверьте, как обработан запрос

```bash
docker compose ps
tail -n 1 logs/queries.jsonl | python3 -m json.tool --no-ensure-ascii
```

Для форматирования нужен Python 3. Без него используйте `tail -n 1 logs/queries.jsonl`.

- `graph` показывает шаги поиска, `embedding` — вызов векторного поиска.
- `found` содержит выдачу, `retrieved_chunks` — фрагменты, переданные финальной модели.
- `raw_answer` может содержать JSON с датами. Возраст рассчитывает приложение.
- `answer` и `sources` показывают итоговый ответ и пути относительно `docs/`.
- `refusal_reason` помогает разобрать отказ, `latency_ms` показывает время в миллисекундах.

Для повторного вопроса выполните команду из шага 3 с другим текстом. После изменения корпуса выполните `docker compose restart rag`. После изменения кода повторите `docker compose up -d --build rag`.

## 5. Остановите проверку

```bash
docker compose down
```

Журнал и именованный том индекса сохранятся. Для повторного запуска того же образа используйте `docker compose up -d rag`. Служба Ollama продолжит работать, а порт 8000 освободится.

## Если что-то пошло не так

| Симптом | Что проверить |
|---|---|
| `permission denied` при обращении к Docker | Проверьте доступ пользователя к Docker командой `docker info`. Если служба остановлена, выполните `sudo systemctl start docker`. |
| Ошибка сборки образа | Выполните `docker compose --progress=plain build rag` и проверьте доступ к реестру образов и загрузкам Gradle. |
| Контейнер завершился или порт не отвечает | Посмотрите `docker compose ps -a` и `docker compose logs --tail=150 rag`. Проверьте, что порт 8000 свободен и запуск завершён. |
| Ошибка модели или HTTP 502 | Проверьте `ollama list`, `curl -fsS http://127.0.0.1:11434/api/tags` и `journalctl -u ollama -n 50 --no-pager`. |
| Ответ обрезается или модель теряет факты | Сразу после запроса посмотрите `ollama ps`. В контрольных прогонах контекст Ollama составлял 16384 токена. Docker не меняет настройки службы на хосте. |
| Получен отказ при HTTP 200 | Сравните `raw_answer`, `refusal_reason` и `retrieved_chunks`. Это отдельная проверка качества поиска и генерации. |

Для этой проверки отправляйте запросы на порт 8000. Команда `python3 eval/experiments.py run cascade` запускает отдельный Java-процесс и не проверяет уже работающий контейнер.
