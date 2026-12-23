# Informativa sulla privacy di Detta

**Ultimo aggiornamento:** 23 dicembre 2026

Questa informativa descrive come l'app **Detta** (dettatura offline per Android) tratta i dati. Si applica a entrambe le versioni:

- versione GitHub, nome pacchetto `com.detta.app`, scaricata da https://github.com/truesformis/detta/releases;
- versione Google Play, nome pacchetto `com.detta.app.play`, distribuita da Google Play.

> **Da completare prima della pubblicazione:** sostituire `[[NOME E COGNOME]]` e `[[EMAIL]]` con i dati reali del titolare del trattamento. Questa è un'informativa tipo, da far verificare a un consulente prima di pubblicarla.

## 1. Titolare del trattamento

`[[NOME E COGNOME]]` — contatto privacy: `[[EMAIL]]`.

Detta è un progetto open source senza account, senza server propri, senza pubblicità e senza strumenti di analisi.

## 2. Dati trattati e dove restano

Tutti i dati prodotti dall'app restano nella memoria privata del telefono. L'app non li invia a nessun server dell'autore.

- **Audio del microfono.** La voce viene registrata solo mentre la dettatura è attiva e viene elaborata in memoria per produrre il testo. Non viene salvata su disco e non viene inviata a nessuno.
- **Testi trascritti.** Il testo prodotto dal modello viene inserito nel campo attivo dell'app in cui stai scrivendo (o copiato negli appunti se non c'è un campo). Le ultime 200 trascrizioni restano nella cronologia dell'app (`history.json` nella cartella privata dell'app), con testo, data e durata. Puoi eliminare ogni voce dalla scheda Cronologia.
- **Ultima trascrizione per la diagnostica.** L'ultimo testo grezzo del modello e il testo dopo la pulizia restano in un file locale (`last_transcription.txt`), sovrascritto a ogni dettatura. Si possono vedere e cancellare da **Impostazioni → Informazioni → Diagnostica: ultima trascrizione**.
- **Diagnostica.** In caso di errore l'app salva in locale l'ultimo errore, l'ultimo errore gestito e un registro degli eventi della bolla (ultimi ~80 eventi). Questi dati si vedono solo nell'app, da **Impostazioni → Informazioni**, e si cancellano da lì con «Elimina» (o cancellando i dati dell'app). Non vengono inviati automaticamente.
- **Impostazioni.** Modello scelto, lingua, tema, dizionario personale, filtro app e altre preferenze sono salvati sul telefono (`SharedPreferences`, file `detta_prefs`).
- **Appunti.** Per inserire il testo, l'app lo scrive negli appunti, lo incolla nel campo attivo e ripristina il contenuto precedente dopo circa 2,5 secondi se non è cambiato. Se non c'è un campo attivo, il testo resta negli appunti.
- **Consenso Accessibilità.** La data e l'ora del consenso all'uso del servizio di Accessibilità sono salvate nelle preferenze locali.

I dati non vengono condivisi, venduti o comunicati a terzi. Non vengono usati per pubblicità o profilazione.

## 3. Connessioni a Internet

L'app usa Internet solo per questi scopi:

- **Download dei modelli vocali da Hugging Face** (entrambe le versioni). Quando scegli un modello, l'app scarica i file da `huggingface.co` (repository `csukuangfj/...`) e ne verifica dimensione e SHA-256. Come in qualsiasi richiesta web, Hugging Face riceve l'indirizzo IP, l'identificativo tecnico del client (user agent) e la data e ora della richiesta. Hugging Face tratta questi dati secondo la propria informativa: https://huggingface.co/privacy.
- **Controllo degli aggiornamenti su GitHub** (solo versione GitHub). Se gli aggiornamenti automatici sono attivi, all'avvio e al massimo ogni 6 ore l'app chiede a `api.github.com` qual è l'ultima release e può scaricare l'APK da `github.com`. GitHub riceve indirizzo IP, user agent e data e ora della richiesta. Informativa di GitHub: https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement. Nella versione Google Play questo controllo non esiste: gli aggiornamenti arrivano da Google Play.

Non ci sono altri server contattati dall'app: niente analytics, niente pubblicità, niente crash reporting online.

## 4. Permessi e servizio di Accessibilità

- **Microfono:** per registrare la tua voce durante la dettatura.
- **Sovrapposizione (visualizza sopra altre app):** per mostrare la bolla di dettatura.
- **Accessibilità:** per inserire il testo nel campo attivo e mostrare la bolla solo dove serve. In dettaglio, il servizio di Accessibilità:
  - legge il nome del pacchetto dell'app in primo piano e la presenza di un campo di testo modificabile (tipo di campo e posizione sullo schermo), per mostrare la bolla solo con un campo attivo e rispettare il filtro app;
  - inserisce il testo dettato nel campo attivo, al cursore, tramite incolla;
  - se il campo rifiuta l'incolla, legge il testo già presente nel campo attivo e la posizione del cursore per riscriverlo con il testo dettato; questo non avviene nei campi password;
  - non legge il contenuto dello schermo, non legge le password e non invia dati.
- **Notifiche:** per lo stato di download e di dettatura e per l'avviso di nuove versioni (solo versione GitHub).
- **Altri permessi tecnici:** Internet, stato della rete, servizi in primo piano, vibrazione. Solo nella versione GitHub: installazione di app sconosciute (`REQUEST_INSTALL_PACKAGES`), per installare gli aggiornamenti scaricati dopo la conferma di Android.

Il servizio di Accessibilità si attiva solo dopo un avviso chiaro nell'app e un consenso esplicito; si può disattivare in qualsiasi momento da **Impostazioni Android → Accessibilità**. Senza Accessibilità la dettatura funziona ancora, ma il testo viene copiato negli appunti invece di essere inserito nel campo.

## 5. Conservazione e cancellazione

I dati restano sul telefono finché non li cancelli. Puoi:

- eliminare singole trascrizioni dalla scheda **Cronologia**;
- cancellare l'ultima trascrizione e la diagnostica da **Impostazioni → Informazioni**;
- cancellare tutti i dati dell'app da **Impostazioni Android → App → Detta → Spazio di archiviazione → Cancella dati** (spariscono anche impostazioni, cronologia e modelli scaricati);
- disinstallare l'app.

L'autore non riceve né conserva questi dati e quindi non può accedervi né cancellarli al posto tuo.

## 6. Minori

L'app non è rivolta a minori di 14 anni e non raccoglie consapevolmente dati personali di minori.

## 7. Diritti dell'interessato

Se ritieni che l'autore tratti dati personali che ti riguardano, puoi esercitare i diritti previsti dagli articoli 15-22 del Regolamento (UE) 2016/679 (accesso, rettifica, cancellazione, limitazione, portabilità, opposizione) scrivendo a `[[EMAIL]]`. Puoi anche proporre reclamo al Garante per la protezione dei dati personali (https://www.garanteprivacy.it).

## 8. Modifiche

Le modifiche a questa informativa saranno pubblicate in questa pagina, con la data di aggiornamento in alto. In caso di modifiche importanti l'app lo segnalerà nella schermata informativa.
