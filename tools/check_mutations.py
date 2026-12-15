"""Demonstrate three boundary mistakes in temporary copies. Requires Python 3.9+, Maven and JDK 17."""
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CASES = [
    ("control", None, None, None, None),
    ("M1", "Pricing", ".isBefore(EARLY_CUTOFF)", ".isBefore(EARLY_CUTOFF.plusNanos(1))",
     "appliesPriceDecisionTable"),
    ("M2", "BookingService", "choices.size() > MAX_SEATS", "choices.size() >= MAX_SEATS",
     "acceptsValidSeatCount"),
    ("M3", "BookingService", "!clock.instant().isAfter(", "clock.instant().isBefore(",
     "cancelAtOrBeforeDeadlineReleasesAllSeatsAndRetainsReceipt"),
]


def trial(case, source, before, after, expected):
    with tempfile.TemporaryDirectory(prefix="cinema-") as folder:
        project = Path(folder)
        shutil.copy(ROOT / "pom.xml", project)
        shutil.copytree(ROOT / "src", project / "src")
        if source:
            path = project / "src/main/java/tw/cinema/service" / (source + ".java")
            text = path.read_text(encoding="utf-8")
            if text.count(before) != 1:
                raise RuntimeError(f"{case}: source changed, check the replacement")
            path.write_text(text.replace(before, after), encoding="utf-8")
        result = subprocess.run(["mvn", "-o", "-Daether.syncContext.named.factory=noop",
                                 "-Dtest=BookingServiceTest", "test"], cwd=project,
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        report = project / "target/surefire-reports/TEST-tw.cinema.service.BookingServiceTest.xml"
        if not report.exists():
            raise RuntimeError(result.stdout[-2000:])
        suite = ET.parse(report).getroot()
        failed = [test for test in suite.findall("testcase")
                  if test.find("failure") is not None or test.find("error") is not None]
        print(f"{case}: {suite.get('tests')} tests, {len(failed)} failed, {suite.get('skipped')} skipped")
        for test in failed:
            node = test.find("failure") if test.find("failure") is not None else test.find("error")
            print("  ", test.get("name"), node.get("type"), node.get("message"))
        if suite.get("skipped") != "0" or not int(suite.get("tests")):
            raise RuntimeError("Incomplete test run")
        if expected is None:
            if failed or result.returncode:
                raise RuntimeError("Original code must pass first")
        elif not result.returncode or not any(t.get("name").startswith(expected + "(") for t in failed):
            raise RuntimeError(f"{case}: expected regression was not detected by {expected}")


if __name__ == "__main__":
    for args in CASES:
        trial(*args)
