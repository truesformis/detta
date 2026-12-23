# Licenze e note — Detta

Detta è un progetto open source distribuito con licenza **MIT** (vedi [`LICENSE`](LICENSE)).

## Componenti usati dall'app

| Componente | Licenza | Autore / fonte |
| --- | --- | --- |
| sherpa-onnx 2.0.4 (AAR ufficiale, `app/libs/`) | Apache-2.0 | https://github.com/k2-fsa/sherpa-onnx |
| Silero VAD (`app/src/main/assets/vad/silero_vad.onnx`) | MIT | https://github.com/snakers4/silero-vad |
| AndroidX (core-ktx, appcompat, fragment, recyclerview, lifecycle) | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| Material Components for Android | Apache-2.0 | https://github.com/material-components/material-components-android |
| Kotlin, kotlinx.coroutines | Apache-2.0 | https://github.com/JetBrains/kotlin · https://github.com/Kotlin/kotlinx.coroutines |
| Font Space Grotesk | SIL Open Font License 1.1 | Copyright 2020 The Space Grotesk Project Authors — https://github.com/floriankarsten/space-grotesk |

## Modelli vocali

Non sono inclusi nell'APK: l'utente li scarica da Hugging Face (`csukuangfj/...`) quando sceglie un modello.

| Modello | Licenza | Fonte |
| --- | --- | --- |
| Whisper Tiny / Base / Small (OpenAI) | MIT | https://github.com/openai/whisper · conversioni int8 sherpa-onnx di k2-fsa |
| Parakeet TDT 0.6B v3 (NVIDIA) | CC BY 4.0 | https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3 · conversione int8 sherpa-onnx di k2-fsa |

## Testi completi

I testi completi delle licenze (MIT, MIT di Silero VAD, Apache-2.0, SIL OFL 1.1) sono in [`app/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt`](app/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt) e si possono leggere nell'app da **Impostazioni → Informazioni → Licenze e note**.
