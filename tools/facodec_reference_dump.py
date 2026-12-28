#!/usr/bin/env python3
"""Create deterministic Python reference tensors for the pinned FACodec V2 Q8 graphs.

This tool uses synthetic signals only. It does not record, upload, or download audio.
Requires: numpy and onnxruntime. Run with the four pinned Q8 ONNX files in one directory.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
import onnxruntime as ort

SAMPLE_RATE = 16000
HOP = 200
N_FFT = 1024
WIN = 800
N_MELS = 80
LOG_FLOOR = 1.0e-5
MODEL_FILES = {
    "encoder": "facodec_encoder_q8.onnx",
    "timbre": "facodec_timbre_q8.onnx",
    "quantizer": "facodec_quantize_q8.onnx",
    "decoder": "facodec_decoder_q8.onnx",
}
ADAPTER_REVISION = "4c34ef6d84de50037f84e74ebf0709b87eb66186"
MODEL_REVISION = "14d48bc77685c763692015f4518007d30eb4bcb1"
PINNED_ASSETS = {
    "encoder": (4979562, "db6c42b9d5e0ad10353ba5a193d7794ba6dfe039c958571ede56c1eb2777a658"),
    "timbre": (12659511, "7102d36a9621de25a52a46c9b3ec1e7c731429d7140d7de22de8e57d0dcef73f"),
    "quantizer": (13061686, "0db5c5243d08285f4609e623df202936a4bfab04bf1b338ba275b6e49132f8b2"),
    "decoder": (38604746, "75316291882b9d14653ffc6da4c3f85ad724fe8a71f40f8096b039cdd09bda69"),
}


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def synthetic_audio(seconds: float, seed: int, phase: float) -> np.ndarray:
    count = int(round(seconds * SAMPLE_RATE))
    time = np.arange(count, dtype=np.float64) / SAMPLE_RATE
    rng = np.random.default_rng(seed)
    signal = (
        0.18 * np.sin(2.0 * np.pi * 173.0 * time + phase)
        + 0.09 * np.sin(2.0 * np.pi * 431.0 * time + phase * 0.5)
        + 0.025 * np.sin(2.0 * np.pi * 997.0 * time)
        + 0.002 * rng.standard_normal(count)
    )
    return signal.astype(np.float32)


def mel_filterbank() -> np.ndarray:
    def hz_to_mel(value: np.ndarray | float) -> np.ndarray:
        return 2595.0 * np.log10(1.0 + np.asarray(value) / 700.0)

    def mel_to_hz(value: np.ndarray) -> np.ndarray:
        return 700.0 * (10.0 ** (value / 2595.0) - 1.0)

    mel_points = np.linspace(hz_to_mel(0.0), hz_to_mel(8000.0), N_MELS + 2)
    hz_points = mel_to_hz(mel_points)
    bin_points = np.floor((N_FFT + 1) * hz_points / SAMPLE_RATE).astype(int)
    bank = np.zeros((N_MELS, N_FFT // 2 + 1), dtype=np.float32)
    for band in range(1, N_MELS + 1):
        left, center, right = bin_points[band - 1 : band + 2]
        if center != left:
            for index in range(left, center):
                bank[band - 1, index] = (index - left) / (center - left)
        if right != center:
            for index in range(center, right):
                bank[band - 1, index] = (right - index) / (right - center)
    enorm = 2.0 / (hz_points[2 : N_MELS + 2] - hz_points[:N_MELS])
    bank *= enorm[:, np.newaxis]
    return bank


def prosody_mel(audio: np.ndarray) -> np.ndarray:
    pad = (N_FFT - HOP) // 2
    padded = np.pad(audio, (pad, pad), mode="reflect")
    window = np.hanning(WIN).astype(np.float32)
    frames = 1 + (len(padded) - WIN) // HOP
    spectrum = np.zeros((N_FFT // 2 + 1, frames), dtype=np.float32)
    for frame_index in range(frames):
        frame = padded[frame_index * HOP : frame_index * HOP + WIN]
        spectrum[:, frame_index] = np.abs(
            np.fft.rfft(frame * window, n=N_FFT)
        ).astype(np.float32)
    mel = mel_filterbank() @ spectrum
    mel = np.log(np.clip(mel, a_min=LOG_FLOOR, a_max=None))
    return mel[np.newaxis, :20, :].astype(np.float32)


def make_session(model_dir: Path, role: str) -> ort.InferenceSession:
    path = model_dir / MODEL_FILES[role]
    if not path.is_file():
        raise FileNotFoundError(f"Missing {role} graph: {path}")
    expected_bytes, expected_hash = PINNED_ASSETS[role]
    if path.stat().st_size != expected_bytes or sha256(path) != expected_hash:
        raise ValueError(f"{role} graph does not match the pinned model revision and SHA-256.")
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    options.inter_op_num_threads = 1
    return ort.InferenceSession(str(path), sess_options=options, providers=["CPUExecutionProvider"])


def run_reference(model_dir: Path, output: Path) -> None:
    source = synthetic_audio(1.0, 1701, 0.2)
    reference = synthetic_audio(1.2, 2903, 1.1)
    encoder = make_session(model_dir, "encoder")
    timbre = make_session(model_dir, "timbre")
    quantizer = make_session(model_dir, "quantizer")
    decoder = make_session(model_dir, "decoder")

    source_features = encoder.run(None, {"wav": source[np.newaxis, np.newaxis, :]})[0]
    reference_features = encoder.run(None, {"wav": reference[np.newaxis, np.newaxis, :]})[0]
    mel = prosody_mel(source)
    target_frames = int(source_features.shape[2])
    if mel.shape[2] > target_frames:
        aligned_mel = mel[:, :, :target_frames]
    elif mel.shape[2] < target_frames:
        aligned_mel = np.pad(
            mel,
            ((0, 0), (0, 0), (0, target_frames - mel.shape[2])),
            mode="constant",
            constant_values=np.log(LOG_FLOOR),
        )
    else:
        aligned_mel = mel

    vq_ids = quantizer.run(
        None, {"enc_feats": source_features, "mel_20": aligned_mel}
    )[0]
    speaker_embedding = timbre.run(None, {"enc_feats": reference_features})[0]
    waveform = decoder.run(
        None, {"vq_ids": vq_ids, "spk_embs": speaker_embedding}
    )[0]

    tensors = {
        "source_waveform_16k": source,
        "reference_waveform_16k": reference,
        "source_mel_20": mel,
        "source_mel_aligned": aligned_mel,
        "source_encoder_features": source_features,
        "reference_encoder_features": reference_features,
        "source_vq_ids": vq_ids,
        "reference_speaker_embedding": speaker_embedding,
        "decoder_waveform": waveform,
    }
    output.mkdir(parents=True, exist_ok=True)
    tensor_path = output / "facodec_reference_tensors.npz"
    np.savez_compressed(tensor_path, **tensors)

    model_metadata = {}
    for role, filename in MODEL_FILES.items():
        path = model_dir / filename
        model_metadata[role] = {
            "filename": filename,
            "bytes": path.stat().st_size,
            "sha256": sha256(path),
        }
    metadata = {
        "format": "vexora-facodec-reference-v1",
        "synthetic_only": True,
        "sample_rate": SAMPLE_RATE,
        "adapter_revision": ADAPTER_REVISION,
        "model_revision": MODEL_REVISION,
        "onnxruntime_version": ort.__version__,
        "numpy_version": np.__version__,
        "providers": ["CPUExecutionProvider"],
        "models": model_metadata,
        "tensors": {
            name: {"shape": list(value.shape), "dtype": str(value.dtype)}
            for name, value in tensors.items()
        },
        "vq_ids_exact_comparison_required": True,
        "note": "Reference tensors are deterministic synthetic diagnostics, not speech-quality or Urdu benchmarks.",
    }
    (output / "facodec_reference_metadata.json").write_text(
        json.dumps(metadata, indent=2, sort_keys=True) + "\n", encoding="utf-8"
    )
    print(f"Wrote {tensor_path}")
    print(f"Wrote {output / 'facodec_reference_metadata.json'}")
    for name, value in tensors.items():
        print(f"{name}: shape={value.shape}, dtype={value.dtype}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model-dir", type=Path, required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()
    run_reference(args.model_dir, args.output_dir)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
