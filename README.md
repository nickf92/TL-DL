# TL;DL (Too Long; Didn't Listen) 🎙️⚡

**TL;DL** è un'applicazione Android open-source e privacy-first progettata per la **trascrizione vocale interamente on-device** dei messaggi audio ricevuti da app di messaggistica come WhatsApp, Telegram e Signal.

Nessun dato audio o testuale viene mai inviato a server remoti: l'elaborazione avviene al 100% sul tuo dispositivo in modo sicuro, veloce e privato. L'app usa internet solo per scaricare da Hugging Face i modelli che scegli.

**Requisiti:** Android 8.0 o successivo, telefono ARM a 64 bit, da 160 a 670 MB liberi per il modello.

---

## 💡 Idea del Progetto

I messaggi vocali nelle app di messaggistica sono comodi da inviare, ma spesso sconvenienti o lunghi da ascoltare. Le soluzioni di trascrizione esistenti si affidano a servizi cloud esterni, ponendo seri problemi di privacy e sicurezza per i dati personali dell'utente.

**TL;DL** nasce per risolvere questo problema fondandosi su tre pilastri cardine:

1. **Privacy by Design:** Elaborazione audio e riconoscimento vocale completati interamente *on-device*. Zero tracciamento, zero analytics, zero trasmissione di dati esterni.
2. **Open Source:** Codice totalmente trasparente rilasciato sotto licenza **GNU GPLv3**, a garanzia della sicurezza e della tutela della community.
3. **Modularità AI & Prestazioni Scalabili:** Modelli Speech-To-Text (STT) Whisper e Parakeet eseguiti con il motore `sherpa-onnx`. L'app segnala quali modelli sono adatti alla memoria del telefono.

---

## ✨ Funzionalità

### Disponibili

- 🔒 **100% Offline & Riservato:** Nessun utilizzo di API esterne per la trascrizione. Scaricato un modello, funziona anche senza connessione internet.
- 📚 **Più vocali insieme:** condividendone diversi in una volta vengono trascritti in coda, uno dopo l'altro, e nel foglio si passa dall'uno all'altro con le frecce.
- 📲 **Integrazione "Share Intent" Intuitiva:** Condividi qualsiasi messaggio vocale da WhatsApp o Telegram verso TL;DL: si aprirà una schermata in sovraimpressione (*Bottom Sheet*) rapida e trasparente, senza dover cambiare contesto.
- ⚙️ **Foreground Service per File Lunghi:** Per gli audio più lunghi, l'elaborazione continua in background tramite notifica di sistema con percentuale di completamento in tempo reale. A foglio chiuso, una notifica avvisa quando il testo è pronto.
- 🧠 **Modelli STT scaricabili:** Whisper Base, Whisper Small, Parakeet Redux e Parakeet Ultra (25 lingue europee), scaricati da Hugging Face. L'app consiglia il più preciso fra quelli adatti alla memoria del telefono e indica quanto spazio resta. Il download riprende da dove si era interrotto, si può annullare e chiede conferma senza Wi-Fi. Finché non ne scegli uno, l'app usa in automatico il migliore fra quelli scaricati. Il modello resta in memoria per 2 minuti, così i vocali condivisi di seguito partono subito.
- 🌍 **Lingua configurabile:** lingua di trascrizione fissa (italiano di default) o rilevamento automatico.
- 🔇 **Voice Activity Detection:** Silero VAD (incluso nell'APK) elimina i silenzi prima del riconoscimento: niente parole tagliate a metà e niente frasi inventate da Whisper sul silenzio.
- 🎵 **Pipeline Audio Adattiva:** Decodifica hardware ad alte prestazioni con `Android MediaCodec` (Opus, AAC, MP3) per minimizzare le dimensioni dell'APK e l'uso di batteria, che legge tutti i formati dei vocali (Opus/OGG, AAC/M4A, MP3, AMR, WAV, FLAC) senza librerie esterne.
- 🔐 **Persistenza & Cronologia Opt-in Cifrata:** Di default le trascrizioni risiedono solo nella memoria volatile (RAM). È possibile abilitare la cronologia locale cifrata, con ricerca e durata dei vocali, con **Room**, **SQLCipher** e chiavi hardware via **Android KeyStore (AES-256)**.
- 🎨 **Material You & AMOLED Dark Mode:** Interfaccia moderna con colori dinamici sincronizzati con lo sfondo del sistema e modalità scura a contrasto elevato per schermi OLED. Nelle impostazioni si scelgono il tema (sistema, chiaro o scuro) e, da Android 12, i colori (sistema o verde TL;DL).
- 🧹 **Pulizia del testo (opzionale):** un cleaner a regole toglie le esitazioni (es. "ehm") e sistema spazi e maiuscole. Funziona solo se la lingua dei vocali è l'italiano. Whisper e Parakeet producono già testo punteggiato.

### Pianificate
- 📦 Più modelli nel catalogo.
- 🌐 Traduzione dell'interfaccia, oggi solo in italiano: i testi sono già tutti in `strings.xml`.
- ☕ Donazioni volontarie ([#13](https://github.com/nickf92/TL-DL/issues/13)).

L'elenco completo è nelle [issue aperte](https://github.com/nickf92/TL-DL/issues).

---

## 🛠️ Stack Tecnologico

- **Linguaggio App:** Kotlin (Native Android)
- **UI Framework:** Jetpack Compose (MVVM Architecture)
- **Motore STT:** `sherpa-onnx` (ONNX Runtime), incluso come AAR precompilato: il progetto non ha codice nativo proprio
- **Decodifica Audio:** `MediaCodec` nativo (FFmpegKit rimosso, #141)
- **Database Cifrato:** Room DB + SQLCipher + Android KeyStore

---

## 📥 Installazione

1. Dal telefono apri l'[ultima versione](https://github.com/nickf92/TL-DL/releases/latest) e scarica il file `tldl-….apk`.
2. Apri il file. La prima volta Android chiede di autorizzare il browser a installare app: accetta e torna indietro.
3. Apri **TL;DL** e scarica un modello.

Le versioni nuove si installano sopra la precedente, senza perdere modelli e cronologia. L'app non cerca aggiornamenti da sola. Per riceverli in automatico puoi aggiungere `https://github.com/nickf92/TL-DL` a [Obtainium](https://github.com/ImranR98/Obtainium).

---

## 🚀 Guida all'Uso

### 1. Come trascrivere un messaggio vocale

1. Apri **WhatsApp**, **Telegram** o qualunque app di messaggistica.
2. Seleziona il messaggio vocale che desideri trascrivere, o più di uno.
3. Tocca il pulsante **Condividi** (Share).
4. Seleziona **TL;DL** dall'elenco delle applicazioni.
5. Il *Bottom Sheet* di TL;DL apparirà in sovraimpressione mostrando la trascrizione in tempo reale.
6. A fine processo puoi **copiare il testo negli appunti** o **ricondividerlo** con un solo tap.

### 2. Gestione e Download Modelli STT

Per trascrivere serve un modello, da scaricare una volta sola. Se condividi un vocale senza averne uno, tocca **Scegli modello**: a download finito, **Torna al vocale** fa partire la trascrizione.

Puoi cambiare modello o scaricarne altri in qualsiasi momento:
1. Apri l'app **TL;DL** dal drawer delle applicazioni.
2. Vai su **Impostazioni** > **Modelli vocali**.
3. Scarica un modello e tocca **Usa**. **Consigliato** indica il migliore per il tuo telefono.

---

## 💻 Sviluppo e Build Locale

### Requisiti
- Una versione di Android Studio che supporti l'Android Gradle Plugin 9.3
- JDK 17+ (il daemon di Gradle usa la 21 e la scarica da solo se manca)
- Android SDK con compile SDK 37.1, target SDK 36 (min SDK 26)

Non servono NDK né CMake: le librerie native (sherpa-onnx, SQLCipher) arrivano già compilate dalle dipendenze.

### Compilazione via CLI

Per clonare il repository e compilare l'APK di debug:

```bash
git clone https://github.com/nickf92/TL-DL.git
cd TL-DL
./gradlew assembleDebug
```

L'APK compilato sarà disponibile nella directory:
`app/build/outputs/apk/debug/app-debug.apk`

### APK di debug dalla CI

Ogni build della CI produce due APK installabili senza PC: quello di debug e quello *benchmark* (`tldl-bench`), una release ottimizzata firmata con la chiave di debug. Si installano entrambi accanto alla versione ufficiale.

- **Pull request:** la CI commenta la PR con i link diretti agli APK (`tldl-debug-pr<N>-<sha>.apk` e `tldl-bench-pr<N>-<sha>.apk`). Serve essere loggati su GitHub; i link scadono dopo 14 giorni.
- **main:** gli ultimi APK sono sempre nella pre-release [*Debug main*](https://github.com/nickf92/TL-DL/releases/tag/debug-main): [`tldl-debug.apk`](https://github.com/nickf92/TL-DL/releases/download/debug-main/tldl-debug.apk) e [`tldl-bench.apk`](https://github.com/nickf92/TL-DL/releases/download/debug-main/tldl-bench.apk).

Tutti gli APK di debug, anche quelli compilati in locale, sono firmati con `app/debug.keystore`, quindi ogni nuova versione si installa sopra la precedente senza disinstallare.

---

## 📖 Documentazione Tecnica e Guida allo Sviluppo

- [Guida al Contributo e Sviluppo Locale](docs/contributing.md)
- [Product Requirements Document (PRD)](docs/PRD.md)
- [Specifiche Tecniche e Architetturali](docs/architecture_specs.md)
- [Specifica Pipeline Audio & Decodifica](docs/specs/audio_pipeline_specs.md)
- [Specifica Motore STT Sherpa-ONNX & RAM](docs/specs/sherpa_onnx_implementation_specs.md)
- [Specifica VAD & Post-Processing Formattazione](docs/specs/vad_postprocessing_specs.md)
- [Issue aperte su GitHub](https://github.com/nickf92/TL-DL/issues)

---

## 🙏 Crediti

I modelli non sono inclusi nell'app: si scaricano, già convertiti per `sherpa-onnx`, dai [repository di csukuangfj](https://huggingface.co/csukuangfj).

| Componente | Autore | Licenza |
| :--- | :--- | :--- |
| [Whisper](https://github.com/openai/whisper) Base e Small | OpenAI | MIT |
| [Parakeet Ultra](https://huggingface.co/moondream/parakeet-ultra) e [Redux](https://huggingface.co/moondream/parakeet-redux) | Moondream, da NVIDIA Parakeet TDT 0.6B v3 | CC BY 4.0 |
| [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) | NVIDIA | CC BY 4.0 |
| [Silero VAD](https://github.com/snakers4/silero-vad) (incluso nell'app) | Silero Team | MIT |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | k2-fsa | Apache 2.0 |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | Microsoft | MIT |
| [SQLCipher](https://github.com/sqlcipher/sqlcipher) | Zetetic | BSD a 3 clausole |

---

## 📜 Licenza

Questo progetto è distribuito sotto licenza **GNU General Public License v3.0 (GPLv3)**. Consulta il file [LICENSE](LICENSE) per maggiori informazioni.
