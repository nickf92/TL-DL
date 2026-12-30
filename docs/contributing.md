# Guida al Contributo e Sviluppo Locale per TL;DL 🚀

Grazie per l'interesse a contribuire a **TL;DL**! Questa guida fornisce tutte le informazioni necessarie per configurare l'ambiente di sviluppo locale, comprendere l'architettura del codice, eseguire la suite di test e inviare contributi al progetto.

---

## 🛠️ 1. Requisiti e Setup dell'Ambiente

Per compilare ed eseguire TL;DL sul tuo sistema locale sono necessari:

* **Android Studio:** una versione che supporti l'Android Gradle Plugin 9.3.
* **JDK:** versione 17 o successiva per avviare Gradle. Il daemon usa la 21, indicata in `gradle/gradle-daemon-jvm.properties`, e la scarica da solo se manca.
* **Android SDK:** Compile SDK 37.1, Target SDK 36, API 26 (Android 8.0) come Min SDK.
* **NDK e CMake non servono:** `sherpa-onnx` e SQLCipher arrivano come librerie precompilate.

### Procedura di Clonazione e Setup

```bash
# 1. Clona il repository
git clone https://github.com/nickf92/TL-DL.git
cd TL-DL

# 2. Verifica la compilazione del progetto
./gradlew assembleDebug

# 3. Esegui la suite di test unitari
./gradlew testDebugUnitTest
```

---

## 🏗️ 2. Architettura del Codice e Convenzioni

TL;DL è strutturato seguendo l'architettura **MVVM (Model-View-ViewModel)** pulita e modulare con il pattern **Strategy** per i componenti intercambiabili.

### Struttura dei Package (`app/src/main/java/it/tldl/app/`)

```
it.tldl.app/
├── MainActivity.kt               # Home, cronologia e impostazioni
├── TransparentShareActivity.kt   # Activity trasparente attivata dallo Share Intent
├── core/
│   ├── audio/                    # Pipeline decodifica audio (MediaCodec, in streaming)
│   ├── database/                 # Persistenza cifrata (Room, SQLCipher, KeyStore)
│   ├── service/                  # ForegroundService e notifiche della trascrizione
│   ├── session/                  # Coda delle trascrizioni, condivisa da foglio e servizio
│   └── stt/                      # Motore STT (sherpa-onnx), VAD, modelli e download, pulizia del testo
└── ui/
    ├── SettingsViewModel.kt      # ViewModel per le impostazioni e lo stato dei modelli
    ├── TranscriptionBottomSheet.kt # Interfaccia Compose in sovraimpressione
    ├── HistoryHome.kt            # Parti della home e della cronologia
    ├── SettingsParts.kt          # Parti delle impostazioni
    ├── About.kt                  # Informazioni: versione, codice e licenze
    └── theme/                    # Tema Material 3, colori e scelte dell'utente (Appearance)
```

### Pattern e Regole Architetturali

1. **Simplicità & Surgical Changes:** Nessun grado di astrazione prematuro per codice a singolo uso.
2. **Strategy Pattern per STT e Decodifica Audio:**
   - `SpeechToTextEngine`: Interfaccia Kotlin base per motori STT.
   - `AudioDecoder`: Interfaccia Kotlin per decodificatori audio (`MediaCodecAudioDecoder`).
3. **Single-Model RAM Constraint:**
   - Un solo modello STT caricato in memoria nativa C++/JNI alla volta.
   - È obbligatorio chiamare `release()` sul motore precedente prima di caricare un nuovo modello per prevenire Out-Of-Memory (OOM).
4. **Testi dell'interfaccia in `res/values/strings.xml`:** niente testi scritti nel codice, notifiche ed errori compresi; lo controlla `NoHardcodedUiTextTest`. Le funzioni che compongono un testo ricevono le `Resources`. Fanno eccezione nomi e descrizioni dei modelli, che stanno nel catalogo.

---

## 🧪 3. Suite di Test e Filosofia TDD

Il progetto adotta un approccio **Test-Driven Development (TDD)** per garantire che la logica di dominio, la decodifica audio e la gestione della RAM siano sempre verificate empiricamente.

### Organizzazione dei Test (`app/src/test/java/it/tldl/app/`)

I test seguono gli stessi package del codice. I principali:

- **`AudioEngineTest.kt`**: Verifica la scelta del decoder, l'errore "Formato audio non supportato" e che l'annullamento non faccia partire un altro decoder.
- **`MediaCodecAudioDecoderTest.kt`**: Test di estrazione e conversione PCM mono @ 16kHz.
- **`RamCalculatorTest.kt`**: Verifica quale modello viene scelto e quali sono adatti al telefono.
- **`TranscriptionPipelineTest.kt`**: Verifica il percorso dall'audio al testo, con un motore finto.
- **`FileDownloadTest.kt`**: Verifica download, ripresa, controllo del contenuto ed errori con un server locale.
- **`TranscriptionSessionTest.kt`**: Verifica coda, annullamento, nuovo tentativo e vita dell'audio.
- **`TranscriptionServiceTest.kt`**: Test del ciclo di vita del Foreground Service e notifica.
- **`HistoryRepositoryTest.kt`**: Verifica del salvataggio opt-in su Room DB cifrato.
- **`SheetUiStateTest.kt` / `ShareBatchTest.kt` / `ModelItemStateTest.kt`**: Test degli stati del foglio e dei modelli.
- **`ThemeColorSchemeTest.kt` / `AppearanceTest.kt`**: Test di colori, contrasto e scelte su tema e colori.

### Esecuzione dei Test

Per eseguire tutti i test unitari locali via CLI:

```bash
./gradlew testDebugUnitTest
```

### Prova su emulatore

`app/src/androidTest/` contiene una prova completa su Android vero: scarica Whisper Base, trascrive un vocale e lo rilegge
dalla cronologia cifrata. Un altro test decodifica file WAV, AAC e Opus stereo a 48 kHz. In CI li esegue
`emulator-16kb.yml` su un emulatore con pagine da 16 KB, quando cambiano le dipendenze, la build o la decodifica audio. In locale, con un telefono o un emulatore collegato (cancella i dati dell'app di debug):

```bash
./gradlew connectedDebugAndroidTest
```

### Verifica della release

Prima di distribuire una versione eseguire:

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease
```

La build locale e la CI producono intenzionalmente una release non firmata nella
directory `app/build/outputs/apk/release/`. La chiave debug non deve essere usata
per artefatti distribuiti.

### Pubblicare una versione

**Una volta sola**, chi gestisce il progetto crea la chiave di firma, fuori dalla cartella del repository:

```bash
keytool -genkeypair -keystore tldl-release.jks -storetype PKCS12 -alias tldl -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 tldl-release.jks > tldl-release.txt   # su macOS: base64 -i tldl-release.jks -o tldl-release.txt
```

Poi, in *Settings > Secrets and variables > Actions*, aggiunge due segreti: `RELEASE_KEYSTORE_BASE64` (il contenuto di
`tldl-release.txt`) e `RELEASE_KEYSTORE_PASSWORD`. File e password vanno conservati al sicuro in più copie: **senza,
le app già installate non si possono più aggiornare**.

**Per ogni versione:**

1. Aumenta `versionCode` e `versionName` in `app/build.gradle.kts` e riscrivi `docs/release_notes.md`.
2. Quando la CI di `main` è verde, crea il tag: `git tag v1.0.0 && git push origin v1.0.0`.
3. `release.yml` compila e firma l'APK e prepara una release in **bozza**. Prova l'APK sul telefono, poi pubblicala da GitHub.

---

## 📋 4. Guida per l'Invio di Pull Request (PR)

1. **Fork & Branching:**
   - Crea un feature branch partendo da `main`: `git checkout -b feature/nome-funzionalita` o `fix/nome-bug`.
2. **Qualità del Codice:**
   - Assicurati che tutti i test unitari passino prima di creare il commit: `./gradlew testDebugUnitTest`.
   - Mantieni modifiche chirurgiche: non rifattorizzare codice non correlato alla PR.
3. **Messaggi di Commit:**
   - Utilizza i Conventional Commits: `feat: ...`, `fix: ...`, `docs: ...`, `test: ...`.
4. **Apri la Pull Request:**
   - Descrivi chiaramente cosa risolve la PR e collega l'Issue GitHub corrispondente (es. `Closes #10`).
