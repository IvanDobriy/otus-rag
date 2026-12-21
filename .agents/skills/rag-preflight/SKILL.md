---
name: rag-preflight
description: Проверяй готовность otus-rag перед сдачей и после изменения Docker, настроек моделей или оценщика. Используй чистый клон, Compose и штатный прокси.
---

# Проверка перед сдачей

> [AI-generated]

1. Проверь чистоту дерева и запиши SHA. Клонируй проверяемый коммит в новый каталог, например через `git clone --no-local . "$(mktemp -d)"`. Работай в клоне. Если есть незакоммиченные правки, проверь их в отдельном временном снимке и явно укажи это ограничение.
2. Выполни `./gradlew check bootJar`, проверь `ollama list` и доступ из Docker к обеим моделям по [инструкции](../../../DOCKER_RUN.md). Выбери уникальное имя проекта Compose. Не останавливай чужие контейнеры.
3. Без переопределений модели и URL выполни `docker compose config`, затем `docker compose build` и `docker compose up -d`. Проверь готовность GET /ask по HTTP 405 за 600 секунд с пустым томом. Проверь POST из README, UTF-8 и существование источников в docs. Запиши ОС и все отклонения от запуска по умолчанию.
4. Запусти `python3 eval/proxy.py --model qwen3:8b` в отдельном терминале. Проверь модель в `http://127.0.0.1:11500/_stats`. Пересоздай сервис командой `LLM_BASE_URL=http://host.docker.internal:11500/v1 docker compose up -d --force-recreate`. Дождись готовности. На Windows задай переменную через PowerShell.
5. Выполни `python3 eval/run.py --name preflight --only Q1,Q6,Q10,Q11,Q22,Q23,Q25,Q26`. Для каждой строки проверь ответ вручную, отсутствие error, logged, рост счётчиков запросов и токенов. Сопоставь found, retrieved_chunks, sources и answer с logs/queries.jsonl. Сохрани JSON в eval_results основной рабочей копии. Для Q23 сохрани запись журнала, проверь evidence_checked, raw_answer, answer_supported, step_errors и refusal_reason. Последним шагом укажи SHA, настройки и фактический результат в REPORT.md. При ошибках опиши причину и не объявляй сдачу готовой.
6. Останови только свой прокси и выполни `docker compose down -v` только для временного проекта. Полные замеры выполняй по rag-eval.
