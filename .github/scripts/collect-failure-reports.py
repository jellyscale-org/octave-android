#!/usr/bin/env python3
"""Gathers a failed job's test and lint reports into failure-reports/ for upload, with a short summary beside them.

Usage: collect-failure-reports.py SCENARIO REPRODUCTION

What a test printed is dropped, because that is the free text nobody wrote the report for. What is left is scrubbed of
anything shaped like a credential or a link's query. A file that is not text is left out. Any error stops the script,
and the workflow then uploads nothing.
"""
import os
import re
import shutil
import sys
from pathlib import Path

OUTPUT = Path("failure-reports")
REPORTS = [
    "**/build/test-results/**/*.xml",
    "**/build/reports/tests/**/*",
    "**/build/reports/lint-results-*",
]
TEXT_SUFFIXES = {".xml", ".html", ".txt", ".css", ".js", ".json", ".sarif"}
REMOVED = "[removed]"

# Standard output and error: a JUnit XML element, and the section of Gradle's HTML class page.
PRINTED_OUTPUT = [
    (re.compile(r"<system-(out|err)>.*?</system-\1>", re.DOTALL), rf"<system-\1>{REMOVED}</system-\1>"),
    (
        re.compile(r'(<h2>Standard (?:output|error)</h2>\s*<span class="code">\s*<pre>).*?(</pre>)', re.DOTALL),
        rf"\1{REMOVED}\2",
    ),
]

CREDENTIALS = [
    # A header's value, to the end of its line or its quotation.
    (re.compile(r'(?i)\b(authorization|cookie|set-cookie|proxy-authorization)\b(\s*[:=]\s*)[^\r\n"<]*'), rf"\1\2{REMOVED}"),
    (re.compile(r"(?i)\b(bearer|basic)\s+[A-Za-z0-9._~+/=-]+"), rf"\1 {REMOVED}"),
    (re.compile(r"\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*"), REMOVED),
    # A link's user info and query: a media link and a token in an address are secret.
    (re.compile(r"(?i)(\bhttps?://)[^/\s:@\"'<>]+(?::[^/\s@\"'<>]*)?@"), rf"\1{REMOVED}@"),
    (re.compile(r"(?i)(\bhttps?://[^\s\"'<>?#]*)\?[^\s\"'<>#]*"), rf"\1?{REMOVED}"),
]


def scrubbed(text):
    for pattern, replacement in PRINTED_OUTPUT + CREDENTIALS:
        text = pattern.sub(replacement, text)
    return text


def report_files():
    found = {path for pattern in REPORTS for path in Path(".").glob(pattern) if path.is_file()}
    return sorted(found)


def collect(files):
    left_out = []
    for source in files:
        target = OUTPUT / source
        if source.suffix not in TEXT_SUFFIXES:
            left_out.append(source)
            continue
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(scrubbed(source.read_text(encoding="utf-8", errors="replace")), encoding="utf-8")
    return left_out


def contract_revision():
    return re.search(r'"commit":\s*"([0-9a-f]+)"', Path("spec/contract/source.json").read_text())[1]


def summary(scenario, reproduction, collected, left_out):
    env = os.environ
    run = f"{env['GITHUB_SERVER_URL']}/{env['GITHUB_REPOSITORY']}/actions/runs/{env['GITHUB_RUN_ID']}"
    lines = [
        f"# Failed: {scenario}",
        "",
        f"- Run: {run} (attempt {env['GITHUB_RUN_ATTEMPT']})",
        f"- Commit tested: {env['HEAD_SHA']}",
        f"- Base commit: {env.get('BASE_SHA') or 'none (not a pull request)'}",
        f"- Merged commit the runner built: {env['GITHUB_SHA']}",
        f"- Pinned contract: {contract_revision()}",
        f"- Reproduce locally: `{reproduction}`",
        f"- Reports collected: {collected}; left out because they are not text: {len(left_out)}",
        "",
        "Printed output is removed from every report, and anything shaped like a credential or a link's query is replaced.",
    ]
    return "\n".join(lines) + "\n"


def main():
    scenario, reproduction = sys.argv[1:3]
    shutil.rmtree(OUTPUT, ignore_errors=True)
    OUTPUT.mkdir()
    files = report_files()
    left_out = collect(files)
    (OUTPUT / "SUMMARY.md").write_text(summary(scenario, reproduction, len(files) - len(left_out), left_out))
    print(f"Collected {len(files) - len(left_out)} reports into {OUTPUT}/")


try:
    main()
except BaseException:
    shutil.rmtree(OUTPUT, ignore_errors=True)
    raise
