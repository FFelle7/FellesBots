"""Summarise F-Bots test telemetry (COUNT <group> t ... lines) from a server log.

    python tools/telemetry.py run/logs/latest.log

Per test group (name prefix + tier + flags): hit accuracy, crit / sprint-hit / combo share of hits, time at each
distance from the target, time eating and webbed, hits taken while eating (per 100 ticks eating), and how often the
bot stood in reach with a charged weapon and its crosshair on without swinging.
"""
import re
import sys
from collections import defaultdict

LINE = re.compile(r"COUNT (\S+) t (.+?) = (\d+)")


def main(path):
    groups = defaultdict(dict)
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            m = LINE.search(line)
            if m:
                groups[m.group(1)][m.group(2)] = int(m.group(3))
    def pct(a, b):
        return f"{100 * a / b:5.1f}%" if b else "   - "
    print(f"{'group':28} {'hit%':>6} {'crit%':>6} {'sprnt%':>6} {'combo%':>6} {'<2.5':>6} {'2.5-3.1':>7} {'3.1-4.5':>7} {'>4.5':>6} {'eat%':>6} {'web%':>6} {'hitEat':>6} {'idle%':>6} {'open%':>6}")
    for g, c in sorted(groups.items()):
        fight = c.get("ticks fighting", 0)
        hits = c.get("hit", 0)
        eat = c.get("ticks eating", 0)
        print(f"{g:28} {pct(hits, c.get('swing', 0)):>6} {pct(c.get('crit', 0), hits):>6} {pct(c.get('sprint hit', 0), hits):>6}"
              f" {pct(c.get('combo hit', 0), hits):>6} {pct(c.get('ticks dist <2.5', 0), fight):>6}"
              f" {pct(c.get('ticks dist 2.5-3.1', 0), fight):>7} {pct(c.get('ticks dist 3.1-4.5', 0), fight):>7}"
              f" {pct(c.get('ticks dist >4.5', 0), fight):>6} {pct(eat, fight):>6} {pct(c.get('ticks webbed', 0), fight):>6}"
              f" {(100 * c.get('hit while eating', 0) / eat if eat else 0):6.1f} {pct(c.get('ticks idle ready', 0), fight):>6}"
              f" {pct(c.get('opened exchange', 0), c.get('exchanges', 0)):>6}")
    print()
    print("exchanges: initiated / opened (first hit) / won / lost / disengaged first / combos landed / comboed, per exchange")
    for g, c in sorted(groups.items()):
        n = c.get("exchanges", 0)
        if n:
            print(f"{g:28} n={n:5d} init {pct(c.get('initiated exchange', 0), n)} open {pct(c.get('opened exchange', 0), n)}"
                  f" won {pct(c.get('won exchange', 0), n)} lost {pct(c.get('lost exchange', 0), n)}"
                  f" left {pct(c.get('disengaged', 0), n)} combo {pct(c.get('combo (3+ unanswered)', 0), n)}"
                  f" comboed {pct(c.get('comboed (3+ unanswered)', 0), n)}  jr {c.get('jr done', 0)}/{c.get('jr planned', 0)}")
    print()
    print("tactical objectives (share of decisions) and switches:")
    for g, c in sorted(groups.items()):
        objs = {k[4:]: v for k, v in c.items() if k.startswith("obj ")}
        total = sum(objs.values())
        if total:
            print(f"{g:28} " + " ".join(f"{k}={100 * v / total:.0f}%" for k, v in sorted(objs.items(), key=lambda kv: -kv[1]))
                  + f"  switches={c.get('switch', 0)}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "run/logs/latest.log")
