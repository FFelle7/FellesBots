"""Turn one F-Bots tournament log into a small CSV and a GitHub-ready chart."""
import argparse
import csv
from collections import Counter, defaultdict
from html import escape
from pathlib import Path
import re

FIGHT = re.compile(r"\(F-Bots\) FIGHT ([\w+-]+): (\w+) vs (\w+) -> (\w+) in (\d+)s, damage (\d+) / (\d+)$")
FIELDS = ("kit", "first", "second", "winner", "game_seconds", "first_damage", "second_damage")


def read_log(path):
    rows = []
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        if "(F-Bots) FIGHT " in line:
            match = FIGHT.search(line)
            if not match:
                raise ValueError("Unexpected fight format. Use a standard tier tournament log.")
            rows.append(match.groups())
    return rows


def summarize(rows, rounds):
    counts = defaultdict(Counter)
    for kit, first, second, winner, *_ in rows:
        if first == second or winner not in (first, second, "draw"):
            raise ValueError("Expected distinct tiers and a known outcome")
        counts[kit, first, second][winner] += 1
    if not counts or any(c.total() != rounds for c in counts.values()):
        raise ValueError(f"Expected {rounds} fights per pairing")
    return counts


def chart(counts, rounds):
    height = 146 + 58 * len(counts)
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 920 {height}" width="920" height="{height}">',
             '<rect width="100%" height="100%" fill="#111c29" rx="14"/>',
             '<g font-family="Segoe UI, sans-serif" fill="#f3f6fb" font-size="18">',
             '<text x="30" y="40" font-weight="bold" font-size="24">Head-to-head results</text>',
             f'<text x="890" y="40" text-anchor="end">{rounds} fights per row</text>']
    colors = ("#55d8bc", "#a9b5cb", "#ffb770")
    for x, label, color in zip((30, 230, 375), ("First tier wins", "Draws", "Second tier wins"), colors):
        parts.append(f'<circle cx="{x+7}" cy="79" r="7" fill="{color}"/><text x="{x+23}" y="85">{label}</text>')
    for i, ((kit, a, b), c) in enumerate(counts.items()):
        y = 116 + 58 * i
        label = escape(f"{kit}   /   {a.upper()} vs {b.upper()}")
        parts.append(f'<text x="30" y="{y+22}">{label}</text>')
        x = 245
        for outcome, color in zip((a, "draw", b), colors):
            w = 487 * c[outcome] / rounds
            parts.append(f'<rect x="{x}" y="{y}" width="{w}" height="31" fill="{color}"/>')
            x += w
        for j, key in enumerate((a, "draw", b)):
            parts.append(f'<text x="{780+50*j}" y="{y+22}" text-anchor="end" fill="{colors[j]}">{c[key]}</text>')
    return "\n".join(parts + ["</g></svg>"]) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    parser.add_argument("output", type=Path, help="directory for fights.csv and outcomes.svg")
    parser.add_argument("--rounds", default=40, type=int)
    args = parser.parse_args()
    rows = read_log(args.log)
    counts = summarize(rows, args.rounds)
    args.output.mkdir(parents=True, exist_ok=True)
    with (args.output / "fights.csv").open("w", newline="", encoding="utf-8") as out:
        writer = csv.writer(out, lineterminator="\n")
        writer.writerow(FIELDS)
        writer.writerows(rows)
    (args.output / "outcomes.svg").write_text(chart(counts, args.rounds), encoding="utf-8")
    for key, outcomes in counts.items():
        print(*key, dict(outcomes))


if __name__ == "__main__":
    main()
