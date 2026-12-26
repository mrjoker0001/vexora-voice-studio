# VEXORA VOX — Target Voice Recording Protocol

Status: research preparation only. No training data is bundled or collected by this document.

## Purpose

Collect a clean, consistent Pakistani Urdu female target-speaker dataset for a private RVC research model. The speaker must be an adult who knowingly and voluntarily agrees to voice-model training and the intended model use. Do not record or train on another person's voice without explicit permission.

## Consent gate (must be completed before recording)

The speaker should receive a plain-language explanation that:
- Their recordings will be used to train a synthetic voice-conversion model.
- The model may reproduce characteristics of their voice when converting another person's speech.
- They can decline or stop recording without penalty.
- They must choose whether the resulting model may be used privately only or distributed with VEXORA.
- Their raw recordings and transcripts will be stored privately and not uploaded to a cloud service without separate, explicit permission.
- They may request deletion of the raw recordings and any model checkpoints still under the project team's control, subject to copies already lawfully distributed.

Record the speaker's consent decision, date, allowed uses, and distribution scope separately from the audio. Do not publish identity documents or sensitive personal information in the repository.

## Recording target

- Initial pilot: 10–15 minutes of clean speech to validate the pipeline.
- Preferred first training set: 30–45 minutes of usable speech, excluding silence and failed takes.
- Record in 3–5 sessions to reduce fatigue.
- Format: WAV, mono, PCM 16-bit, 44.1 kHz or 48 kHz. Preserve original masters; make resampled training copies.
- Microphone: same device and position throughout; quiet room with soft furnishings; 15–20 cm from microphone; pop filter if available.
- Disable music, TV, fans, beauty filters, noise effects, echo, reverb, voice enhancement and automatic effects where possible.
- Speak naturally at a steady conversational volume. Do not force an artificially high pitch.

## Session structure

1. 2 minutes: normal conversational warm-up.
2. 8–10 minutes: clear Urdu declarative sentences.
3. 5–8 minutes: questions, short replies, and longer connected speech.
4. 5–8 minutes: varied phonetic coverage (aspirated consonants, retroflex sounds, nasalization, long/short vowels).
5. 5 minutes: numbers, dates, prices, names and everyday vocabulary.
6. 3–5 minutes: light Urdu-English code-switching.
7. 2–3 minutes: natural expressive variation (calm, friendly, curious), without shouting or whispering.

Take breaks between sections. Re-record clipped, noisy, distant, distorted, or misread sentences.

## Prompt set (read naturally; do not imitate a celebrity or a third party)

### Everyday Urdu
- السلام علیکم، آپ کیسے ہیں؟
- آج موسم کافی خوشگوار ہے۔
- میں ابھی گھر سے نکل رہی ہوں۔
- براہِ کرم دروازہ آہستہ سے بند کر دیں۔
- مجھے یہ بات دوبارہ سمجھا دیں۔
- ہم کل صبح وقت پر روانہ ہوں گے۔
- کیا آپ نے آج کا پیغام پڑھ لیا؟
- مجھے بازار سے چند ضروری چیزیں لینی ہیں۔
- اس کام کو مکمل کرنے میں تھوڑا وقت لگے گا۔
- آپ کی مدد کا بہت شکریہ۔

### Questions and responses
- کیا آپ میری آواز صاف سن پا رہے ہیں؟
- آپ کس وقت واپس آئیں گے؟
- کیا یہ راستہ بازار کی طرف جاتا ہے؟
- جی ہاں، میں ابھی آپ کو بتاتی ہوں۔
- نہیں، ابھی اس کی ضرورت نہیں ہے۔
- ذرا آہستہ بولیں، میں نوٹ کر رہی ہوں۔
- کیا ہم یہ کام کل مکمل کر سکتے ہیں؟
- آپ کو کون سا رنگ زیادہ پسند ہے؟

### Urdu phonetic coverage
- پھولوں کی خوشبو فضا میں پھیل رہی ہے۔
- بھاری بارش کے بعد سڑک گیلی ہو گئی۔
- تھوڑی دیر ٹھہریں، پھر چلتے ہیں۔
- جھاڑو کمرے کے کونے میں رکھی ہے۔
- چاندنی رات میں خاموشی بہت اچھی لگتی ہے۔
- نیا نقشہ دیکھ کر راستہ سمجھ آ گیا۔
- میں نے اپنی کتاب میز پر رکھ دی۔
- ننھی بچی نے نیلا دوپٹہ پہنا ہوا ہے۔
- قریبی دکان سے تازہ دودھ لے آئیں۔
- غروبِ آفتاب کے بعد ہوا ٹھنڈی ہو جاتی ہے۔

### Numbers, dates and practical phrases
- آج چھبیس دسمبر دو ہزار چھبیس ہے۔
- اس کی قیمت ایک ہزار پانچ سو روپے ہے۔
- میرا وقت صبح نو بجے مقرر ہے۔
- براہِ کرم تین عدد رسیدیں بنا دیں۔
- فون نمبر صفر تین دو ایک، چھ ایک تین، نو آٹھ سات چھ ہے۔
- کل شام ساڑھے سات بجے ملاقات ہو گی۔
- یہ پیکٹ دو کلو سے کچھ زیادہ ہے۔

### Urdu-English code-switching
- میں نے آپ کو WhatsApp پر message بھیج دیا ہے۔
- براہِ کرم اس file کو دوبارہ check کر لیں۔
- آج meeting تھوڑی دیر سے شروع ہو گی۔
- میں نے phone کی battery charge کر دی ہے۔
- اس application میں نیا update آ گیا ہے۔
- آپ recording کو save کر کے دوبارہ سن سکتی ہیں۔

## Quality-control checklist

Reject or re-record clips with:
- background speech, music, TV, traffic, fan hum or strong room echo;
- clipping, crackle, handling noise, breath blasts or microphone rubbing;
- long silence, cut-off first/last syllables, laughter over words, or misread text;
- sudden microphone-distance or volume changes;
- voice effects, pitch shifting, denoising artifacts or compression that changes timbre.

Keep exact transcripts. Use utterance-level filenames and metadata, not the speaker's personal name. Create train/validation/test splits by utterance before training; keep a locked set of unseen sentences for evaluation.

## Model-training and release gates

- First run a small pilot; do not commit to full training until the audio passes manual review.
- Preserve source WAVs; create 16 kHz/feature-extractor copies only as required by the selected pipeline.
- Pin the exact RVC code revision, base network revisions, dependencies, model licenses and SHA-256 checksums.
- Keep training checkpoints private. Export only a verified inference model.
- Evaluate on unseen Urdu sentences, Urdu-English mixed speech, different source pitches and speaking rates.
- Compare source, pitch-only baseline and converted output in blind listening with native Pakistani Urdu listeners.
- Do not release the model unless the speaker has approved the resulting voice and the recorded consent permits the exact distribution scope.
- No claim of perfect or undetectable conversion; report measured intelligibility, naturalness, latency, memory and device stability.

## Current project boundary

This protocol does not mean a speaker has been recruited, recordings have been collected, or a model has been trained. It is a preparation document. The app's existing recorder can create WAV recordings, but any training dataset must be collected only after the consent gate and reviewed before use.
