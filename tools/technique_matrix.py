"""Regenerate docs/technique-matrix.md from Technique.java (which tier knows what).

    python tools/technique_matrix.py
"""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TIERS = ["T5", "T4", "T3", "T2", "T1", "T0"]
ORDER = {"T5": 0, "T4": 1, "T3": 2, "T2": 3, "T1": 4, "T0": 5, "BOSS": 5}
PAT = re.compile(r"(/\*\*(?:(?!\*/).)*\*/)|(\n\s*([A-Z_]+)\(Tier\.([A-Z0-9]+)((?:,\s*(?:true|false))*)\)[,;])", re.S)


def main():
    source = (ROOT / "src/main/java/carpetf/bot/Technique.java").read_text(encoding="utf-8")
    body = source[source.index("enum Technique {"):]
    rows, doc = [], ""
    for m in PAT.finditer(body):
        if m.group(1):
            doc = re.sub(r"\s+", " ", re.sub(r"(/\*\*|\*/|\n\s*\*)", " ", m.group(1))).strip()
            continue
        flags = [x.strip() for x in m.group(5).split(",") if x.strip()]
        experimental = len(flags) >= 2 and flags[1] == "true"
        name, start = m.group(3), m.group(4)
        marks = ["test only" if experimental else ("✓" if i >= ORDER[start] else "") for i in range(len(TIERS))]
        text = doc if len(doc) <= 120 else doc[:117] + "..."
        rows.append(f"| `{name}` | {start} | " + " | ".join(marks) + f" | {text} |")
        doc = ""
    header = "| Technique | From | " + " | ".join(TIERS) + " | What it is |\n|---|---|" + "---|" * len(TIERS) + "---|"
    out = ("# Technique by tier (generated from Technique.java)\n\nBoss = T0. \"test only\": experimental, off in play "
           "(measured worse or neutral). How well a known technique is executed comes from the tier numbers (Tier.java, "
           "Skill.LATE, Skill misjudgement).\n\n" + header + "\n" + "\n".join(rows) + "\n")
    (ROOT / "docs/technique-matrix.md").write_text(out, encoding="utf-8")
    print(f"{len(rows)} techniques")


if __name__ == "__main__":
    main()
