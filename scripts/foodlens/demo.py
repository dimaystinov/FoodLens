"""Pack the fixed FoodSeg103 holdout frames with reference classes only. No predictions."""
from pathlib import Path
import ast, shutil, sys

base = Path(__file__).resolve().parents[2]
src = base / ".local/verification/out/holdout/Images/img_dir/test"
dest = base / "example/android/app/src/main/assets/demo"
rows = []
for line in (base / "verification/holdout.txt").read_text().splitlines():
    if ".jpg " not in line:
        continue
    name, rest = line.split(" ", 1)
    labels = ast.literal_eval(rest.split(" ->")[0])
    assert len(labels) and all(1 <= i <= 102 for i in labels)
    rows.append(" ".join([name, *map(str, labels)]))
assert len(rows) == 24 and len({row.split()[0] for row in rows}) == 24
if not src.exists() and not (dest / "index.txt").exists():
    sys.exit("Run verification/get_samples.py holdout from .local/verification first")
dest.mkdir(exist_ok=True)
for row in rows:
    name = row.split()[0]
    if (src / name).is_file():
        shutil.copyfile(src / name, dest / name)
    assert (dest / name).is_file()
(dest / "index.txt").write_text("\n".join(sorted(rows)) + "\n")
