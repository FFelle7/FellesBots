"""Run with python -m unittest discover -s tools."""
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from xml.etree import ElementTree

import benchmark


class ReportTests(unittest.TestCase):
    def test_draws_and_reversed_results(self):
        with TemporaryDirectory() as folder:
            log = Path(folder) / "latest.log"
            log.write_text("unrelated line\n" + "".join(
                f"[server] (F-Bots) FIGHT dia-v2: t1 vs t2 -> {winner} in 300s, damage 55 / 82\n"
                for winner in ("draw", "t2", "draw")
            ), encoding="utf-8")
            rows = benchmark.read_log(log)
        counts = benchmark.summarize(rows, 3)
        self.assertEqual(counts["dia-v2", "t1", "t2"], {"draw": 2, "t2": 1})
        svg = ElementTree.fromstring(benchmark.chart(counts, 3))
        self.assertEqual([node.text for node in list(svg[-1])[-3:]], ["0", "2", "1"])

    def test_reject_incomplete_data(self):
        for sample in ([], [("sword", "t1", "t2", "draw")]):
            with self.assertRaises(ValueError):
                benchmark.summarize(sample, 40)

    def test_reject_unknown_winner(self):
        with self.assertRaises(ValueError):
            benchmark.summarize([("sword", "t1", "t2", "t3")], 1)


if __name__ == "__main__":
    unittest.main()
