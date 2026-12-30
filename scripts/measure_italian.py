"""Measures the words a catalog model gets wrong in Italian: italianErrorPercent in bundled_manifest.json.

Reads 80 sentences of the FLEURS test set, joined in chunks of about 28 s as the app does.

    pip install sherpa-onnx==2.0.3 numpy soundfile jiwer num2words
    curl -L https://storage.googleapis.com/xtreme_translations/FLEURS102/it_it.tar.gz | tar -xz --wildcards '*test*'
    python scripts/measure_italian.py whisper-base it_it

Use the sherpa-onnx version of gradle/libs.versions.toml. The model is downloaded to the current folder.
"""
import hashlib
import json
import random
import re
import sys
import urllib.request
from pathlib import Path

import jiwer
import numpy as np
import sherpa_onnx
import soundfile
from num2words import num2words

SAMPLE_RATE = 16000
MAX_CHUNK = 28 * SAMPLE_RATE
GAP = np.zeros(SAMPLE_RATE // 5, dtype="float32")
MANIFEST = Path(__file__).parent.parent / "app/src/main/assets/bundled_manifest.json"


def download(model):
    folder = Path("models") / model["id"]
    folder.mkdir(parents=True, exist_ok=True)
    paths = {}
    for file in model["files"]:
        path = paths[file["role"]] = folder / file["name"]
        if not path.exists():
            url = f"https://huggingface.co/{model['repository']}/resolve/{model['revision']}/{file['name']}"
            urllib.request.urlretrieve(url, path)
        with open(path, "rb") as content:
            if hashlib.file_digest(content, "sha256").hexdigest() != file["sha256"]:
                sys.exit(f"Wrong content: {path}")
    return {role: str(path) for role, path in paths.items()}


def recognizer(model, files):
    if model["type"] == "whisper":
        return sherpa_onnx.OfflineRecognizer.from_whisper(
            encoder=files["encoder"], decoder=files["decoder"], tokens=files["tokens"], language="it", num_threads=4)
    return sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=files["encoder"], decoder=files["decoder"], joiner=files["joiner"], tokens=files["tokens"],
        model_type="nemo_transducer", num_threads=4)


def chunks(fleurs):
    """(audio, text) pairs. The seed and the order of the sentences must not change: results would not compare."""
    sentences = {}
    for line in (fleurs / "test.tsv").read_text(encoding="utf8").splitlines():
        number, name, text = line.split("\t")[:3]
        sentences.setdefault(number, (name, text))
    numbers = sorted(sentences)
    random.Random(7).shuffle(numbers)
    result, audio, texts, length = [], [], [], 0
    for number in numbers[:80]:
        name, text = sentences[number]
        clip, _ = soundfile.read(fleurs / "audio/test" / name, dtype="float32")
        if audio and length + len(clip) > MAX_CHUNK:
            result.append((np.concatenate(audio), " ".join(texts)))
            audio, texts, length = [], [], 0
        if audio:
            audio.append(GAP)
            length += len(GAP)
        audio.append(clip)
        texts.append(text)
        length += len(clip)
    return result + [(np.concatenate(audio), " ".join(texts))]


def normalize(text):
    """Lower case, no punctuation, numbers in words: models write them in different ways."""
    text = re.sub(r"(?<=\d)[.](?=\d{3})", "", text.lower().replace("’", "'"))
    text = re.sub(r"\d+", lambda number: f" {num2words(int(number[0]), lang='it')} ", text)
    return " ".join(re.sub(r"[^\w\s]", " ", text).split())


def main(model_id, fleurs):
    model = next(m for m in json.loads(MANIFEST.read_text(encoding="utf8")) if m["id"] == model_id)
    engine = recognizer(model, download(model))
    expected, heard = [], []
    for audio, text in chunks(Path(fleurs)):
        stream = engine.create_stream()
        stream.accept_waveform(SAMPLE_RATE, audio)
        engine.decode_stream(stream)
        expected.append(normalize(text))
        heard.append(normalize(stream.result.text))
    print(f"{model_id}: {100 * jiwer.wer(expected, heard):.1f}")


if __name__ == "__main__":
    main(*sys.argv[1:])
