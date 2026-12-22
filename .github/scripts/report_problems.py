#!/usr/bin/env python3
"""Turns build, lint and unit test failures into GitHub annotations so they are readable on the run page."""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET


def escape(text):
    return text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


def emit(title, lines):
    chunk, size, count = [], 0, 0
    for line in lines:
        line = line[:800]
        if size + len(line) > 3500 and chunk:
            print(f"::error title={title}::{escape(chr(10).join(chunk))}")
            chunk, size, count = [], 0, count + 1
            if count >= 3:
                return
        chunk.append(line)
        size += len(line) + 1
    if chunk:
        print(f"::error title={title}::{escape(chr(10).join(chunk))}")


def build_log_problems(path):
    if not os.path.exists(path):
        return []
    lines = open(path, errors="replace").read().splitlines()
    pattern = r"^e: |: error:|^error:|^ERROR|Execution failed|AAPT|Caused by:|Received status code|Could not (GET|HEAD|resolve)"
    picked = list(dict.fromkeys(l.strip() for l in lines if re.search(pattern, l)))
    for i, line in enumerate(lines):
        if "What went wrong" in line:
            picked += lines[i:i + 25]
    return picked


def lint_problems():
    found = []
    for path in glob.glob("app/build/reports/lint-results-*.xml"):
        for issue in ET.parse(path).getroot().findall("issue"):
            if issue.get("severity") in ("Error", "Fatal"):
                location = issue.find("location")
                where = ""
                if location is not None:
                    where = f"{os.path.relpath(location.get('file', ''))}:{location.get('line', '?')}"
                found.append(f"[{issue.get('id')}] {where} {issue.get('message')}")
    return found


def lint_warnings():
    found = []
    for path in glob.glob("app/build/reports/lint-results-*.xml"):
        for issue in ET.parse(path).getroot().findall("issue"):
            if issue.get("severity") == "Warning":
                location = issue.find("location")
                where = ""
                if location is not None:
                    where = f"{os.path.basename(location.get('file', ''))}:{location.get('line', '?')}"
                found.append(f"[{issue.get('id')}] {where} {issue.get('message')}"[:300])
    return found


def test_problems():
    found = []
    for path in glob.glob("app/build/test-results/**/*.xml", recursive=True):
        for case in ET.parse(path).getroot().iter("testcase"):
            for failure in case.findall("failure"):
                found.append(f"{case.get('classname')}.{case.get('name')}: {failure.get('message')}")
    return found


if __name__ == "__main__":
    if "--warnings" in sys.argv:
        warnings = lint_warnings()
        if warnings:
            print(f"::notice title=Lint warnings ({len(warnings)})::{escape(chr(10).join(warnings)[:3800])}")
        sys.exit(0)
    emit("Build", build_log_problems(sys.argv[1] if len(sys.argv) > 1 else "build.log"))
    emit("Lint", lint_problems())
    emit("Tests", test_problems())
