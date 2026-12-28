# -*- coding: utf-8 -*-
"""STALE/SUPERSEDED (v6.2 suite cleanup): geometry v2.9
(tab 44dp, chip 40dp, emoji 8 cot, panel khop ban phim)
da bi thay the boi redesign v4.8/v6.0 (tab/chip 48dp,
emoji 7 cot, panel cao hon ban phim mot hang phim).
Khong giu ky vong so do cu o day nua de regression that
khong bi chon; test geometry hien hanh la
tests/panel_v48_test.py. File nay chi con la wrapper chay
test do va truyen nguyen exit code.
Chay: python3 tests/panel_geometry_v29_test.py
"""
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
proc = subprocess.run(
    [sys.executable, str(ROOT / "tests/panel_v48_test.py")])
print("panel_geometry_v29: SUPERSEDED -> panel_v48, "
      f"exit={proc.returncode}")
sys.exit(proc.returncode)
