"""Download the pinned individual samples into a new, empty training directory."""

import hashlib
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.request import urlopen


def download(row):
    name, url, sha = row.split("\t")
    target = Path(name)
    if (
        target.is_absolute()
        or ".." in target.parts
        or not url.startswith("https://raw.githubusercontent.com/")
    ):
        raise ValueError(name)
    if target.exists():
        data = target.read_bytes()
    else:
        with urlopen(url, timeout=90) as response:
            data = response.read()
    if hashlib.sha256(data).hexdigest() != sha:
        raise ValueError("SHA-256 mismatch: " + name)
    if not target.exists():
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)


if __name__ == "__main__":
    rows = Path(__file__).with_name("sources.tsv").read_text().splitlines()
    with ThreadPoolExecutor(max_workers=4) as pool:
        list(pool.map(download, rows))
    print("Verified", len(rows), "files")
