# Запуск RAG в Windows через Docker Compose

> [AI-generated]

Запустите Docker Desktop в режиме Linux-контейнеров и Ollama для Windows. В настройках Ollama задайте длину контекста 16384 токена.

## 1. Настройте `.env` для Windows

**В `.env.example` по умолчанию включён блок Linux.** Откройте PowerShell в папке с `docker-compose.yml`. Создайте `.env` из примера, если файла ещё нет, и откройте его в Блокноте.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
notepad.exe .env
```

В файле `.env` закомментируйте все три строки блока Linux и снимите `#` с трёх строк блока Windows. Для Ollama на этом же компьютере оставьте активными следующие строки.

```dotenv
LLM_MODEL=qwen3:8b
EMBEDDING_MODEL=bge-m3
OLLAMA_HOST=host.docker.internal:11434
RAG_NETWORK_MODE=bridge
RAG_BIND_ADDRESS=0.0.0.0
```

Сохраните файл под именем `.env` рядом с `docker-compose.yml`. Проверьте, что Windows не добавила расширение `.txt`. Выполните `docker compose config`. Для `LLM_BASE_URL` и `EMBEDDING_BASE_URL` ожидается `http://host.docker.internal:11434/v1`. Если видите другой адрес, проверьте переопределения этих переменных в `.env` и PowerShell.

## 2. Запустите приложение

При первом запуске скачайте модели и запустите приложение.

```powershell
ollama pull qwen3:8b
ollama pull bge-m3
docker compose up -d --build
docker compose logs -f rag
```

Дождитесь сообщения `Started RagApplication`. Первая индексация может занять до 10 минут. Нажмите Ctrl+C, чтобы выйти из просмотра логов. Контейнер продолжит работать.

## 3. Проверьте API в том же окне PowerShell

```powershell
$question = "Кто и когда основал Институт плоской космологии?"
Invoke-RestMethod -Uri "http://127.0.0.1:8000/ask" -Method Post -ContentType "text/plain; charset=utf-8" -Body ([System.Text.Encoding]::UTF8.GetBytes($question))
```

В ответе должны быть имя основателя, дата и путь к документу.

Для остановки выполните `docker compose down`. Для повторного запуска используйте `docker compose up -d`. Индекс сохранится.
