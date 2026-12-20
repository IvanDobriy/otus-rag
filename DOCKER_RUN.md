# Запуск в Docker

> [AI-generated]

Понадобятся Docker Compose, работающая на хосте Ollama с контекстом 16384 и модели `qwen3:8b` и `bge-m3`. Для установки выполните команды из [README](README.md). При нехватке видеопамяти оставьте доступной оперативную память для вычислений на CPU. Холодный запуск и ответы могут занять больше времени.

## Сеть

На Docker Desktop используйте штатное имя host.docker.internal. В Linux Compose связывает его с host-gateway. Если Ollama слушает только 127.0.0.1, контейнеру нужен доступ через адрес моста. Можно запустить Ollama на адресе моста или временно перенаправить порт с помощью socat, не открывая Ollama для всей локальной сети.

В Bash из корня проекта выполните следующие команды для стандартной сети Docker Engine. Убедитесь, что имя проекта свободно. Оставьте socat в отдельном терминале до конца проверки.

```bash
export COMPOSE_PROJECT_NAME=ragcheck
docker compose create
gateway=$(docker network inspect bridge --format '{{(index .IPAM.Config 0).Gateway}}')
subnet=$(docker network inspect ragcheck_default --format '{{(index .IPAM.Config 0).Subnet}}')
socat TCP4-LISTEN:11434,bind="$gateway",range="$subnet",reuseaddr,fork TCP4:127.0.0.1:11434
```

Во втором терминале задайте то же имя проекта, если использовали команды выше. В обычной конфигурации достаточно выполнить из корня

```bash
docker compose up --build
```

API доступен на http://127.0.0.1:8000/ask. При занятом порте задайте APP_PORT=18000 и замените порт в клиенте. Проверьте пример из README и последнюю запись logs/queries.jsonl. На Linux файлы журнала могут принадлежать root.

## Проверка подсчёта токенов

Запустите `python3 eval/proxy.py --model qwen3:8b` на хосте в доверенной сети. В Linux штатный прокси слушает все интерфейсы. Ограничьте входящие подключения брандмауэром. В другом терминале выполните

```bash
LLM_BASE_URL=http://host.docker.internal:11500/v1 docker compose up -d --force-recreate
python3 eval/run.py --name preflight --only Q1,Q10,Q23,Q26
curl -fsS http://127.0.0.1:11500/_stats
```

В PowerShell задайте `$env:LLM_BASE_URL = "http://host.docker.internal:11500/v1"` перед запуском Compose. Дождитесь готовности API до запуска оценщика. Убедитесь, что запросы и токены учтены. Адрес эмбеддингов задаётся независимо через EMBEDDING_BASE_URL. Завершите проверку командой `docker compose down` и остановите временные процессы.

При переходе на локальный запуск Java используйте отдельный рабочий каталог или заранее создайте доступный для записи файл журнала до первого запуска контейнера командой `mkdir -p logs && touch logs/queries.jsonl`. Если журнал уже создан от root, сохраните его и выполняйте локальные эксперименты в другом клоне.
