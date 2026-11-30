#!/usr/bin/env python3
"""Generate a tiny reproducible *synthetic* code-switching smoke corpus (eSpeak NG, ffmpeg)."""

import array
import json
from pathlib import Path
import subprocess
import sys
import wave

CASES = [
    [("cmn", "请用"), ("en-us", "Android Studio"), ("cmn", "打开这个工程")],
    [("cmn", "我想在"), ("en-us", "GitHub"), ("cmn", "上提交代码")],
    [("cmn", "把日志写进"), ("en-us", "SQLite"), ("cmn", "数据库")],
    [("cmn", "用"), ("en-us", "Kotlin"), ("cmn", "实现离线语音输入法")],
    [("cmn", "这个服务运行在"), ("en-us", "Kubernetes"), ("cmn", "集群里")],
    [("cmn", "请测试鸿蒙系统上的语音识别")],
]


def generate(directory):
    directory.mkdir(parents=True, exist_ok=True)
    fixtures, hotwords = [], []
    for index, phrases in enumerate(CASES):
        samples = array.array("h", [0] * 1600)  # 100 ms of leading silence
        for voice, text in phrases:
            source = subprocess.check_output(["espeak-ng", "--stdout", "-v", voice, "-s", "160", text])
            pcm = subprocess.check_output(
                ["ffmpeg", "-v", "error", "-i", "pipe:0", "-ar", "16000", "-ac", "1", "-f", "s16le", "pipe:1"],
                input=source,
            )
            part = array.array("h", pcm)
            if sys.byteorder != "little":
                part.byteswap()
            while part and abs(part[-1]) < 32:
                part.pop()
            samples.extend(part)
            samples.extend([0] * 800)
        if sys.byteorder != "little":
            samples.byteswap()
        name = f"case-{index}.wav"
        with wave.open(str(directory / name), "wb") as output:
            output.setparams((1, 2, 16000, 0, "NONE", "not compressed"))
            output.writeframes(samples.tobytes())
        terms = [term for voice, term in phrases if voice == "en-us"] or ["鸿蒙系统"]
        hotwords.extend(terms)
        fixtures.append(dict(wav=name, text=" ".join(text for _, text in phrases), terms=terms))
    (directory / "cases.json").write_text(json.dumps(fixtures, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    (directory / "hotwords.txt").write_text("\n".join(hotwords) + "\n", encoding="utf-8")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: generate-asr-smoke-corpus.py OUTPUT_DIRECTORY")
    generate(Path(sys.argv[1]))
