"""Check the shipped Royale structures without modifying the source tree."""
import gzip
import importlib
import json
from pathlib import Path
import tempfile

import build_all
import kit
import poi


def verify(directory):
    builds = {key: importlib.import_module(key).build for key in ["colosseum", *build_all.DESIGNS]}
    builds.update(poi.DESIGNS)
    if set(builds) != {p.stem for p in build_all.RES.glob("*.nbt")}:
        raise ValueError("Generator list differs from the packaged structures")
    results = {}
    for key, make in builds.items():
        kit.PLAZA = 11 if key in poi.DESIGNS else 60
        design = make()
        design.finish()
        checks = design.check(verbose=False)
        path = directory / (key + ".nbt")
        info = design.export(path)
        shipped = build_all.RES / path.name
        # The gzip header includes the export time.
        matches = gzip.decompress(path.read_bytes()) == gzip.decompress(shipped.read_bytes())
        results[key] = dict(blocks=info["blocks"], size=info["size"],
                            chests=len(design.centre_chests) + len(design.outer_chests),
                            traps=checks["traps"], unreachable=len(checks["bad_chests"]),
                            problems=len(checks["problems"]), matches=matches)
    return results


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as temp:
        report = verify(Path(temp))
    print(json.dumps(report, indent=2))
    if any(not row["matches"] or row["traps"] or row["unreachable"] or row["problems"]
           for row in report.values()):
        raise SystemExit(1)
