#!/usr/bin/env python3
"""
Packs e2e-out/ into a small zip, stores it as a git blob and prints its id and the results as
annotations, which can be read without downloading the run's artifacts.
"""
import base64
import glob
import json
import os
import subprocess
import zipfile

from PIL import Image

suffix = f"-API{os.environ['API']}" if os.environ.get("API") else ""

with zipfile.ZipFile("report.zip", "w", zipfile.ZIP_DEFLATED) as archive:
    for path in sorted(glob.glob("e2e-out/*")):
        name = os.path.basename(path)
        if path.endswith(".png") and os.path.getsize(path) > 0:
            image = Image.open(path).convert("RGB")
            image.thumbnail((600, 600) if image.width > image.height else (400, 900))
            image.save("shot.jpg", quality=82)
            archive.write("shot.jpg", name[:-4] + ".jpg")
        else:
            archive.write(path, name)

body = {"encoding": "base64", "content": base64.b64encode(open("report.zip", "rb").read()).decode()}
with open("blob.json", "w") as f:
    json.dump(body, f)
sha = subprocess.check_output(
    ["gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/git/blobs", "--input", "blob.json", "--jq", ".sha"],
    text=True,
).strip()
print(f"::notice title=E2E-REPORT-BLOB{suffix}::{sha}")

if os.path.exists("e2e-out/results.txt"):
    text = "\n".join(line[:200] for line in open("e2e-out/results.txt").read().splitlines())[:4000]
    print(f"::notice title=E2E-RESULTS{suffix}::" + text.replace("%", "%25").replace("\n", "%0A"))
