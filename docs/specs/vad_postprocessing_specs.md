# Specifica Tecnica: Pre-Processing VAD e Post-Processing del Testo

**Modulo:** `it.tldl.app.core.stt`  
**Aggiornata:** 30 dicembre 2026

---

## 1. Motivazione

I vocali reali contengono silenzi, rumore di fondo ed esitazioni. Il silenzio fa perdere tempo al motore STT e può portare Whisper a inventare frasi. `TranscriptionPipeline` lo elimina prima del riconoscimento e, se richiesto, pulisce il testo dopo.

```
 Vocale condiviso
        |
        v
 AudioProcessor ------> blocchi PCM 16 kHz mono
        |
        v
 Silero VAD ----------> solo il parlato, in blocchi da al massimo 28 s
        |
        v
 SpeechToTextEngine --> testo riconosciuto
        |
        v
 TextCleaner ---------> testo pulito (opzionale, solo italiano)
```

---

## 2. Voice Activity Detection (VAD)

**Silero VAD** (`silero_vad.onnx`, incluso negli asset) gira dentro `SherpaOnnxEngine` ed è sempre attivo, per Whisper e Parakeet. Non ci sono impostazioni per l'utente.

| Parametro | Valore |
| :--- | :--- |
| Soglia del parlato | 0,5 |
| Silenzio minimo tra due segmenti | 0,5 s |
| Parlato minimo | 0,25 s |
| Segmento massimo | 20 s |

`StreamingChunker` unisce i segmenti in blocchi da al massimo 28 s, sotto la finestra di 30 s di Whisper, con 0,2 s di silenzio tra l'uno e l'altro. Così nessuna parola viene tagliata a metà.

*Pianificati nel [PRD](../PRD.md), non implementati:* livelli di aggressività a scelta dell'utente.

---

## 3. Pulizia del testo (`TextCleaner`)

È disattivata finché l'utente non la attiva nelle impostazioni. Funziona solo se la lingua dei vocali è l'italiano (`canCleanText`): con un'altra lingua, o con il rilevamento automatico, la voce nelle impostazioni è disattivata.

Applica regole fisse, nell'ordine:

1. **Esitazioni:** toglie solo i suoni senza significato ("ehm", "uhm", "mmm"). Parole come "tipo" o "cioè" restano (#132).
2. **Spazi e punteggiatura:** `ciao , come stai ?` diventa `ciao, come stai?`. Puntini di sospensione, indirizzi web ed email restano intatti.
3. **Maiuscole:** all'inizio di ogni frase.
4. **Spazi doppi:** ridotti a uno.

La punteggiatura vera e propria la producono già Whisper e Parakeet. I modelli dedicati (punteggiatura e SmolLM) sono stati ritirati (#133).
