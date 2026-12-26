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

## Integration gates

Before integrating any candidate:
- Verify repository code license and model-weight license separately.
- Verify redistribution rights for bundled model files.
- Test Nastaliq Urdu, Roman Urdu, and common Urdu-English code switching separately.
- Test on the target Galaxy A17 4G for RAM, latency, battery, and app size.
- Keep the feature optional and removeable if it harms app performance.
- Never claim direct voice conversion when the implementation is ASR + TTS.
- No automatic cloud fallback, purchase, top-up, or paid provider switch.
