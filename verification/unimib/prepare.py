"""Install the fixed research subset. Never include a temporary signed URL in the tree."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import urllib.request
import zipfile
import zlib

here = Path(__file__).resolve().parent
assets = here.parents[1] / "example/android/app/src/main/assets/unimib"
url = "https://www.kaggle.com/api/v1/datasets/download/tommyngx/unimib2016"


def fetch(name, offsets):
    start, size, method = offsets[name]
    req = urllib.request.Request(url, headers={"Range": f"bytes={start}-{start+size+256}"})
    with urllib.request.urlopen(req, timeout=90) as response:
        if response.status != 206:
            raise OSError("Mirror does not support ranges. Set UNIMIB_ZIP to the local original ZIP.")
        chunk = response.read(size + 257)
    if chunk[:4] != b"PK\x03\x04" or method not in (0, 8):
        raise ValueError("Archive changed. Use UNIMIB_ZIP.")
    pos = 30 + sum(struct.unpack_from("<HH", chunk, 26))
    data = chunk[pos:pos + size]
    return zlib.decompress(data, -15) if method == 8 else data


def prepare():
    assets.mkdir(parents=True, exist_ok=True)
    for name in ("copyrightnoticeUNIMIB2016.pdf", "plates.json"):
        shutil.copyfile(here / name, assets / name)
    offsets = json.loads((here / "ranges.json").read_text())
    for item in json.loads((here / "plates.json").read_text()):
        name = item["file"]
        dest = assets / name
        if dest.exists() and hashlib.sha256(dest.read_bytes()).hexdigest() == item["sha256"]:
            continue
        if os.getenv("UNIMIB_ZIP"):
            with zipfile.ZipFile(os.environ["UNIMIB_ZIP"]) as z:
                data = z.read(next(f for f in z.namelist() if Path(f).name.replace("(0)", "") == name))
        else:
            data = fetch(name, offsets)
        if hashlib.sha256(data).hexdigest() != item["sha256"]:
            raise ValueError("Unexpected image data for " + name)
        dest.write_bytes(data)


if __name__ == "__main__":
    prepare()
