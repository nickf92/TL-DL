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

| Modello | Download | RAM richiesta | Lingue | Errori in italiano |
| :--- | :--- | :--- | :--- | :--- |
| **Whisper Base** | 160 MB | 600 MB | Multilingua | 22,7% |
| **Whisper Small** | 375 MB | 1200 MB | Multilingua | 10,3% |
| **Parakeet Redux** (int4) | 388 MB | 1100 MB | 25 lingue europee, riconosciute da solo | 4,5% |
| **Parakeet Ultra** | 671 MB | 1500 MB | 25 lingue europee, riconosciute da solo | 2,9% |
| **Parakeet TDT v3** (sostituito da Ultra) | 671 MB | 1500 MB | 25 lingue europee, riconosciute da solo | 3,3% |

*Errori: parole sbagliate su 80 frasi di FLEURS (circa 19 minuti di audio letto e pulito), unite in blocchi fino a circa 28 s, con `sherpa-onnx` 2.0.3 su un server. Sui vocali veri sono di più.*

Un modello con `replaced` nel catalogo non viene più proposto: resta visibile e utilizzabile solo per chi l'ha già scaricato.

Il catalogo è in `assets/bundled_manifest.json`, letto da `ModelCatalog`. Per ogni modello indica tipo, RAM, errori in italiano, repository e revisione su Hugging Face, e per ogni file ruolo, dimensione e impronta SHA-256. La revisione è fissa: i file non cambiano finché non si aggiorna il catalogo. Per aggiungere una variante di Whisper o Parakeet basta una voce nuova; un altro tipo di modello richiede codice in `SherpaOnnxEngine`.

**Indicazione nella lista (`RamCalculator.suitsDevice`)**
*   Un modello è "Adatto al tuo telefono" se richiede al massimo il 40% della RAM **totale**. Altrimenti l'app avvisa che potrebbe richiedere troppa memoria.
*   Si usa la RAM totale, e non quella libera, perché il giudizio riguarda il telefono e non deve cambiare con le app aperte.
*   È un'indicazione: l'utente può comunque scaricare e usare qualsiasi modello.

**Modello migliore per il telefono (`RamCalculator.bestModel`)**
*   Tra i modelli adatti, quello con meno errori in italiano; a parità, il più piccolo. Se nessuno è adatto, quello che richiede meno RAM.
*   La regola usa solo i dati del catalogo: aggiungendo o togliendo un modello il consiglio si aggiorna da solo.
*   "Consigliato" nella lista è il migliore tra i modelli proposti.
*   Finché l'utente non sceglie un modello con "Usa", l'app trascrive con il migliore tra quelli scaricati (`ModelManager.getActiveModel`).
*   L'ordine vale per l'italiano. Per un'altra lingua potrebbe essere diverso, e Parakeet conosce solo lingue europee.

**Aggiungere un modello:** misurare gli errori con `scripts/measure_italian.py`, sempre con le stesse frasi, e scrivere il risultato in `italianErrorPercent`.
