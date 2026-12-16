"""Run comparable RAG experiments through the course evaluator or compare its JSON results."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import time
from urllib.request import urlopen


ROOT = Path(__file__).resolve().parent.parent
VARIANTS = {
    # The first four entries each change one setting from the preceding entry.
    "simple": {"RAG_RANKING": "simple", "RAG_STEMMING": "false", "RAG_MAX_RESULTS": "6"},
    "bm25": {"RAG_RANKING": "bm25", "RAG_STEMMING": "false", "RAG_MAX_RESULTS": "6"},
    "bm25-stem": {"RAG_RANKING": "bm25", "RAG_STEMMING": "true", "RAG_MAX_RESULTS": "6"},
    "bm25-stem-top1": {"RAG_RANKING": "bm25", "RAG_STEMMING": "true", "RAG_MAX_RESULTS": "1"},
    # Isolate question-sentence weighting relative to bm25-stem.
    "bm25-stem-focus": {"RAG_RANKING": "bm25", "RAG_STEMMING": "true", "RAG_MAX_RESULTS": "6",
                        "RAG_QUESTION_BOOST": "2.0"},
    "bm25-csv-labels": {"RAG_RANKING": "bm25", "RAG_STEMMING": "true", "RAG_MAX_RESULTS": "6",
                        "RAG_QUESTION_BOOST": "2.0", "RAG_CSV_LABELS": "true"},
    "bm25-csv-aliases": {"RAG_RANKING": "bm25", "RAG_STEMMING": "true", "RAG_MAX_RESULTS": "6",
                         "RAG_QUESTION_BOOST": "2.0", "RAG_CSV_LABELS": "true", "RAG_CSV_ALIASES": "true"},
    "bm25-csv-follow-up": {"RAG_RANKING": "bm25", "RAG_STEMMING": "true", "RAG_MAX_RESULTS": "6",
                           "RAG_QUESTION_BOOST": "2.0", "RAG_CSV_LABELS": "true", "RAG_FOLLOW_UP": "true"},
    "bm25-csv-adaptive": {"RAG_RANKING": "bm25", "RAG_STEMMING": "true", "RAG_MAX_RESULTS": "6",
                          "RAG_QUESTION_BOOST": "2.0", "RAG_CSV_LABELS": "true", "RAG_FOLLOW_UP": "true",
                          "RAG_ADAPTIVE_CONTEXT": "true"},
    "embedding": {"RAG_RANKING": "embedding", "RAG_STEMMING": "true", "RAG_MAX_RESULTS": "6",
                  "RAG_QUESTION_BOOST": "2.0", "EMBEDDING_CACHE": "true"},
}
VARIANTS["bm25-csv-dependent"] = {**VARIANTS["bm25-csv-follow-up"], "RAG_DEPENDENT_SEARCH": "true"}
VARIANTS["fact-fusion"] = {**VARIANTS["bm25-csv-dependent"], "RAG_RANKING": "fact_fusion"}
VARIANTS["fact-checked"] = {**VARIANTS["fact-fusion"], "RAG_CHECK_EVIDENCE": "true"}
VARIANTS["cascade"] = {**VARIANTS["fact-checked"], "RAG_RANKING": "cascade"}
VARIANTS["late-fusion"] = {**VARIANTS["bm25-csv-dependent"], "RAG_RANKING": "late_fusion"}
VARIANTS["hybrid"] = {**VARIANTS["bm25-csv-dependent"], "RAG_RANKING": "hybrid"}
VARIANTS["embedding-uncached"] = {**VARIANTS["embedding"], "EMBEDDING_CACHE": "false"}


def wait_for_port(url, process, timeout=60):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError(f"Process exited with code {process.returncode}")
        try:
            with urlopen(url, timeout=1):
                return
        except OSError as error:
            if getattr(error, "code", None) == 405:
                return
            time.sleep(0.5)
    raise RuntimeError(f"Service failed to start: {url}")


def terminate(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()


def run(args):
    opts = ["--model", args.model, "--port", str(args.proxy_port)]
    if args.only:
        opts += ["--only", args.only]
    if args.questions:
        opts += ["--questions", str(args.questions.resolve())]
    proxy = subprocess.Popen(
        [sys.executable, "eval/proxy.py", "--model", args.model,
         "--port", str(args.proxy_port), "--ollama", args.ollama],
        cwd=ROOT,
    )
    try:
        wait_for_port(f"http://127.0.0.1:{args.proxy_port}/_stats", proxy)
        for variant in args.variant:
            evaluate = [sys.executable, "eval/run.py", "--name", variant, *opts]
            if variant == "grep":
                subprocess.run([*evaluate, "--baseline"], cwd=ROOT, check=True)
                continue
            env = dict(os.environ, RAG_QUESTION_BOOST="1.0", RAG_CSV_LABELS="false", RAG_CSV_ALIASES="false", RAG_FOLLOW_UP="false",
                       RAG_CHECK_EVIDENCE="false", RAG_ADAPTIVE_CONTEXT="false", RAG_DEPENDENT_SEARCH="false")
            env.setdefault("EMBEDDING_BASE_URL", args.ollama)
            env.update(VARIANTS[variant])
            env.update(LLM_BASE_URL=f"http://127.0.0.1:{args.proxy_port}/v1", LLM_MODEL=args.model,
                       SERVER_PORT=str(args.app_port), RAG_CHUNK_CHARS="1100",
                       DOCS_DIR="docs", INDEX_FILE="index/chunks.json", QUERY_LOG="logs/queries.jsonl")
            if variant == "bm25-csv-aliases":
                env["INDEX_FILE"] = "index/chunks-csv-aliases.json"
            app = subprocess.Popen(["java", "-jar", str(args.jar.resolve())], cwd=ROOT, env=env)
            try:
                url = f"http://127.0.0.1:{args.app_port}/ask"
                wait_for_port(url, app, timeout=600)
                subprocess.run([*evaluate, "--url", url], cwd=ROOT, check=True)
            finally:
                terminate(app)
    finally:
        terminate(proxy)


def compare(args):
    first, second = [json.loads(path.read_text(encoding="utf-8")) for path in (args.before, args.after)]
    if first["model"] != second["model"] or first["questions"] != second["questions"]:
        raise SystemExit("Для сравнения нужны одинаковая модель и набор вопросов")
    old = {row["id"]: row for row in first["rows"]}
    new = {row["id"]: row for row in second["rows"]}
    if {(key, row["question"], row["expected"]) for key, row in old.items()} != {
            (key, row["question"], row["expected"]) for key, row in new.items()}:
        raise SystemExit("Состав вопросов или эталонные ответы различаются")
    print(f"{first['name']} → {second['name']}")
    for key, label in (("correct", "Точность, %"), ("search", "Полнота поиска@5, %"),
                       ("seconds", "Медиана, с"), ("tokens", "Токенов на вопрос")):
        before, after = first["summary"][key], second["summary"][key]
        delta = "" if before is None or after is None else f" ({after - before:+.1f})"
        print(f"{label}  {before} → {after}{delta}")
    for flag, label in ((True, "Стали верными"), (False, "Стали ошибочными")):
        print(label, ", ".join(key for key in old if old[key]["ok"] != new[key]["ok"]
                               and new[key]["ok"] == flag) or "—", sep="  ")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    runner = commands.add_parser("run")
    runner.add_argument("variant", nargs="+", choices=["grep", *VARIANTS])
    runner.add_argument("--jar", type=Path, default=ROOT / "build/libs/simple-rag.jar")
    runner.add_argument("--model", default="qwen3:4b-instruct")
    runner.add_argument("--ollama", default="http://localhost:11434")
    runner.add_argument("--proxy-port", type=int, default=11500)
    runner.add_argument("--app-port", type=int, default=8000)
    runner.add_argument("--only")
    runner.add_argument("--questions", type=Path)
    runner.set_defaults(handler=run)
    comparison = commands.add_parser("compare")
    comparison.add_argument("before", type=Path)
    comparison.add_argument("after", type=Path)
    comparison.set_defaults(handler=compare)
    arguments = parser.parse_args()
    arguments.handler(arguments)
