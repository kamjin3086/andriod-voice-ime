#!/usr/bin/env python3
"""Export sherpa-onnx ssentencepiece's token-score text from the upstream model."""

from pathlib import Path
import sys

try:
    import sentencepiece as spm
except ImportError:
    raise SystemExit("Install sentencepiece==0.2.1 in a build venv and set PYTHON to its interpreter.") from None

model = spm.SentencePieceProcessor(model_file=sys.argv[1])
with Path(sys.argv[2]).open("w", encoding="utf-8", newline="\n") as out:
    for i in range(model.get_piece_size()):
        out.write(f"{model.id_to_piece(i)}\t{model.get_score(i):.9g}\n")
