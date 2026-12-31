#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.0 deterministic editor test: SUPERSEDED boi v7.1.

Kien truc ambiguous-buffer/timeout cua v7.0 la nguyen nhan
cook go nhanh ra coook va Enter hoi chu (user bao v7.0), da
bi go bo o v7.1: FIFO khong giu phim, rewrite duoi khac nhau,
replaceText API34, khong fallback false. Harness v7.0 ma hoa
hanh vi ambiguous cu nen khong con la oracle; chay bo v7.1
thay the. File harness v7.0 giu lai lam lich su, khong chay.
"""
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
proc = subprocess.run(
    [sys.executable,
     str(ROOT / "tests/deterministic_editor_v71_test.py")],
)
sys.exit(proc.returncode)
