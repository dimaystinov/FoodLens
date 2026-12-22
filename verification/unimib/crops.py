"""Run verification/run.sh first. Requires Pillow and a JDK. No crops saved to disk."""
import json
from pathlib import Path
import struct
import subprocess
from PIL import Image, ImageOps

here = Path(__file__).resolve().parent
cwd = here.parents[1] / ".local/verification"
data = json.loads((here / "plates.json").read_text())
frames = []
labels = []
for item in data:
    with Image.open(cwd / "assets/unimib" / item["file"]) as raw:
        image = ImageOps.exif_transpose(raw).convert("RGB")
    n = max(image.size)
    k = n / 360
    square = ImageOps.pad(image, (n, n), color=(114, 114, 114))
    circles = [(p["x"]/360, p["y"]/360, p["r"]/360) for p in item["plates"]]
    frames.append((square.resize((512, 512), Image.Resampling.BILINEAR), circles))
    for p in item["plates"]:
        x, y, d = p["x"]*k, p["y"]*k, p["r"]*k/.9
        # Context padding, including when a rim touches the edge of the source.
        patch = Image.new("RGB", (round(2*d), round(2*d)), (114, 114, 114))
        patch.paste(square, (round(d-x), round(d-y)))
        frames.append((patch.resize((512, 512), Image.Resampling.BILINEAR), [(.5,.5,.45)]))
        labels.append(set(p["classes"])-{0})
payload = bytearray(struct.pack(">i", len(frames)))
for img, circles in frames:
    payload.extend(img.tobytes())
    payload.extend(struct.pack(">i",len(circles)))
    for c in circles:
        payload.extend(struct.pack(">fff", *c))
out = subprocess.check_output(["java","-cp","classes:ort.jar","studio.foodlens.CropCheck"],cwd=cwd,input=payload)
values = iter(json.loads(s) for s in out.splitlines())
result = []
for item in data:
    group = {"file":item["file"]}
    for key in ("whole","crop"):
        group[key] = [next(values) for p in item["plates"]]
    result.append(group)
for key in ("whole","crop"):
    pred = [set(ids) for t in result for ids in t[key]]
    print(key,"hits",sum(len(p&t) for p,t in zip(pred,labels)), "extra",sum(len(p-t) for p,t in zip(pred,labels)))
(here/"cpu.json").write_text("[\n"+",\n".join(json.dumps(t) for t in result)+"\n]\n")
