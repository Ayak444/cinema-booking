"""Bundle the project and evidence, with no database, IDE settings or video."""
import argparse
import re
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("group", nargs="?", help="Group ID. Omit for a draft.")
args = parser.parse_args()
report = (root / "docs/測試與成果報告.md").read_text(encoding="utf-8")
if args.group:
    if not re.fullmatch(r"[\w-]+", args.group):
        parser.error("組別 ID 請使用文字、數字、連字號或底線。")
    if "〔待填" in report or "〔待確認" in report:
        parser.error("請先填完書面報告中的組員資料、心得、使用比例和影片資訊。")
    if not any("報告影片連結" in line and "https://" in line for line in report.splitlines()):
        parser.error("請在「報告影片連結」一行填入雲端觀看網址。")
    name = f"{args.group}-FPJ.zip"
else:
    name = "cinema-booking-FPJ-draft.zip"

patterns = [
    "README.md", "pom.xml", "src/**/*.java", "src/main/resources/web/*.*",
    "src/main/resources/web/images/*.*", "docs/*.md", "docs/metrics*.csv",
    "docs/screenshots/web-*.jpg", "docs/mutation-results.txt",
    "tools/*.py", "tools/metrics/*.java", "tools/metrics/README.md",
    "target/site/jacoco/**/*", "target/reports/**/*", "target/pmd.xml",
    "target/surefire-reports/*.txt", "target/surefire-reports/TEST-*.xml",
    "target/cinema-booking-1.0.0.jar",
]
files = {file.relative_to(root) for pattern in patterns for file in root.glob(pattern)
         if file.is_file() and not file.is_symlink() and not file.name.startswith(".")
         and file.suffix.lower() not in {".db", ".mp4", ".mov", ".webm", ".mkv", ".pptx"}}
for required in ("target/site/jacoco/index.html", "target/reports/pmd.html",
                 "target/cinema-booking-1.0.0.jar", "docs/metrics-web.csv"):
    if Path(required) not in files:
        parser.error(f"缺少 {required}，請先執行 mvn verify 並確認度量結果。")
output = root / "target" / name
with ZipFile(output, "w", compression=ZIP_DEFLATED) as archive:
    for path in sorted(files):
        if path.name.startswith("TEST-") and path.suffix == ".xml":
            suite = ET.parse(root / path).getroot()
            # Suppress local paths and system properties while retaining test cases.
            for properties in suite.findall("properties"):
                suite.remove(properties)
            archive.writestr(path.as_posix(), ET.tostring(suite, encoding="utf-8", xml_declaration=True))
        else:
            archive.write(root / path, path.as_posix())
with ZipFile(output) as archive:
    if archive.testzip():
        raise RuntimeError("ZIP 驗證失敗")
print(output)
