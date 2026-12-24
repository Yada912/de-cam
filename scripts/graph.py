"""Rebuilds graphify-out, then links the research and decision notes to each other.

graphify already links a note to the code it names. It does not know that "Affects D1" points at
decision D1, so this adds those links. Run it from anywhere: py -3 scripts/graph.py
"""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GRAPH = ROOT / "graphify-out" / "graph.json"


def graphify(*args):
    env = {**os.environ, "PYTHONIOENCODING": "utf-8"}
    subprocess.run([sys.executable, "-m", "graphify", *args], cwd=ROOT, env=env, check=True)


def main():
    graphify("update", ".")
    graph = json.loads(GRAPH.read_text(encoding="utf-8"))
    notes = {}
    for node in graph["nodes"]:
        if (node.get("source_file") or "").endswith(".md") and (match := re.match(r"([DR]\d+) ", node["label"])):
            notes[match[1]] = node["id"]

    existing = {(link["source"], link["target"]) for link in graph["links"]}
    added = 0
    for name in ("DECISIONS.md", "RESEARCH.md"):
        text = (ROOT / "docs" / name).read_text(encoding="utf-8")
        for section in re.split(r"^## ", text, flags=re.M)[1:]:
            source = section.split(" ", 1)[0]
            for target in set(re.findall(r"\b[DR]\d+\b", section)) - {source}:
                pair = (notes[source], notes[target])  # A typo in a note should fail here.
                if pair in existing:
                    continue
                graph["links"].append({
                    "source": pair[0], "target": pair[1], "relation": "affects", "confidence": "EXTRACTED",
                    "confidence_score": 1, "source_file": f"docs/{name}", "weight": 1, "_origin": "notes",
                })
                added += 1

    GRAPH.write_text(json.dumps(graph, ensure_ascii=False, indent=1), encoding="utf-8")
    graphify("cluster-only", ".", "--no-label")
    print(f"Added {added} links between notes.")


if __name__ == "__main__":
    main()
