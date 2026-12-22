# Detta — dettatura offline per Android

Detta porta su Android l'idea di [Handy](https://handy.computer): tieni premuto un pulsante, parla, e il testo compare nel campo in cui stai scrivendo. Tutto avviene sul telefono: nessun cloud, nessun account.

> Detta è un progetto indipendente, ispirato a Handy. Non usa il nome, il logo o gli asset di Handy e non è affiliato al progetto Handy.

## APK pronto

`dist/detta.apk` (circa 43 MB, solo `arm64-v8a`, Android 8.0+). La versione corrente è la **0.3.0**.

Dalla 0.3.0 è una build **release** (non debuggable), firmata con una chiave privata propria (`keystore/detta-release.p12`, tenuta solo in locale): va bene per uso personale, ma non basta a evitare il blocco di Play Protect descritto sotto.

> **Firma cambiata nella 0.3.0**: se hai installato la 0.2.9 o una versione precedente (firmate con la chiave di debug), Android non lascia installare la 0.3.0 sopra. Disinstalla prima Detta: si perdono cronologia, impostazioni e modelli scaricati (da riscaricare). Dalla 0.3.0 in poi gli aggiornamenti in-app funzionano come prima, con la stessa chiave.
>
> Per attivare l'Accessibilità su Android 13 o successivo può servire prima Impostazioni Android → App → Detta → ⋮ → «Consenti impostazioni con restrizioni».

### Se Play Protect blocca l'installazione

Detta dichiara un servizio di Accessibilità (serve per inserire il testo nel campo attivo). In alcuni Paesi Play Protect blocca all'installazione le app scaricate da browser, app di messaggi o file manager che dichiarano l'Accessibilità: compare «Questa app può richiedere l'accesso a dati sensibili…» con il solo pulsante «Ho capito». Non dipende dalla firma (la build release non lo evita) e non c'è un'impostazione del telefono che lo aggiri. Google indica come unica strada l'[appello Play Protect](https://support.google.com/googleplay/android-developer/contact/protectappeals) per il sviluppatore (nessuna garanzia di esito).

Per installare Detta si può usare `adb`, che non passa da quella verifica e lascia Play Protect attivo:

1. Sul telefono: Impostazioni → Informazioni sul telefono → tocca 7 volte «Numero build»; poi Opzioni sviluppatore → attiva «Debug USB».
2. Collega il telefono al PC con il cavo e accetta «Consenti debug USB».
3. Dal PC: `adb install dist/detta.apk`. Se c'è ancora la 0.2.9 o precedenti (firma diversa), prima `adb uninstall com.detta.app`: si perdono cronologia, impostazioni e modelli.
4. Gli aggiornamenti in-app si installano tramite Android (`PackageInstaller`), senza browser; l'effetto di Play Protect su questo percorso non è stato provato. Se anche l'aggiornamento in-app viene bloccato, ripeti `adb install -r dist/detta.apk`.

In alternativa le installazioni da Google Play (per esempio il canale di test interno) non passano da questo blocco, ma richiedono un account Play Console.

### Installare sul telefono (una sola volta)

1. Copia `dist/detta.apk` sul telefono (cavo USB, Google Drive, ecc.).
2. Aprilo dal telefono e consenti l'installazione da questa origine, se richiesto.
   In alternativa, con il telefono collegato e il debug USB attivo:
   ```bash
   adb install dist/detta.apk
   ```

Dalla 0.2.0 gli aggiornamenti successivi arrivano direttamente nell'app (vedi sotto): non serve più trasferire l'APK a mano. Link diretto all'ultima versione: https://github.com/truesformis/detta/releases/latest/download/detta-0.3.0.apk

### Aggiornamenti in-app

Le versioni sono pubblicate su GitHub Releases: https://github.com/truesformis/detta/releases

- All'avvio (e al massimo ogni 6 ore) Detta controlla `releases/latest` e, se c'è una versione più recente, mostra una notifica e la segnala in **Impostazioni → Aggiornamenti**.
- Da lì: **Scarica e installa**. L'APK viene scaricato in `files/updates/`, verificato (dimensione e SHA-256) e passato a `PackageInstaller`. Android chiede sempre la conferma dell'utente ("Update").
- La prima volta Android chiede di consentire "Installa app sconosciute" per Detta; l'app apre la schermata giusta.
- Gli aggiornamenti mantengono dati e modelli (stessa chiave di firma).
- Il controllo automatico si può spegnere in Impostazioni → Aggiornamenti.
- Per pubblicare una nuova versione: aumentare `versionCode`/`versionName` in `app/build.gradle.kts`, compilare la release (`./gradlew assembleRelease`), copiarla in `dist/detta.apk`, creare una release GitHub con tag `vX.Y.Z` e allegare l'APK (`detta-X.Y.Z.apk`).

### Primo avvio

L'app mostra una configurazione in 3 passi:

1. **Benvenuto**.
2. **Permessi**: microfono, sovrapposizione (bolla flottante), accessibilità (inserimento del testo) e notifiche. Puoi anche saltarli e concederli dopo: la Home mostra la lista di controllo.
3. **Modello vocale**: scarica Parakeet V3 (~672 MB, consigliato) oppure Whisper Base (~161 MB). Il download parte da Hugging Face e richiede internet solo la prima volta.

### Come si usa

- **Home**: dalla 0.2.5 non ha più microfono né campo di prova; dalla 0.2.7 non ha più il titolo, la frase introduttiva e la riga su Handy. Mostra il riquadro con le tue statistiche (parole dettate, dettature, tempo registrato, media parole per dettatura), calcolate dalla cronologia salvata sul telefono, con un collegamento a Cronologia; sotto, la lista di controllo "Per iniziare" per i permessi e il modello. La dettatura si usa dalle altre app, con la bolla o il riquadro rapido.
- **Bolla flottante**: un pulsante sopra le altre app (trascinabile, tocco o pressione prolungata). Compare solo quando tocchi un campo di testo modificabile (serve Accessibilità attiva; senza, o con "Solo con campo di testo attivo" disattivato, resta sempre visibile). Il testo viene inserito nel campo attivo, oppure copiato negli appunti. Dalla 0.2.6 è un cerchio antracite semitrasparente da 44 dp con icona chiara (nessun giallo né bordo acceso): dopo 3,5 s senza tocchi si attenua al 45%, torna pieno al tocco e resta pieno durante registrazione e trascrizione. Toccandola si espande in una capsula con indicatore rosso, timer, onda, ✕ annulla e cerchio rosso ■ ferma; a trascrizione riuscita mostra per 1,4 s ✓ verde con "Testo inserito" (o "Copiato negli appunti") e torna bolla. La posizione scelta trascinando viene ricordata; se non è mai stata spostata parte a destra, sopra la tastiera, evitando il campo di testo attivo quando Accessibilità ne conosce i limiti. Dalla 0.2.7 la chiusura della capsula è fluida: il contenuto sfuma mentre la capsula si accorcia fino alla bolla, senza salti di posizione. Dalla 0.2.7 il colore di onda e avanzamento segue il colore principale dell'app scelto in Impostazioni → Tema → Colore dell'app.
- **Riquadro rapido**: aggiungi "Detta" alle impostazioni rapide di Android per avviare e fermare la dettatura da qualsiasi app.
- **Cronologia**: le ultime 200 trascrizioni restano sul telefono, con copia ed eliminazione.
- **App con la bolla** (dalla 0.3.0, Impostazioni → Bolla e feedback → App con la bolla): scegli se mostrare la bolla in tutte le app, solo in alcune app selezionate o in tutte tranne quelle selezionate. L'elenco è quello delle app con icona nell'avvio. Il filtro usa l'app in primo piano rilevata da Accessibilità: se l'Accessibilità non è collegata la bolla non può sapere dove si trova e resta visibile come prima. Se una dettatura è già in corso in un'app esclusa (per esempio avviata dal riquadro rapido), il controllo resta visibile per poterla fermare.
- **Modelli**: scarica, cambia ed elimina i modelli vocali; i download si riprendono da dove si erano fermati.
- **Mani libere** (dalla 0.3.0, attiva di default, Impostazioni → Dettatura): dopo che hai parlato, se fai silenzio per circa 2 secondi la registrazione si ferma da sola e passa alla trascrizione. Se non parli mai, resta in ascolto finché non fermi tu (o fino al limite di 3 minuti). Si può spegnere con l'interruttore «Mani libere (fermata automatica)».
- **Punteggiatura vocale** (dalla 0.3.0, spenta di default, Impostazioni → Dettatura): trasforma i comandi dettati in segni: «virgola» → `,`, «punto» → `.`, «punto interrogativo» → `?`, «punto esclamativo» → `!`, «due punti» → `:`, «punto e virgola» → `;`, «a capo» → nuova riga, «punto e a capo» → punto e nuova riga. Parole come «il punto», «un punto debole», «una virgola», «il capo» restano parole normali. Funziona anche con «Ripulisci il testo» spento.
- **Dizionario personale** (dalla 0.3.0, Impostazioni → Dettatura → Dizionario personale): aggiungi nomi e parole (per esempio «Marco», «GitHub»). La pulizia del testo e la punteggiatura vocale non li cambiano e li scrivono come li hai inseriti.
- **Pulizia del testo** (attiva di default, Impostazioni → Dettatura): toglie riempitivi ("ehm", "em", "uhm", "cioè", "praticamente"), ripetizioni da balbettio e risolve le autocorrezioni parlate. Dalla 0.2.4 riconosce molte più formule naturali: "sabato, no, domenica", "sabato no domenica", "sabato, aspetta, domenica", "sabato, aspetta un attimo, domenica", "sabato, anzi domenica", "sabato, anzi no scusa domenica", "sabato, anzi no, domenica", "sabato, o meglio domenica", "sabato, meglio domenica", "sabato, intendo domenica", "sabato, mi sono sbagliato, domenica", "sabato, ops, domenica", "sabato, cioè no, domenica", anche tra due frasi ("... sabato. No, domenica.") e con più marcatori di seguito ("scusa, no, aspetta"); riconosce anche "non sabato, ma domenica" (e "bensì", "invece", "piuttosto") e "non a Roma, anzi a Milano". Sistema articoli, preposizioni e genere quando sostituisce ("questo sabato, no, domenica" → "questa domenica"; "il sabato, no, domenica" → "la domenica"; "sabato prossimo, no, domenica" → "domenica prossima"; "dieci euro, anzi venti" → "venti euro") e lascia stare il testo normale ("Cosa fai?", "Non intendo venire", "Non mi piace, anzi lo odio", "Non solo il mare, ma anche la montagna"). Restano riconosciuti "no scusa", "scusami", "scusi", "pardon", "perdona", "mi correggo", "intendevo", "volevo dire", "no aspetta", i modi in cui i modelli trascrivono male "scusa" ("Cusa? No", "cosa? no") e la punteggiatura tra le parole ("scusa, no. Domenica.").
- **Tema** (dalla 0.2.7, Impostazioni → Tema → Colore dell'app): il colore principale dell'app è rosa di base; si può scegliere tra Rosa, Lavanda, Menta, Azzurro, Giallo, Pesca, Corallo e Lime. La scelta ricolora logo, chip, badge, bordi di selezione, indicatori, pulsanti tonali, interruttori e link (in tema chiaro e scuro) e viene ricordata. Dalla 0.2.8 la frase "Ispirata a Handy" è stata tolta anche dalla schermata di benvenuto e da Impostazioni → Informazioni; dalla 0.2.9 non compare più nemmeno nel sottotitolo del filtro del silenzio (VAD).
- **Impostazioni**: dettatura (modello, lingua, attivazione, pulizia, VAD), tema, bolla e feedback, permessi, aggiornamenti, informazioni, diagnostica.
- **Diagnostica** (Impostazioni → Informazioni, dalla 0.2.1): "ultimo errore", "ultima trascrizione" (testo grezzo del modello e testo pulito) e "stato della bolla" (Accessibilità collegata, campo di testo selezionato, servizio bolla) con pulsante Copia. Dalla 0.2.3 "stato della bolla" mostra anche lo stato della dettatura e gli ultimi eventi della bolla (tocchi, cambi di stato, campo di testo). Se l'app si chiude in modo imprevisto, al riavvio compare un avviso con "Copia dettagli".
- **Bolla con la tastiera aperta**: dalla 0.2.6 il controllo resta dove si trova la bolla (o in alto a destra, sopra la tastiera, se non è mai stato spostato) e si espande in capsula senza finestre separate in cima allo schermo; ■ ferma e trascrive, ✕ annulla. ✕ annulla anche durante la trascrizione ("Trascrivo…") e la bolla non resta bloccata. Rispetta i margini dello schermo, le system bar e la posizione in orizzontale.
- **Stabilità del servizio di registrazione** (dalla 0.2.5): risolto il crash `ForegroundServiceDidNotStartInTimeException` che poteva capitare se la registrazione veniva fermata/annullata mentre il servizio stava ancora partendo. Ora il servizio chiama sempre `startForeground()` come prima istruzione e non viene più fermato con `stopService()` dall'esterno; lo stesso schema è stato applicato ai servizi della bolla e dei download.

## Modelli disponibili

| Modello | Dimensioni | Note |
| --- | --- | --- |
| Parakeet V3 (NVIDIA) | ~672 MB | Consigliato. Veloce e preciso, 25 lingue europee, lingua rilevata da solo. |
| Whisper Base (OpenAI) | ~161 MB | Multilingue, lingua automatica o a scelta. |
| Whisper Tiny (OpenAI) | ~104 MB | Il più leggero. |
| Whisper Small (OpenAI) | ~375 MB | Il più preciso della selezione, più lento. |

I file sono versioni int8 per sherpa-onnx, scaricate da Hugging Face (`csukuangfj/...`) con revisione e dimensione fissate: il download verifica ogni byte.

## Come funziona

```
Microfono (16 kHz mono)
   └─> Silero VAD (opzionale: taglia il silenzio)
          └─> sherpa-onnx OfflineRecognizer (Parakeet o Whisper, in locale)
                 └─> testo
                      ├─> Accessibilità: ACTION_PASTE nel campo attivo (o ACTION_SET_TEXT)
                      ├─> Cronologia (+ statistiche in Home)
                      ├─> Conferma breve nella capsula ("Testo inserito")
                      └─> Appunti, se non c'è un campo o il servizio manca
```

- **Linguaggio**: Kotlin, Views/XML, Material 3, coroutine e `StateFlow`. Nessun framework multipiattaforma.
- **Motore**: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4 (AAR ufficiale, `app/libs/`), con le sue librerie native `arm64-v8a` (ONNX Runtime + sherpa-onnx).
- **Servizi in primo piano**: registrazione (`microphone`), bolla e pillola (`specialUse`), download (`dataSync`).
- **Accessibilità**: `DictationAccessibilityService` rileva il campo modificabile attivo e inserisce il testo; non legge contenuti e non invia dati.
- **Dati**: solo in memoria locale (`SharedPreferences`, JSON in `filesDir`). Le uniche connessioni di rete sono il download dei modelli (Hugging Face) e il controllo degli aggiornamenti (GitHub Releases); la voce non lascia mai il telefono.
- **Test**: `app/src/test/java/com/detta/app/asr/TextCleanerTest.kt` (pulizia del testo, punteggiatura vocale, dizionario personale e confronto versioni; 22 test), eseguibili con `./gradlew testDebugUnitTest`.

## Compilare

Requisiti:

- JDK 17
- Android SDK con `platforms;android-35` e `build-tools;35.0.0`
- `local.properties` con `sdk.dir=/percorso/dell/sdk` (oppure variabile `ANDROID_HOME`)

Per la build **release** (quella pubblicata) serve la chiave di firma: nella radice, `keystore.properties` con `storeFile=keystore/detta-release.p12`, `storeType=PKCS12`, `storePassword=...`, `keyAlias=detta`, `keyPassword=...`. Il file e la cartella `keystore/` restano solo in locale e non vanno condivisi; senza di essi la build release esce non firmata.

```bash
./gradlew assembleRelease
```

L'APK esce in `app/build/outputs/apk/release/app-release.apk` (firmato con la chiave release). Per lo sviluppo resta `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`.
Il wrapper Gradle usa Gradle 8.9; AGP 8.7.3; Kotlin 2.0.21; `minSdk 26`, `targetSdk 35`; solo `arm64-v8a`.

## Struttura del progetto

```
app/src/main/java/com/detta/app/
  DettaApp.kt                  Application: canali di notifica, init dei singleton
  MainActivity.kt              Schede Home / Modelli / Cronologia / Impostazioni + onboarding
  asr/ModelCatalog.kt          Catalogo modelli (file, URL, dimensioni, revisione)
  asr/ModelRepository.kt       Download con ripresa (HTTP Range), installazione, spazio
  asr/SpeechEngine.kt          sherpa-onnx: recognizer, Silero VAD, caricamento modelli
  asr/TextCleaner.kt           Pulizia della trascrizione (riempitivi, ripetizioni, autocorrezioni)
  util/CrashLog.kt             Diagnostica locale: ultimo errore, ultima trascrizione (grezzo/pulito), registro eventi bolla
  audio/AudioRecorder.kt       AudioRecord 16 kHz mono -> FloatArray
  service/DictationController.kt          Stato e logica della dettatura (singleton)
  service/RecordingService.kt             FGS microfono
  service/FloatingBubbleService.kt        Bolla flottante + pillola di registrazione
  service/DictationAccessibilityService.kt Inserimento del testo nel campo attivo
  service/DictationTileService.kt         Riquadro rapido
  service/ModelDownloadService.kt         FGS download modelli
  update/UpdateManager.kt                 Controllo release GitHub, download e installazione APK
  update/UpdateInstallReceiver.kt         Esito della sessione PackageInstaller
  ui/                          Fragment, adapter, WaveformView
  util/Ui.kt                   Permessi, appunti, formattazione
app/src/main/assets/vad/silero_vad.onnx
app/src/main/res/              Layout, temi chiaro/scuro, font Space Grotesk, icone
docs/ANALISI-HANDY.md          Studio del sito e del repository Handy
dist/detta.apk               APK release firmato
keystore/detta-release.p12   chiave di firma release (locale, non condivisa)
```

## Crediti e licenza

- Ispirato a **Handy** di CJ Pais (MIT), https://handy.computer — il marchio Handy non è open source e non viene usato qui.
- **sherpa-onnx** (Apache-2.0) e **Silero VAD** (MIT).
- Modelli **Whisper** di OpenAI e **Parakeet** di NVIDIA (licenze dei rispettivi autori).
- Font **Space Grotesk** (SIL Open Font License).

Vedi `docs/ANALISI-HANDY.md` per lo studio di Handy e la mappa delle scelte fatte.
