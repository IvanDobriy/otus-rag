---
name: rag-eval
description: Run and compare controlled search experiments in this repository. Use for a grep baseline, a configured RAG run, or diagnosis of changes in per-question scores.
---

# Проверка RAG

1. Из корня проверь `ollama list` и `curl -fsS http://localhost:11434/api/tags`. Запуск и параметры контекста описаны в `README.md`. Для сдачи используй только `qwen3:8b` с контекстом 16384. Перед замерами пройди [проверку Compose](../rag-preflight/SKILL.md). Все сравниваемые прогоны должны использовать одну модель и один набор вопросов.
2. Собери `./gradlew check bootJar`. Запусти, например, `python3 eval/experiments.py run cascade grep`. Команда запускает прокси и приложение, проверяет текущий каскад и штатного grep-агента на всех 26 вопросах и сохраняет JSON в `eval_results/`. Для базового агента используй `run grep`. Для быстрой проверки доступны `--only Q1,Q5` и `--app-port 18000`.
3. Сравни результаты командой `python3 eval/experiments.py compare BEFORE.json AFTER.json`. Сообщи изменение accuracy, полноты поиска@5, медианного времени и токенов на вопрос. Перечисли вопросы, которые стали верными или ошибочными. У grep-агента штатный оценщик не измеряет полноту поиска.
4. Для проблемных вопросов найди исходный запрос в `logs/queries.jsonl`. Сопоставь документы в `found` с фрагментами в `retrieved_chunks` и полученным ответом. При нулевых токенах проверь, что приложение обращается через прокси и что модель вернула метрики.
5. Сохрани каждое сравнение в новом Markdown-файле `reports/YYYY-MM-DD_<сравнение>.md`. Укажи дату запуска, конфигурации, выборку, измеренные отличия и ссылки на исходные JSON. Если имя занято, добавь время завершения к имени файла. Добавь ссылку в раздел «Датированные отчёты» в `REPORT.md`.
