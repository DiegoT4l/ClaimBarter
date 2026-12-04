#!/usr/bin/env bash
set -euo pipefail

reports_dir="${1:-target/surefire-reports}"

# Keep report parsing dependency-free so the same gate works on a clean runner.
python3 -I - "$reports_dir" <<'PY'
import glob
import os
import sys
import xml.etree.ElementTree as ET

reports_dir = sys.argv[1]
report_files = sorted(glob.glob(os.path.join(reports_dir, "TEST-*.xml")))
if not report_files:
    print("no test reports found — did the tests run?", file=sys.stderr)
    sys.exit(1)

counts = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
classes = {}
skipped_tests = []
failed_tests = []

for report_file in report_files:
    root = ET.parse(report_file).getroot()
    suites = [root] if root.tag == "testsuite" else root.findall(".//testsuite")
    for suite in suites:
        name = suite.get("name", "unknown")
        suite_counts = {
            key: int(suite.get(key, "0"))
            for key in counts
        }
        for key, value in suite_counts.items():
            counts[key] += value
            classes.setdefault(name, {field: 0 for field in counts})[key] += value

        for testcase in suite.findall("testcase"):
            test_name = f"{testcase.get('classname', name)}.{testcase.get('name', 'unknown')}"
            if testcase.find("skipped") is not None:
                skipped_tests.append(test_name)
            if testcase.find("failure") is not None or testcase.find("error") is not None:
                failed_tests.append(test_name)

print("Test report summary")
print(f"Classes: {len(classes)}")
for key in ("tests", "failures", "errors", "skipped"):
    print(f"{key.capitalize()}: {counts[key]}")
if skipped_tests:
    print("Skipped tests:")
    for test in sorted(skipped_tests):
        print(f"  - {test}")
if failed_tests:
    print("Failed or errored tests:")
    for test in sorted(failed_tests):
        print(f"  - {test}")

summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
if summary_path:
    with open(summary_path, "a", encoding="utf-8") as summary:
        summary.write("## Unit test report\n\n")
        summary.write("| Class | Tests | Failures | Errors | Skipped |\n")
        summary.write("| --- | ---: | ---: | ---: | ---: |\n")
        for name in sorted(classes):
            values = classes[name]
            summary.write(
                f"| `{name}` | {values['tests']} | {values['failures']} | "
                f"{values['errors']} | {values['skipped']} |\n"
            )
        summary.write(
            f"| **Total** | **{counts['tests']}** | **{counts['failures']}** | "
            f"**{counts['errors']}** | **{counts['skipped']}** |\n\n"
        )
        if skipped_tests:
            summary.write("### Skipped tests\n\n")
            summary.writelines(f"- `{test}`\n" for test in sorted(skipped_tests))
            summary.write("\n")
        if failed_tests:
            summary.write("### Failed or errored tests\n\n")
            summary.writelines(f"- `{test}`\n" for test in sorted(failed_tests))
            summary.write("\n")

if counts["tests"] == 0:
    print("total test count is 0", file=sys.stderr)
    sys.exit(1)
# MockBukkit reports unimplemented APIs as skipped, so a skip silently proves nothing.
if counts["skipped"] > 0:
    print(
        "Skipped tests are not allowed: MockBukkit reports unimplemented APIs as "
        "skipped; see CLAUDE.md 'Tests'.",
        file=sys.stderr,
    )
    sys.exit(1)
if counts["failures"] > 0 or counts["errors"] > 0:
    print("test reports contain failures or errors", file=sys.stderr)
    sys.exit(1)
PY
