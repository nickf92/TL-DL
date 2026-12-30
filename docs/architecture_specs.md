# Specifiche Tecniche e Architetturali (Rifinite)
**Progetto:** TL;DL - App di Trascrizione Vocale Offline e Privacy-First per Android

## 1. Sintesi delle Decisioni Architetturali

| Ambito | Scelta Architetturale | Rationale & Benefici |
| :--- | :--- | :--- |
| **Background Execution** | `Foreground Service` con notifica persistente e progress bar | Garantisce che l'elaborazione non venga terminata da Android durante l'uso di altre app e aggiorna in tempo reale la percentuale di completamento. |
| **Audio Pipeline & Decodifica** | `Android MediaCodec`, unico decoder (FFmpegKit rimosso, #141) | Legge tutti i formati dei vocali con i decodificatori di Android, spesso in hardware, senza librerie native in più nell'APK. |
| **Gestione Catalogo Modelli** | `Asset locale (bundled_manifest.json)`, letto da `ModelCatalog` | Il catalogo cambia solo con l'app: nessuna richiesta di rete oltre ai download scelti dall'utente, e file a revisione fissa. |
| **UX & Trigger Share Intent** | `Bottom Sheet su Activity Trasparente` | Interfaccia in sovraimpressione diretta sulle app di messaggistica (WhatsApp, Telegram) senza richiedere permessi speciali di overlay (`SYSTEM_ALERT_WINDOW`). |
| **Persistenza & Privacy** | `Room DB Cifrato` (Android KeyStore + AES-256/SQLCipher) | Cronologia opt-in criptata nativamente con chiavi generate in hardware safe-storage; di default vige la sola memoria RAM temporanea. |

---

## 2. Dettaglio Componenti e Flussi di Sistema

### 2.1. Pipeline Audio & Conversione (`AudioEngine`)
1. **Ricezione File:** L'utente invia un file audio (es. `.opus` da WhatsApp, `.m4a` da Telegram, `.mp3`, `.wav`) all'app tramite `ACTION_SEND`, o più file insieme con `ACTION_SEND_MULTIPLE`. `SharedAudioImporter` li copia subito nella cache. `AudioCleanupWorker` elimina le copie rimaste dopo un'ora, anche ad app chiusa.
2. **Estrazione e Parsing:** `MediaExtractor` analizza il contenitore e le tracce audio.
3. **Decodifica Hardware (`MediaCodec`):** L'audio viene decodificato in streaming PCM raw.
4. **Resampling & Downmixing:** I campioni audio vengono convertiti in **PCM 16-bit Mono @ 16000 Hz** (formato standard richiesto dai modelli STT).
5. **Errori:** se Android non sa leggere il file, `UnsupportedAudioException` diventa un messaggio comprensibile nel foglio e nella notifica. La causa tecnica resta nel log.

*Per la specifica dettagliata della pipeline audio, fare riferimento a [audio_pipeline_specs.md](specs/audio_pipeline_specs.md).*

---

## 2.2. Motore STT (`sherpa-onnx` JNI Integration)
* **Pattern Strategy:** Interfaccia `SpeechToTextEngine` con classe concreta `SherpaOnnxEngine`.
* **Approccio Streaming (Chunk-based):** 
  * Il file PCM convertito viene passato al motore `sherpa-onnx` a blocchi (chunk di buffer audio).
  * Consente l'elaborazione progressiva e riduce il picco di allocazione RAM.
  * Fornisce feedback temporali frequenti per la barra di progresso nella notifica e nella UI.
* **Gestione Memoria RAM (Single-Model Constraint & JNI Release):**
  * Un solo modello caricato in memoria C++/JNI alla volta: `release()` libera il precedente prima di un cambio (Issue #15).
  * Il modello resta in memoria per 2 minuti dopo l'ultima trascrizione, così i vocali successivi partono subito. Viene liberato prima se il sistema chiede memoria.

*Per la specifica dell'integrazione JNI e calcolo RAM, fare riferimento a [sherpa_onnx_implementation_specs.md](specs/sherpa_onnx_implementation_specs.md).*

---

## 2.3. Trascrizione in Background (`TranscriptionService`)
* **Chi fa il lavoro:** `TranscriptionSession` (una per processo, in `core/session`) tiene la coda delle richieste e le esegue una alla volta. Foglio e servizio osservano lo stesso stato. Una richiesta fallita si può ripetere (`retry`) finché il suo audio esiste.
* **Ruolo del servizio:** `TranscriptionService` tiene il processo in primo piano finché c'è lavoro e mostra la notifica. Non ha uno stato proprio.
* **Service Type:** `mediaProcessing` da Android 15, `dataSync` prima.
* **Notifica di Sistema:**
  * Durante il lavoro: "Trascrizione in corso", percentuale e pulsante "Annulla" (`ACTION_CANCEL`, Issue #12).
  * Alla fine: il testo e l'azione "Apri". Se il risultato è già stato visto nel foglio, la notifica non compare. Nella schermata di blocco il testo non si vede, e la notifica non passa agli altri dispositivi (`setLocalOnly`). Da Impostazioni si può togliere il testo (`NotificationText`).
  * Con più vocali e il foglio chiuso, la notifica finale riguarda solo l'ultimo.
  * Il permesso per le notifiche si chiede una volta sola, quando serve: al primo download di un modello o dal foglio (`NotificationPermission`).
* **Scollegamento dalla UI:** se il foglio viene chiuso, la trascrizione continua.

---

## 2.4. Interfaccia Utente (Jetpack Compose & Material 3)
* **Theme:** Dynamic Colors (Material You) + AMOLED Dark Mode (Issue #18). Senza colori dinamici la palette parte dal verde del logo. Tema e colori scelti nelle impostazioni stanno in `Appearance`; da Android 12 il tema viene comunicato anche al sistema (`setApplicationNightMode`), che lo applica dall'avvio.
* **Activity:** `TransparentShareActivity` (tema `Theme.TLDL.Transparent`).
* **Componenti UI principale:** `ModalBottomSheet` con:
  * Uno stato per ogni momento (`SheetUiState`): attesa, preparazione, trascrizione, testo, nessun parlato, nessun modello, errore, annullata.
  * Pulsanti d'azione rapida: *Copia*, *Condividi*, player dell'audio originale (Issue #11), che si ferma quando il foglio non è più visibile, si staccano le cuffie o parte un altro audio (`PlaybackInterruptions`).
  * Con più vocali: posizione, riepilogo, frecce e "Annulla tutti" (`ShareBatch`, #146).
  * Senza un modello: "Scegli modello" apre le impostazioni e al ritorno la trascrizione parte da sola.

---

## 2.5. Storage & Privacy Layer (`HistoryRepository`)
* **Default (RAM Cache):** `HistoryRepository` conserva i testi trascritti solo in RAM finché il processo resta in vita. Attivando la cronologia vengono salvati.
* **Opt-In (Local History):**
  * Interruttore nelle Impostazioni: "Salva la cronologia". Disattivandolo si sceglie se eliminare le trascrizioni salvate o tenerle da parte.
  * Se abilitato, i dati vengono persistiti in `AppDatabase` (Room) cifrato con **SQLCipher** / **Encrypted DB** tramite chiavi gestite dall'**Android KeyStore (AES-256)** (Issue #8).
  * Zero invio di dati all'esterno; zero analytics.
* **Chiave del database (#124):** la passphrase SQLCipher (32 byte casuali) è salvata in `tldl_keystore_prefs`, cifrata AES-GCM con una chiave dell'Android KeyStore (`DatabaseKeyManager`, `AndroidKeyStoreCipher`). Non viene mai usata una passphrase che non sia stata salvata, e l'apertura ha tre esiti espliciti:
  * **disponibile**: il database si apre;
  * **non disponibile**: il KeyStore ha un errore temporaneo, oppure il database non si legge o non si aggiorna. Non viene cancellato nulla, la UI mostra "Cronologia non disponibile" con "Riprova", e le nuove trascrizioni restano in RAM;
  * **chiave persa**: chiave invalidata o assente, passphrase corrotta, oppure database presente senza passphrase dopo un ripristino. Nulla viene cancellato finché l'utente non sceglie "Ricomincia da zero", che elimina database, passphrase e chiave. Se manca la chiave ma non esiste ancora un database, non c'è nulla da perdere e se ne crea uno nuovo.
* **Backup:** `allowBackup="false"` esclude il backup cloud. `data_extraction_rules.xml` (Android 12+) e `backup_rules.xml` escludono comunque, sia dal cloud sia dal trasferimento tra dispositivi, il database e `tldl_keystore_prefs.xml`. La chiave del KeyStore non lascia mai il telefono, quindi una copia del database sarebbe illeggibile: la cronologia cifrata resta sul telefono che l'ha creata.

---

## 2.6. Pre-Processing VAD & Post-Processing Formattazione
* **VAD Trimming:** Silero VAD (`silero_vad.onnx` negli asset) filtra il silenzio e raggruppa il parlato in blocchi da al massimo 28 s prima dell'elaborazione STT (#157).
* **Text Formatting:** cleaner a regole opzionale (`TextCleaner`) che toglie le esitazioni e sistema spazi e maiuscole, solo con la lingua impostata su italiano (`canCleanText`). I modelli di punteggiatura e SmolLM sono stati ritirati (#132, #133).

*Per la specifica completa dei moduli VAD e formattazione, fare riferimento a [vad_postprocessing_specs.md](specs/vad_postprocessing_specs.md).*

---

## 2.7. Download dei modelli (`ModelDownloadWorker`)
* **Un lavoro WorkManager per modello**, unico (`KEEP`): chiederlo di nuovo non fa ripartire un download in corso, e l'avanzamento si vede anche dopo aver riaperto l'app.
* **Ripresa (#136):** ogni file si scarica in un `.tmp` e riprende con una richiesta HTTP `Range`. Compare con il suo nome solo quando è completo e la sua impronta SHA-256 è quella del catalogo; altrimenti si elimina. Se la rete o il server falliscono si riprova, fino a 6 tentativi con attese crescenti.
* **Rete:** senza Wi-Fi l'app chiede conferma e mostra il peso del modello. Un download avviato con il Wi-Fi non passa ai dati mobili: aspetta che il Wi-Fi torni.
* **Annullamento:** ferma il lavoro ed elimina i file parziali.

---

## 3. Guida allo Sviluppo e Contributi

Per la configurazione del campo di lavoro locale, l'esecuzione della suite di test unitari e le linee guida per le Pull Request, fare riferimento a [contributing.md](contributing.md).
