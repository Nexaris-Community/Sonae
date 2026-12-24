"""
試聴ページ（listen.html）を組み立てる。

    python tools/alert-sounds/build_page.py <出力先>

<出力先>/index.html と <出力先>/sounds/*.mp3 ができる。静的ファイルとしてどこにでも置ける
（ローカルなら `python -m http.server` で開く）。
"""

import json
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent


def main():
    out = Path(sys.argv[1] if len(sys.argv) > 1 else "build/alert-sounds-page")
    sounds = out / "sounds"
    sounds.mkdir(parents=True, exist_ok=True)
    subprocess.run([sys.executable, HERE / "generate.py", sounds, "--mp3"], check=True)
    subprocess.run([sys.executable, HERE / "analyze.py", sounds], check=True, stdout=subprocess.DEVNULL)
    manifest = json.loads((sounds / "manifest.json").read_text())
    metrics = {r["id"]: r for r in json.loads((sounds / "metrics.json").read_text())}
    keys = ["id", "kind", "variant", "category", "urgency", "title", "summary", "rationale", "vibration_ms", "voice_script", "grade"]
    data = [{k: c[k] for k in keys} | {"m": metrics[c["id"]]} for c in manifest]
    html = (HERE / "listen.html").read_text()
    html = html.replace("__DATA__", json.dumps(data, ensure_ascii=False).replace("</", "<\\/"))
    (out / "index.html").write_text(html)
    for f in sounds.glob("*.wav"):
        f.unlink()
    for f in sounds.glob("DEMO_*.json"):
        f.unlink()
    print(f"{out / 'index.html'} を作成しました")


if __name__ == "__main__":
    main()
