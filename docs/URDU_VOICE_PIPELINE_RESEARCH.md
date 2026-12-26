# Urdu Voice Pipeline Research

Updated: 2026-12-26

## Decision

Do not integrate an unverified hosted speech-to-speech service as the default. The app remains offline-first and must never upload a recording without a clear user action and confirmation.

## Best offline candidate: Nawa Urdu TTS

Model card: https://huggingface.co/mahwizzzz/Nawa-TTS  
Source repository: https://github.com/mwzkhalil/nawa-tts

The published model card describes Nawa as an Urdu text-to-speech model with female and male voices, ONNX CPU inference, and INT8 weights listed at 8.6 MB. It reports faster-than-real-time CPU synthesis in its evaluation. The model card lists an MIT license.

Important limitations from the model card:
- Formal/religious Urdu dominates its training data.
- Latin-script English words are currently dropped; code-mixed Urdu/English is unsupported.
- Short unwritten vowels can be mispronounced.
- Published evaluation includes a small listening test and needs broader native-speaker validation.

### What this enables

A first offline milestone can add a natural Urdu female TTS voice without a cloud API, provided Android ONNX Runtime integration and licensing of all model assets are verified.

It is text-to-speech, not direct male-to-female voice conversion. A later "convert my recording" workflow could use:
1. Local Urdu speech recognition to transcribe the user's recording.
2. User review/edit of the transcript.
3. Nawa female-voice synthesis of the corrected text.

This preserves the words more reliably after transcript correction, but it does not preserve the original speaker's timing, emotion, or exact vocal performance. It is not a true timbre-preserving voice changer.

## Reference-conditioned Urdu synthesis candidate: F5-TTS OpenBible Urdu

Model card: https://huggingface.co/multilingual-tts/F5-TTS-OpenBible-Urdu

The model card describes Urdu synthesis conditioned on a 5–10 second reference clip plus its exact transcript. This may allow generation in a selected reference speaker's voice, but the model is not deployed through an inference provider and requires a Python/PyTorch inference stack. It is not currently a practical on-device Android integration. Evaluate only with a rights-cleared female reference recording and user consent.

## Experimental Pakistani Urdu speech-to-speech demo

Model card: https://huggingface.co/sufinity/urdu-s2s-mvp  
Space: https://huggingface.co/spaces/sufinity/urdu-s2s-mvp

This is an experimental assistant pipeline that accepts Urdu speech and returns a spoken Urdu assistant response in a warm female assistant style. It is not a word-preserving voice conversion model: the pipeline transcribes incoming speech, generates an assistant response, then synthesizes it. The model card says standalone fine-tuned checkpoint weights are not published, and the model is not deployed by an inference provider. Do not promise this as a free unlimited production endpoint.

## Existing Puter / ElevenLabs route

The ElevenLabs multilingual speech-to-speech model previously evaluated does not list Urdu among its supported languages. Keep it disabled for Pakistani Urdu conversion unless a later official model update explicitly adds Urdu.

## Android feasibility review: Nawa 1.0.1

Reviewed the upstream implementation and package metadata on 2026-12-26.

- Upstream inference is ONNX Runtime + NumPy; the Python package also uses Hugging Face Hub for first-time model retrieval and SoundFile for file output. This is not a drop-in Android library.
- The ONNX graph expects three inputs: integer token IDs, speaker ID (female 0 / male 1), and pace. It returns a 22.05 kHz waveform.
- The tokenizer is a small JSON symbol table plus either grapheme or aspirate splitting. The normalizer is a separate deterministic Urdu text-normalization implementation; both would need a carefully tested Java/Kotlin port or a supported embedded runtime.
- The upstream default model is FP16 (12.4 MB); INT8 is 8.6 MB but its published benchmark was slower on the test CPU (76× real time at one thread vs 125× for FP16). The headline 249× result is a four-thread FP16 result on an AMD Ryzen 5 8500G, not a Galaxy A17 measurement.
- Upstream lists code and training data as MIT-licensed. Before bundling any model snapshot, pin the exact Hugging Face revision and verify each downloaded artifact's license and SHA-256.
- A reasonable Android design is an optional, user-triggered model download into app-private storage, followed by hash verification; this avoids inflating the base APK and permits offline use after download. Never silently download over mobile data.
- Add the ONNX Runtime Android native dependency only after a small device benchmark proves ABI compatibility, memory use, and acceptable latency on the Galaxy A17. Keep the current Android TTS engine as fallback.
- This feature would provide offline female Urdu text-to-speech. It remains distinct from recording-to-recording voice conversion.

## Current recommendation

Proceed with a separate Nawa Android proof of concept for **female Urdu text-to-speech**, not a promise of voice conversion. First validate the model on the actual Galaxy A17; do not merge a large runtime or add a new voice-engine button until a real APK can synthesize and play a short Urdu sentence locally.

## Integration gates

Before integrating any candidate:
- Verify repository code license and model-weight license separately.
- Verify redistribution rights for bundled model files.
- Test Nastaliq Urdu, Roman Urdu, and common Urdu-English code switching separately.
- Test on the target Galaxy A17 4G for RAM, latency, battery, and app size.
- Keep the feature optional and removeable if it harms app performance.
- Never claim direct voice conversion when the implementation is ASR + TTS.
- No automatic cloud fallback, purchase, top-up, or paid provider switch.
