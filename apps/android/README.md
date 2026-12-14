# Spendy Android

Client Android nativo di Spendy (DC-102…106), **release 0.13.0**. Due modalità: server (`/api/v1/` con token per dispositivo) e archivio locale standalone con SQLCipher e biometria. Conti, movimenti, categorie/tag, grafici, ricerca, salvadanai, investimenti, automazioni, cestino/undo, import/export, migrazione in sostituzione, profilo, impostazioni, dispositivi e pairing QR. I **gruppi** sono disponibili in **beta** solo in modalità server.

## Requisiti

- JDK 17
- Android SDK 35 (compileSdk 35)
- Android 12+ (minSdk 31)
- Gradle wrapper incluso (`./gradlew`)

## Build

```bash
export ANDROID_HOME=/percorso/Android/Sdk
./gradlew :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

Verifiche:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug
```

## Release 0.13.0

- **Sicurezza e sessione:** logout con revoca del token sul server; blocco biometrico dopo almeno 60 secondi in background in modalità locale; token Bearer inviato solo all'origin del profilo attivo; gestione esplicita di sessione scaduta/token revocato e revoca del dispositivo corrente; cambio indirizzo server azzera il check precedente; profili identificati per `origin + user.id`. HTTP resta consentito ovunque con avviso più forte (decisione utente DC-132).
- **Archivio locale e migrazioni:** import CSV e ripristino archivio in transazione unica con validazione manifest/SHA-256, saldi e riferimenti; migrazione server↔locale con download e validazione preliminare, mapping per UUID e conferma esplicita; operazioni di investimento e dividendi migrati con la regola due valori su tre; Room 9 con `closingTransactionUuid` e ripristino del salvataggio di chiusura; vincolo dei saldi mai negativi anche in locale; automazioni allineate (anchor day, avvisi, notifiche puntuali); paginazione completa dei movimenti e ricerca senza N+1.
- **UI:** ricarica di Home e tab al ritorno/cambio pagina; conferme per cestino e purge; filtri Movimenti con debounce e richieste protette; errori separati tra caricamento e azioni, mostrati nei dialoghi; stato dei form conservato alla rotazione; picker dei conti solo attivi; grafici gestiti anche con errori o un solo punto; gruppi con errori parziali visibili, elenco completo, polling pairing e aggiornamento in background; aggiornamento di versione ignorabile solo per la sessione con il tasto Indietro; vari rilievi di accessibilità e pulizia (pulsante indietro, onboarding scrollabile, cambio password, dialoghi gruppo, revoca inviti).
- **Prestazioni e pulizia:** ridotte le richieste per la lista gruppi, rimossi `AddMovementDialog` e il fallback distruttivo delle migrazioni Room, eliminate chiamate `/me` duplicate e ricalcoli in ricomposizione.
- **Verifiche:** **141 test unitari** verdi, `lintDebug` senza errori, `assembleDebug`/`assembleRelease`; APK `Spendy-0.13.0.apk` (`versionCode 24`) firmata con la stessa chiave della `0.12.2`. Nessuna prova su device/emulatore in questa sessione.

## Release 0.12.0

- **Gruppi (beta):** nuova voce **Gruppi (beta)** nel menu dell'avatar, visibile solo in modalità server. Elenco gruppi con inviti e notifiche, creazione gruppo, dettaglio a tab **Bacheca / Saldi / Cassa / Membri**.
- **Bacheca:** spese, pareggiamenti e richieste di cassa; accettazione/rifiuto delle proprie quote; approvazione di spese e richieste per gli admin; eliminazione delle spese non bloccate.
- **Saldi:** saldo netto personale, debiti pairwise e saldi per membro; creazione di un pareggiamento.
- **Cassa:** conti di gruppo, ricarica dal conto personale, richieste di prelievo/rimborso, approvazione/rifiuto e archiviazione dei conti.
- **Membri:** inviti, cambio ruolo, rimozione, trasferimento dell'admin permanente e uscita dal gruppo.
- **Nuova spesa:** pagamento da conto personale o cassa del gruppo; divisione **equalitaria** con anteprima delle quote. Le divisioni a importo/percentuale restano sul web in questa beta.
- **Limiti dichiarati della beta Android:** niente trasferimenti tra conti di gruppo, modifica/eliminazione dei conti oltre l'archiviazione, rimborso parziale contestato con importo, cambio del conto personale nel gruppo, storico movimenti della cassa e gruppi in archivio locale.
- **Verifiche:** **74 test unitari** (6 nuovi su ripartizione e parsing dei gruppi), `lintDebug` **0 errori**, `assembleDebug`/`assembleRelease`; APK `Spendy-0.12.0.apk` (`versionCode 21`) firmata con la stessa chiave della `0.11.2`. Nessuna prova su device/emulatore in questa sessione.

## Release 0.11.2

- **Investimenti:** le operazioni si possono **modificare** anche dall'app, con il dialog precompilato; nel registro Movimenti compaiono in sola lettura con il nome della posizione e non offrono azioni non valide.
- **Cestino:** ripristino dei salvadanai senza duplicare il saldo residuo, controlli sui saldi non negativi e pulizia del cestino senza blocchi.
- **Verifiche:** 31 test unitari, `lintDebug` 0 errori, `assembleDebug`/`assembleRelease`; APK firmata con la stessa chiave della `0.11.1` (`versionCode 20`).

## Release 0.11.1

- **Conti:** il mazzo è **circolare**: dopo l'ultima carta si riparte dalla prima e scendendo dalla prima si arriva all'ultima, con lo stesso gesto e la stessa coreografia.
- **Barra inferiore:** contenuti e FAB riservano `72 dp + inset di navigazione di sistema`; il «+» delle tab resta sopra la barra anche con la navigazione a tre pulsanti.
- **Verifiche:** 68 test unitari, `lintDebug` 0 errori, `assembleDebug`/`assembleRelease`; APK firmata con la stessa chiave della `0.11.0` (`versionCode 19`).

## Struttura

- `data/remote/` — Retrofit, API `/api/v1/`, token Bearer.
- `data/local/` — Room + SQLCipher, chiave nel Keystore tramite `EncryptedSharedPreferences`.
- `data/` — repository server/locale e sessione.
- `ui/onboarding/` — scelta server o archivio locale.
- `ui/server/` — URL, health check, conferma HTTP privato, login.
- `ui/local/` — creazione profilo locale e blocco biometrico.
- `ui/main/` — bottom bar e dashboard in sola lettura.
- `ui/theme/` — token Spendy, Inter, tema Sistema/Scuro/Chiaro.

## Stato Q3 (con limiti)

- Conti: lista, creazione, modifica, archiviazione ed eliminazione (in locale bloccata se il conto ha movimenti).
- Movimenti: lista, creazione di spesa/entrata/trasferimento, modifica, eliminazione, filtri per tipo, conto, categoria, tag, date, importo e testo.
- Categorie e tag: lista, creazione, rinomina ed eliminazione.
- Dashboard: tre grafici (saldo/patrimonio, entrate/uscite, spese per categoria) e ricerca globale.
- Mancano: prova su device/emulatore e parità formale locale↔server; la dashboard locale è approssimata agli ultimi 30 giorni.

## Stato Q4 (con limiti)

- Salvadanai: lista, creazione con conto di appoggio, rinomina, eliminazione (in locale trasferisce il residuo al conto di appoggio), versamento e prelievo.
- Investimenti: portafoglio con costo/valore/plusvalenze/dividendi e fonte, posizioni con quantità e costo, creazione con apertura facoltativa (due valori su tre), dettaglio con operazioni, acquisto/vendita/dividendo con due valori su tre, eliminazione operazioni, archiviazione posizione e cambio fonte conto/salvadanaio.
- Ledger locale con costo medio ponderato, valore corrente e plusvalenze realizzate.
- Mancano: modifica prezzo, filtro posizioni archiviate, prova su device e parità formale locale↔server.

## Stato Q5 (con limiti)

- Automazioni server: lista, creazione/modifica/eliminazione, esecuzione singola o globale, pausa/riattivazione, storico esecuzioni e notifiche con “segna lette”.
- Motore locale: WorkManager ogni 6 ore esegue spese ricorrenti e versamenti dovuti, salta le occorrenze senza saldo e crea notifiche; le notifiche Android vengono pubblicate se ci sono avvisi non letti.
- Mancano: scelta delle occorrenze perse (vengono eseguite tutte in ordine), polling notifiche server ogni 30 minuti in background, prova su device e parità formale.

## Stato Q6 (con limiti)

- Cestino server e locale: soft delete, elenco, ripristino, eliminazione definitiva e svuotamento; undo immediato in Movimenti e Conti.
- Export: registro CSV e archivio ZIP; in locale il CSV e l'archivio locale (JSON+manifest in ZIP) sono generati in Kotlin.
- Import: CSV e archivio con anteprima e conferma; l'import archivio locale sostituisce l'archivio locale.
- Migrazione: copia di sostituzione locale→server (richiede profilo server vuoto) e server→locale (sostituisce l'archivio locale).
- Mancano: unione con conflitti campo per campo, prova su device e parità formale.

## Stato Q7 (con limiti)

- Profilo server modificabile (nome, cognome, username, email) e profilo locale in sola lettura.
- Impostazioni: Accesso, Aspetto (tema Sistema/Scuro/Chiaro, blocco screenshot), Dati, Aggiornamenti, Informazioni con licenze e diagnostica.
- Dispositivi: elenco, rinomina, revoca e indicazione del dispositivo corrente.
- Pairing: QR generato con ZXing, approvazione/rifiuto, inserimento manuale di server e codice, polling e completamento con token.
- Mancano: blocco app biometrico in modalità server, audit di accessibilità formale, prova su device.
- Nota: il fallback distruttivo delle migrazioni Room è stato rimosso nella 0.13.0; le migrazioni 6→7→8→9 coprono le versioni rilasciate e un database con schema sconosciuto va in errore invece di cancellare i dati.

## Correzioni 2026-11-09

- **Account multipli sullo stesso telefono**: più profili server salvati (token cifrato per account), cambio utente dalle Impostazioni senza reinserire la password, «Aggiungi un altro account» e logout che rimuove solo l'account attivo; la sessione singola delle versioni precedenti viene migrata.
- **Accesso con QR**: il pairing è raggiungibile già dall'onboarding; scansione del QR con fotocamera (CameraX + ZXing core) oltre all'inserimento manuale di server e codice.
- **Campi di accesso**: pulsante mostra/nascondi password. Il riempimento automatico dei gestori di password resta un limite noto: la versione di Compose usata (1.7.x) non espone l'API pubblica per i content type di autofill.
- **Dashboard**: selettore del periodo (Mese corrente, Mese precedente, Anno corrente, Tutto) con `start`/`end` propagati a dashboard e grafici.
- **Movimenti**: filtro date con calendario Material3, chip dei filtri che non vanno più a capo, dialog «Salva movimento» ridisegnato con categoria modificabile.
- **Conti**: rimossa la sigla dell'UUID sotto il nome; tipi di conto su una riga.
- **Investimenti**: i `null` su `operations[].quantity`/`unit_price` non mandano più l'app in errore (JSON con `coerceInputValues`) e gli errori mostrano un messaggio leggibile con «Riprova».
- Verifiche: `assembleDebug`, 18 test unitari e `lintDebug` verdi; su dispositivo fisico (Realme RMX5061) verificati account multipli, cambio utente bidirezionale, aggiunta account e uscita con conferma. Restano da provare su device la scansione QR con fotocamera e l'autofill dei gestori di password (limite noto della versione Compose).

## Note

- Il server deve esporre `/api/v1/` (backend `0.8.0`); i server più vecchi non sono supportati.
- In modalità locale la dashboard usa i dati dell'archivio Room; la serie è approssimata agli ultimi 30 giorni e non include ancora salvadanai/investimenti.
- HTTP è consentito anche verso host pubblici, con conferma esplicita e avviso rafforzato nella schermata server (rischio di intercettazione accettato esplicitamente, DC-132); HTTPS resta raccomandato.
- `allowBackup=false`: l'archivio locale non entra nel backup Android.
- QR pairing, salvadanai, investimenti, automazioni, import/export e impostazioni arrivano nelle fasi Q4–Q7.

## Firma release

La chiave di release Android è in `~/.android-keys/` (fuori dal repository):

- `spendy-release.jks` — keystore;
- `spendy-release.txt` — password del keystore.

Dal **2026-12-01** è stata generata una nuova chiave (autorizzata dall'utente)
perché quella precedente non era più disponibile. Impronta SHA-256 del
certificato:

```text
7F:67:3B:8F:6A:2A:F8:8C:1F:CB:C4:26:9D:95:DD:55:
DB:43:FD:4F:69:E6:79:8E:0E:2C:1F:66:DC:4B:EA:0D
```

**Backup obbligatorio:** copiare keystore e password nel password manager e su
un supporto offline. Se la chiave si perde, le versioni successive non possono
aggiornare l’app installata. La `0.10.0` ha una firma diversa dalla `0.9.3`/
`0.9.4`: richiede la disinstallazione della APK precedente; esportare prima
l’eventuale archivio locale. I dati sul server restano.
