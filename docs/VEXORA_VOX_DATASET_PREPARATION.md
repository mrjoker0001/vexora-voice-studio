# VEXORA VOX dataset preparation

This folder contains preparation tools for a future, consent-based Pakistani Urdu target-voice model. No speaker recordings or trained weights are included.

## Important compute-policy gate

Do **not** use Google Colab managed runtimes for voice-cloning/deepfake training: Google's current FAQ explicitly lists creating deepfakes among prohibited activities on managed runtimes. Its free GPU availability is also not guaranteed. Use only a compute environment whose current terms explicitly permit the intended consent-based voice-conversion research. Never enable paid compute or automatic billing. If no suitable free environment is available, pause training rather than bypassing provider restrictions or incurring charges.

References:
- Google Colab FAQ: https://research.google.com/colaboratory/faq.html
- RVC CLI training workflow: https://github.com/RVC-Project/Retrieval-based-Voice-Conversion-WebUI/blob/main/docs/en/cli.md
- RVC training tips: https://github.com/RVC-Project/Retrieval-based-Voice-Conversion-WebUI/blob/main/docs/en/training_tips_en.md

## Audio audit

Run the standard-library-only WAV audit before any training:

```bash
python tools/vox_dataset_audit.py /path/to/consented_wav_folder --csv audit.csv
```

It checks WAV readability, sample rate, mono/stereo, bit depth, duration, rough RMS/peak, near-silence and clipping. PCM is processed in bounded chunks (rather than loading an entire long recording into memory), and incomplete/truncated PCM data is reported as an error. It does not upload, alter, normalize, or delete source audio. It cannot verify consent, accent quality, speaker identity, pronunciation, or whether the voice sounds natural; human review is still required.

Preferred source capture: mono PCM16 WAV at 44.1 or 48 kHz, quiet room, consistent mic distance, no reverb/noise effects. Keep raw masters immutable and use copies for preprocessing.

## Training is not enabled yet

The current RVC reference workflow separates preprocessing, F0 extraction, HuBERT feature extraction, training, and index building. The exact runtime/model export path must be pinned and checked against the Android ONNX inference target before running a full training job. Do not train or publish until:
1. A speaker has explicitly consented to training and the chosen distribution scope.
2. The exact upstream code revision, model assets and licenses are audited.
3. A permitted compute environment is available without automatic charges.
4. The pilot audio passes manual review.
5. Native Urdu listeners can evaluate unseen test sentences.

No model has been trained by this repository change.

## Hosted-compute screening note

Kaggle offers notebook compute, but its current Terms of Use restrict use to personal, non-commercial purposes. Its published Community Guidelines cover model and dataset integrity but do not expressly grant permission for voice-cloning or voice-conversion training. Therefore Kaggle is **not approved as the project's training environment** without a separate, current policy review and confirmation that the intended use fits its terms. Do not treat the existence of a free GPU quota as authorization. Reference: https://www.kaggle.com/terms and https://www.kaggle.com/community-guidelines.
