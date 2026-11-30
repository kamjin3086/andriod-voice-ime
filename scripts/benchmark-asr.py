#!/usr/bin/env python3
"""Compare exact pinned model artifacts on labelled 16-kHz mono PCM16 WAV files.

Requires sherpa-onnx==1.13.8. JSON manifest: [{"wav":"example.wav", "text":"...", "terms":["Android Studio"]}].
Optional --hotwords points to a plain UTF-8 list. No audio/metrics are sent anywhere.
"""

import argparse
import array
import json
from pathlib import Path
import re
import statistics
import sys
from time import perf_counter
import wave

import sherpa_onnx

RATE, CHUNK = 16000, 1600
HAN = re.compile(r"[\u3400-\u9fff]")
ENGLISH = re.compile(r"[a-z0-9]+", re.I | re.ASCII)
MIXED = re.compile(r"[a-z0-9]+|[\u3400-\u9fff]", re.I | re.ASCII)


def pcm(path):
    with wave.open(str(path), "rb") as source:
        if (source.getframerate(), source.getnchannels(), source.getsampwidth()) != (RATE, 1, 2):
            raise ValueError(f"expected 16 kHz mono PCM16: {path}")
        data = array.array("h", source.readframes(source.getnframes()))
    if sys.byteorder != "little":
        data.byteswap()
    if not data:
        raise ValueError(f"empty WAV: {path}")
    return [sample / 32768 for sample in data]


def offline(directory):
    recognizer = sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(directory / "model.int8.onnx"), tokens=str(directory / "tokens.txt"),
        language="auto", use_itn=True, num_threads=1,
    )

    def decode(samples):
        # Offline engine comparable at explicit stop with a single utterance; not a simulation of the IME's VAD.
        stream = recognizer.create_stream()
        stream.accept_waveform(RATE, samples)
        recognizer.decode_stream(stream)
        return stream.result.text, None
    return decode


def online(directory, hotwords, *, beam=False):
    recognizer = sherpa_onnx.OnlineRecognizer.from_transducer(
        tokens=str(directory / "tokens.txt"), encoder=str(directory / "encoder.int8.onnx"),
        decoder=str(directory / "decoder.onnx"), joiner=str(directory / "joiner.int8.onnx"),
        num_threads=1, enable_endpoint_detection=True, rule1_min_trailing_silence=6,
        rule2_min_trailing_silence=1.5, rule3_min_utterance_length=30,
        decoding_method="modified_beam_search" if beam or hotwords else "greedy_search",
        modeling_unit="bpe", bpe_vocab=str(directory / "bpe.vocab") if beam or hotwords else "",
    )

    def decode(samples):
        stream = recognizer.create_stream(hotwords or None)
        first_partial = None
        # Play identical audio in order to compare recognition. Do not truncate at the endpoint.
        for start in range(0, len(samples), CHUNK):
            stream.accept_waveform(RATE, samples[start:start + CHUNK])
            while recognizer.is_ready(stream):
                recognizer.decode_stream(stream)
            if first_partial is None and recognizer.get_result(stream).strip():
                first_partial = min(start + CHUNK, len(samples)) * 1000 // RATE
        stream.accept_waveform(RATE, [0.0] * (RATE * 8 // 10))
        stream.input_finished()
        while recognizer.is_ready(stream):
            recognizer.decode_stream(stream)
        return recognizer.get_result(stream), first_partial
    return decode


def edit_distance(expected, actual):
    previous = list(range(len(actual) + 1))
    for index, left in enumerate(expected, 1):
        row = [index]
        for col, right in enumerate(actual, 1):
            row.append(min(previous[col] + 1, row[-1] + 1, previous[col - 1] + (left != right)))
        previous = row
    return previous[-1]


def contains(tokens, term):
    expected = MIXED.findall(term.lower())
    return bool(expected) and any(tokens[i:i + len(expected)] == expected for i in range(len(tokens)))


def evaluate(decoder, cases):
    rows = []
    char_edits = char_count = word_edits = word_count = hit_count = term_count = 0
    for case in cases:
        audio = case["audio"]
        start = perf_counter()
        result, first = decoder(audio)
        wall_ms = round((perf_counter() - start) * 1000, 1)
        expected, actual = case["text"].lower(), result.lower()
        han = HAN.findall(expected)
        words = ENGLISH.findall(expected)
        hits = [term for term in case.get("terms", []) if contains(MIXED.findall(actual), term)]
        char_edits += edit_distance(han, HAN.findall(actual))
        char_count += len(han)
        word_edits += edit_distance(words, ENGLISH.findall(actual))
        word_count += len(words)
        hit_count += len(hits)
        term_count += len(case.get("terms", []))
        rows.append(dict(wav=case["wav"], text=result.strip(), hits=hits, first_partial_audio_ms=first, decode_wall_ms=wall_ms))
    partials = [row["first_partial_audio_ms"] for row in rows if row["first_partial_audio_ms"] is not None]
    return dict(
        han_edits=char_edits, han_ref_chars=char_count, english_edits=word_edits, english_ref_words=word_count,
        exact_term_hits=hit_count, exact_term_total=term_count, first_partial_count=len(partials),
        median_first_partial_audio_ms=statistics.median(partials) if partials else None,
        median_decode_wall_ms=statistics.median(row["decode_wall_ms"] for row in rows), rows=rows,
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--xasr", type=Path, required=True)
    parser.add_argument("--sensevoice", type=Path, required=True)
    parser.add_argument("--hotwords", type=Path)
    args = parser.parse_args()
    cases = json.loads(args.manifest.read_text(encoding="utf-8"))
    if not cases:
        parser.error("the manifest must contain at least one labelled case")
    for case in cases:
        case["audio"] = pcm(args.manifest.parent / case["wav"])
    runs = {"sensevoice_offline": (offline, (args.sensevoice,)), "xasr_greedy": (online, (args.xasr, ""))}
    if args.hotwords:
        phrases = [line.strip() for line in args.hotwords.read_text(encoding="utf-8").splitlines() if line.strip()]
        if not phrases or any(not re.fullmatch(r"[a-zA-Z0-9\u3400-\u9fff ]{1,64}", line) for line in phrases):
            parser.error("hotwords must be nonempty plain phrases of up to 64 characters")
        runs["xasr_beam_unbiased"] = (lambda directory: online(directory, "", beam=True), (args.xasr,))
        runs["xasr_hotwords"] = (online, (args.xasr, "/".join(phrases)))
    results = {}
    for name, (create, parameters) in runs.items():
        start = perf_counter()
        decoder = create(*parameters)
        load_ms = round((perf_counter() - start) * 1000, 1)
        results[name] = dict(load_ms=load_ms, **evaluate(decoder, cases))
        del decoder
    print(json.dumps(results, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
