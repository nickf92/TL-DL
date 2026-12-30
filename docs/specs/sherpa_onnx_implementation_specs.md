# Specifica Tecnica: Motore Sherpa-ONNX e Scelta del Modello

**Modulo:** `it.tldl.app.core.stt`  
**Aggiornata:** 30 dicembre 2026

## 1. Motore STT (`SherpaOnnxEngine`)

`SherpaOnnxEngine` implementa `SpeechToTextEngine` con la libreria precompilata `sherpa-onnx`:

*   **`initialize(model, language)`:** carica Whisper o Parakeet dai file indicati in `InstalledModel`. Se modello e lingua sono quelli già in memoria non fa nulla, altrimenti libera prima il precedente.
*   **`transcribe(audio, onProgress)`:** legge i blocchi PCM a 16 kHz man mano che il decoder li produce. Il VAD trova il parlato, che viene trascritto in blocchi da al massimo 28 s. Dopo ogni blocco comunica il testo riconosciuto fino a quel momento.
*   **`release()`:** libera il riconoscitore e il VAD.

**Memoria e velocità**
*   La memoria usata non dipende dalla durata del file: decoder e motore lavorano insieme, collegati da un `Channel` limitato.
*   I thread di inferenza sono uno per core, al massimo 4.
*   Il modello resta in memoria per 2 minuti dopo l'ultima trascrizione (`TranscriptionSessions`), oppure finché il sistema non chiede memoria.

**Esecuzione in background:** la trascrizione appartiene a `TranscriptionSession`, non alla UI. Se l'utente chiude il foglio, continua.

---

## 2. Modelli e RAM

| Modello | Download | RAM richiesta | Lingue |
| :--- | :--- | :--- | :--- |
| **Whisper Base** (consigliato) | 160 MB | 600 MB | Multilingua |
| **Whisper Small** | 375 MB | 1200 MB | Multilingua |
| **Parakeet TDT v3** | 671 MB | 1500 MB | 25 lingue europee, riconosciute da solo |

Il catalogo è in `assets/bundled_manifest.json`, letto da `ModelCatalog`. Per ogni modello indica tipo, RAM, repository e revisione su Hugging Face, e per ogni file ruolo, dimensione e impronta SHA-256. La revisione è fissa: i file non cambiano finché non si aggiorna il catalogo. Per aggiungere una variante di Whisper o Parakeet basta una voce nuova; un altro tipo di modello richiede codice in `SherpaOnnxEngine`.

**Indicazione nella lista (`RamCalculator.suitsDevice`)**
*   Un modello è "Adatto al tuo telefono" se richiede al massimo il 40% della RAM **totale**. Altrimenti l'app avvisa che potrebbe essere lento.
*   Si usa la RAM totale, e non quella libera, perché il giudizio riguarda il telefono e non deve cambiare con le app aperte.
*   È un'indicazione: l'utente può comunque scaricare e usare qualsiasi modello.

**Scelta automatica (`ModelManager.getActiveModel`)**
*   Vale solo finché l'utente non sceglie un modello con "Usa", e considera solo quelli già scaricati.
*   Usa la RAM **libera** in quel momento: tra i modelli che ne richiedono al massimo l'80% prende Whisper Base, se c'è, altrimenti il più grande.
*   Se nessuno rientra nel limite, usa il primo modello scaricato.
