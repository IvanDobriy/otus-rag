# RAG по документам Института плоской космологии

API на Java 25, Spring Boot 3.5 и LangChain4j. Принимает вопрос в `text/plain` и возвращает ответ по-русски со списком файлов. При отсутствии подтверждения возвращает «В документах нет ответа».

## Запуск из свежего клона

Установите Docker с Compose и Ollama. Ollama работает на хосте. На Linux запустите её на интерфейсе, доступном из Docker, с контекстом 16384. Если Ollama уже запущена как служба, задайте эти переменные в конфигурации службы и перезапустите её.

```bash
OLLAMA_HOST=0.0.0.0 OLLAMA_CONTEXT_LENGTH=16384 ollama serve
```

В другом терминале из корня проекта:

```bash
ollama pull qwen3:4b-instruct
ollama pull bge-m3
docker compose up --build
```

```bash
curl -fsS http://localhost:8000/ask \
  -H 'Content-Type: text/plain; charset=UTF-8' \
  --data-binary 'Кто и когда основал Институт плоской космологии?'
```

Можно также спросить «На какой высоте над Плоским морем находится обсерватория, где живёт кошка Абсцисса?» или «Когда запустили Периметр-1?». Длинное письмо можно передать как `--data-binary @letter.txt`.

Для проверки по исходному заданию переключите модель:

```bash
ollama pull qwen3:8b
LLM_MODEL=qwen3:8b docker compose up
```

`LLM_BASE_URL` принимает адрес OpenAI-совместимой точки входа. Для прокси на хосте используйте `http://host.docker.internal:11500/v1`. При запуске Java вне Docker адрес по умолчанию — `http://localhost:11434/v1`.

```bash
./gradlew check bootJar
java -jar build/libs/simple-rag.jar
```

Приложение читает `docs/` при старте. После редактирования документа выполните `docker compose restart rag`. Журнал доступен в `logs/queries.jsonl`, кеш нарезки документов хранится в Docker volume.

## Варианты поиска

| Вариант | `RAG_RANKING` | `RAG_STEMMING` | `RAG_MAX_RESULTS` |
| --- | --- | --- | ---: |
| `simple` | simple | false | 6 |
| `bm25` | bm25 | false | 6 |
| `bm25-stem` | bm25 | true | 6 |
| `bm25-stem-top1` | bm25 | true | 1 |

Размер фрагмента задаёт `RAG_CHUNK_CHARS` (1100 по умолчанию).
По умолчанию используется векторный поиск `RAG_RANKING=embedding`. Эмбеддинги
`bge-m3` хранятся в RAM процесса и заново вычисляются при старте. Адрес Ollama
для эмбеддингов задаёт `EMBEDDING_BASE_URL`, модель — `EMBEDDING_MODEL`, порог
сходства — `EMBEDDING_MIN_SCORE`. Поиск возвращает до шести фрагментов.
Чтобы включить BM25, запустите `RAG_RANKING=bm25 docker compose up`.
Для CSV BM25 по умолчанию индексирует строки с подписями колонок, а в промпт
передаёт фрагмент оригинала с заголовком. `RAG_CSV_LABELS=false` отключает
обогащение. Для сравнения используйте `bm25-stem-focus` и `bm25-csv-labels`.
Экспериментальный режим `RAG_CSV_ALIASES=true` добавляет к поисковой копии
краткие синонимы колонок из локальной LLM. Он работает в BM25 с подписями
колонок. Для замера используйте `python3 eval/experiments.py run bm25-csv-aliases`.
Первый запуск обращается к модели для каждой таблицы, повторный берёт
результат из кеша.
Эксперимент `RAG_FOLLOW_UP=true` разрешает BM25 выполнить один дополнительный
поиск для вопросов о возрасте на дату события или о руководителе при событии
и его годе рождения. Замер запускается через `python3 eval/experiments.py run bm25-csv-follow-up`.
Эксперимент `RAG_DEPENDENT_SEARCH=true` разрешает BM25 до двух дополнительных
поисков, когда следующий запрос зависит от объекта из найденного фрагмента.
Сравнение на небольшой выборке запускается командой
`python3 eval/experiments.py run bm25-csv-follow-up bm25-csv-dependent --only Q6,Q9,Q10,Q11`.
Эксперимент `RAG_ADAPTIVE_CONTEXT=true` сокращает контекст короткого вопроса
до трёх фрагментов, если лидирующий результат достаточно уверенный и первые
три покрывают большинство поисковых слов. Длинные, составные и двухшаговые
вопросы используют обычный лимит. Замер запускается через
`python3 eval/experiments.py run bm25-csv-adaptive`. Для строкового поиска можно передать `/ask?mode=grep`. Сравнительный прогон `grep` использует отдельного агента курса.

Для экспериментов нужны Python 3.10+ и JDK 25. Остановите приложение на используемом порту либо передайте `--app-port`.

```bash
./gradlew bootJar
python3 eval/experiments.py run grep simple bm25 bm25-stem bm25-stem-top1
python3 eval/experiments.py run embedding
python3 eval/experiments.py compare eval_results/ПЕРВЫЙ.json eval_results/ВТОРОЙ.json
```

`--only Q1,Q5` ограничивает прогон для отладки. `--model qwen3:8b` запускает отдельную серию с моделью курса. Подробный порядок работы описан в [skill](.agents/skills/rag-eval/SKILL.md).
