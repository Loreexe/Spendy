# Spendy

**Gestione delle finanze personali, self-hosted.**

Spendy è un'app web per tenere sotto controllo conti, movimenti e salvadanai.
Nasce per essere ospitata sul proprio server, senza servizi finanziari esterni e
senza integrazioni bancarie.

![CI](https://github.com/Loreexe/Spendy/actions/workflows/ci.yml/badge.svg)![Release](https://img.shields.io/github/v/release/Loreexe/Spendy?label=release)![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)

> **Stato:** release `v0.13.0`. Livello
> operativo del **design system** in `design/` (catalogo componenti, token, layout,
> matrice piattaforme, verifiche) e controlli automatici in CI. La **Dashboard**
> diventa **Home**: portafoglio nella card saldo, grafici, elenchi di conti e salvadanai
> e ultimi movimenti; il menu dell'avatar mostra foto, nome ed email. I
> **movimenti hanno l'orario** (`HH:MM`) e le **categorie hanno un'icona** scelta da
> un catalogo Lucide. Su Android la barra ha **Home, Movimenti, Salvadanai,
> Investimenti, Automazioni**, l'avatar è in alto a destra e i Conti si aprono dal
> portafoglio; l'archivio personale passa allo **schema 5** con ora e icone.
> La **0.13.0** nasce da una revisione completa del codice con una squadra di 14 agenti e risolve i problemi individuati su sicurezza, integrità dei saldi, Android, web, MCP e operazioni. **Sicurezza:** il timeout delle sessioni web non è più aggirabile con header `Authorization` arbitrari; controllo dell'origine su verifica 2FA e viste pubbliche; il cambio password con revoca dispositivi revoca anche i token MCP; il pairing non emette token per utenti non attivi e il rifiuto invalida i pairing pendenti; limiti di lunghezza su credenziali e campi; setup atomico; validazione rigorosa di archivi, avatar, CSV e ZIP; `/mcp` rispetta la modalità manutenzione; catalogo MCP verificato all'avvio con health check affidabile; rollback di aggiornamento verifica anche il frontend. **Integrità:** modificare un movimento ricontrolla il conto di origine; eliminare un salvadanaio e ripristinare dal cestino sono operazioni atomiche con lock e rollback completo; idempotenza e controllo versione sono atomici; i gruppi correggono quote miste, rimborsi, crediti da saldo netto, notifiche e modifica delle spese; backup ed export/import dei salvadanaio hanno round-trip completo con archivio schema 7 compatibile; i test di ripristino globali verificano manifest e checksum. **Android:** import CSV/archivio locali transazionali con manifest e validazione, migrazioni server↔locale con conferma e mapping UUID, operazioni di investimento e dividendi corretti, Room 9 con ripristino del salvataggio di chiusura, saldi locali mai negativi, automazioni allineate, paginazione dei movimenti e ricerca senza N+1, logout con revoca server, blocco biometrico dopo un minuto in background, token solo verso l'origin attivo e profili per utente; HTTP resta consentito con avviso rafforzato. **Web:** gestione centrale delle sessioni scadute, CSRF e download; caricamento per pagina con bundle principale ridotto; accessibilità di popover, modali e selettori; mazzo Conti circolare anche su web mobile; gestione dei conflitti di versione; «Svuota tutto il cestino» con conteggio reale; esecuzioni automazioni recenti/in attesa; import robusto; modifica delle spese di gruppo e scelta del conto personale negli inviti; conservazione di token MCP e codici 2FA monouso; form inviabili con Enter. **Ops:** controlli su tutte le versioni e su Android, smoke test MCP con pulizia, documentazione aggiornata. Migrazioni `finance.0019`, `accounts.0008` e Room 8→9; archivio personale schema 7. Verifiche: **670 test backend**, lint/build web e controlli design/contrasti verdi, **141 test Android** con lint e build debug, script ops verdi. APK `versionCode 24` con la stessa chiave dalla `0.10.0` (aggiornamento in place dalla `0.12.2`).
> La **0.12.2** è una release di correzione del login web: aprendo l'app da un indirizzo con **porta non standard** (ad esempio `:8080`) il login veniva rifiutato con «Origine non consentita.». Nginx ora inoltra l'`Host` originale completo di porta (`$http_host`), così il controllo dell'origine di Django accetta la richiesta. Nessuna modifica ad API, dati o schema; comportamento dell'app Android invariato (APK `versionCode 23`, aggiornabile in place dalla `0.12.1`).
> La **0.12.1** corregge saldi, backup personale e sicurezza dopo una scansione approfondita del backend: eliminare o modificare un movimento non può più rendere negativo un salvadanaio; il backup personale esportato resta ripristinabile dopo le normali operazioni (salvadanai, tag, automazioni eliminate) e il ripristino rifiuta archivi con saldi negativi, con archivio allo **schema 6** (colore dei conti incluso); reimportare un CSV non duplica più il saldo di apertura; cestino, parametri non validi e protezioni dal login non producono più errori 500; login/setup protetti da CSRF, throttle sulle verifiche della password, pairing non più utilizzabile dall'amministratore globale, rate limit MCP effettivo e cache condivisa tra i worker. Le modifiche a conti e movimenti sono inoltre serializzate con lock e controllo di versione ottimistico (conflitti segnalati invece di sovrascritture silenziose) su web e Android. APK `versionCode 22`, aggiornabile in place dalla `0.12.0`.
> La **0.12.0** introduce i **Gruppi in beta** su web e Android: gruppi con ruoli e inviti, conti e cassa comune, spese condivise con quote, pareggiamenti, richieste di cassa e notifiche in-app. Su Android la sezione è raggiungibile dal menu dell'avatar, funziona solo in modalità server ed è etichettata **beta**. Restano fuori, in questa fase, notifiche push/email e alcune rifiniture dei flussi gruppo.
> La **0.11.2** corregge investimenti, cestino e archivio: acquisti, vendite e dividendi compaiono nel **registro Movimenti in sola lettura** con il nome della posizione e un collegamento alla pagina Investimenti, e le operazioni si possono modificare anche dall'app Android; il **ripristino di un salvadanaio** non duplica più il saldo residuo, i ripristini non possono portare i conti sotto zero, «Svuota cestino» e la pulizia a 30 giorni non si bloccano più, e gli **archivi con investimenti pagati da salvadanaio** si ripristinano correttamente. Migrazione `finance.0016`; APK aggiornabile in place dalla `0.11.1`.
> La **0.11.1** è una release dell'app Android: il mazzo dei **Conti** diventa **circolare** (dopo l'ultima carta si riparte dalla prima e viceversa) e il pulsante **+** delle tab resta sopra la barra inferiore anche sui dispositivi con navigazione di sistema. Nessuna modifica al server: l'APK si aggiorna in place dalla `0.11.0`.
> La **0.11.0** trasforma la pagina **Conti** in un **mazzo vivo**: portafogli e carte da sfogliare, con il mazzo verticale su telefono e web mobile e lo **showroom** con ventaglio ordinato sul web desktop; il **colore del conto** è selezionabile e sincronizzato tra web e telefono, gli skeleton seguono la forma reale e le banconote non sporgono più dal portafoglio. Backend con migrazione `finance.0015_account_color`, Android con archivio Room 8 e APK aggiornabile in place dalla `0.10.0`.
> La **0.10.0** rende il grafico della Home **esplorabile** (tooltip, crosshair, legenda attiva e tastiera sul web; tap/drag su Android), usa il **conto dell’ultima spesa** come default e ordina conti e salvadanai per **ultimo utilizzo**. La categoria può essere scelta **automaticamente** da una piccola rete neurale per profilo, con fallback alle regole e ad «Altro»; la scelta manuale resta sempre rispettata. Include inoltre l’**avviso di nuova versione** su Android, le correzioni della revisione (catalogo MCP, prestazioni dashboard, pulizia di CSS e codice) e una **nuova chiave di firma Android**: chi ha l’app installata deve esportare l’archivio locale e reinstallare l’APK, perché l’aggiornamento in place non è possibile.
> La **0.9.4** aggiunge su Android l’**avviso di nuova versione** in sovraimpressione: versione, prima parte delle note in Markdown, «Scarica» che apre la release e «Ignora» per versione. Raccoglie inoltre le correzioni della revisione: catalogo MCP allineato, prestazioni della dashboard, pulizia di CSS e codice e coerenza dell’interfaccia. Nessun cambio di dati o di comportamento contabile.
> La **0.9.3** introduce una **nuova chiave di firma Android**: se hai l’app installata con un archivio locale, esportalo prima di installare la nuova APK; la firma è cambiata e l’aggiornamento in place non è possibile. I dati sul server restano. La nuova chiave è documentata in [apps/android/README.md](apps/android/README.md#firma-release) e va salvata nel password manager. La **0.9.2** corregge l’health check dell’aggiornamento quando il frontend è pubblicato su un IP LAN. La **0.9.1** corregge e rifinisce la sezione MCP: guida a endpoint e token con copia dell’header completo, matrice dei permessi ridisegnata per area, messaggi di errore più chiari e rifiuto esplicito dei token non MCP. La **0.9.0** aveva aggiunto il **server MCP opzionale** (token per client, permessi per operazione, tag AI, audit e toggle dal pannello admin), la **2FA TOTP dell'admin**, il registro attività, le sessioni a 12 ore/2 ore, gli alert operativi e il backup esteso. La **0.8.6** aveva introdotto il **nuovo flusso guidato per registrare i movimenti** su web e
> Android: importo con slider a tacche, conti o salvadanaio, categorie, data/ora, tag e
> riepilogo con conferma. Include inoltre le rifiniture della Home, gli skeleton di
> pagina coerenti e il feedback aptico Android.
> I **gruppi** sono in **beta**; restano fuori notifiche push/email. Il servizio MCP è opzionale e va abilitato dal pannello admin.

## Screenshot

Immagini catturate dall'ambiente demo (dati finti), **solo tema scuro**.

### Web

| | |
| :---: | :---: |
| ![Home](docs/screenshots/01-dashboard.jpg) | ![Movimenti](docs/screenshots/02-movimenti.jpg) |
| **Home** | **Movimenti** |
| ![Conti](docs/screenshots/03-conti.jpg) | ![Salvadanai](docs/screenshots/04-salvadanai.jpg) |
| **Conti** | **Salvadanai** |
| ![Automazioni](docs/screenshots/05-automazioni.jpg) | ![Investimenti](docs/screenshots/06-investimenti.jpg) |
| **Automazioni** | **Investimenti** |
| ![Profilo](docs/screenshots/07-profilo.jpg) | ![Impostazioni](docs/screenshots/08-impostazioni.jpg) |
| **Profilo** | **Impostazioni** |
| ![Cestino](docs/screenshots/09-cestino.jpg) | ![Importa movimenti](docs/screenshots/10-importa.jpg) |
| **Cestino** | **Importa movimenti** |

### App Android

| | |
| :---: | :---: |
| ![Home Android](docs/screenshots/android/01-home.jpg) | ![Movimenti Android](docs/screenshots/android/02-movimenti.jpg) |
| **Home** | **Movimenti** |
| ![Conti Android](docs/screenshots/android/03-conti.jpg) | ![Salvadanai Android](docs/screenshots/android/04-salvadanai.jpg) |
| **Conti** | **Salvadanai** |
| ![Investimenti Android](docs/screenshots/android/05-investimenti.jpg) | ![Automazioni Android](docs/screenshots/android/06-automazioni.jpg) |
| **Investimenti** | **Automazioni** |
| ![Profilo Android](docs/screenshots/android/07-profilo.jpg) | ![Impostazioni Android](docs/screenshots/android/08-impostazioni.jpg) |
| **Profilo** | **Impostazioni** |

![Menu avatar Android](docs/screenshots/android/09-menu.jpg)

**Menu avatar**

## Funzionalità

- **Home** con saldo totale, patrimonio, saldo del periodo, portafoglio, grafici, elenchi di conti e salvadanai e ultimi movimenti.
- **Conti personali** con nome e tipo modificabili, saldo iniziale e archiviazione; il saldo è mostrato tra parentesi accanto al nome.
- **Movimenti**: entrate, spese, trasferimenti tra conti e modifica/annullamento, con **data e ora**, categorie con icona e tag.
- **Salvadanai** con conto di appoggio, versamenti e prelievi.
- **Pagamento di spese dal salvadanaio**, con movimenti tecnici e copertura parziale dal conto di appoggio.
- **Eliminazione dei salvadanai** con trasferimento del saldo residuo.
- **Investimenti**: posizioni con quantità e prezzo, apertura di posizioni già possedute senza movimento, acquisti, vendite e dividendi; costo storico a costo medio ponderato, commissioni incluse, valore corrente mostrato separatamente. La fonte del denaro può essere un conto personale oppure un salvadanaio; per gli importi bastano due valori su tre (quantità, prezzo unitario, controvalore) e le posizioni chiuse vengono archiviate da sole.
- **Automazioni periodiche**: trasferimenti ricorrenti verso i salvadanai e spese ricorrenti come abbonamenti, affitto o palestra, con periodicità personalizzata, recupero delle occorrenze perse, gestione dei fallimenti e storico delle esecuzioni.
- **Avviso anticipato di saldo insufficiente**: qualche giorno prima della scadenza Spendy calcola il saldo previsto e avvisa se l'addebito rischia di non riuscire.
- **Importazione dei movimenti da CSV**, con modello scaricabile, anteprima correggibile, controllo dei duplicati e riepilogo prima della conferma.
- **Esportazione** di movimenti, investimenti e archivio personale completo (ZIP con CSV e manifesto).
- **Backup personale del profilo**: archivio ZIP con conti, salvadanai, movimenti, righe contabili, posizioni e operazioni di investimento in CSV, manifesto con checksum e ripristino guidato su un profilo vuoto. Distinto dal backup globale del database.
- **Profilo e impostazioni**: avatar con foto e menu con nome, cognome ed email; nome, cognome, foto profilo, email, nome utente e cambio password; tema scuro, chiaro o di sistema; ricerca interna alle impostazioni.
- **Cestino** con ripristino, annullamento immediato e filtri per tipo e data.
- **Saldi mai negativi**: ogni operazione che porterebbe un conto sotto zero viene rifiutata con il saldo disponibile.
- **Isolamento tra profili**: ogni account normale ha il proprio spazio finanziario; l'admin globale non ha un profilo finanziario.
- **Autenticazione** email/password, registrazione con approvazione, setup iniziale protetto e **2FA TOTP per l'admin globale** (QR e codici di recupero, dal web).
- **Sistema (admin)**: controllo manuale delle release GitHub, versione backend/frontend, stato del database e stato del backup globale, in sola lettura.
- **Backup globale automatico**: dump PostgreSQL ogni 15 minuti, configurazione cifrata con age, copia su Backblaze B2 tramite rclone e test di ripristino mensile. La procedura è in [deploy/README.md](deploy/README.md).
- **MCP (opzionale)**: servizio separato per collegare client come Claude Code o Hermes, con token per client, permessi per singola operazione, audit e tag AI sui movimenti scritti dall’agente. Procedura in [deploy/README.md](deploy/README.md) § «Servizio MCP»; configurazione client in [apps/mcp/README.md](apps/mcp/README.md).

## Stack

| Componente | Tecnologia                              |
|------------|-----------------------------------------|
| Backend    | Python, Django 6, Django REST Framework |
| Database   | PostgreSQL 16                           |
| Frontend   | React 19, TypeScript, Vite              |
| Serving    | Nginx                                   |
| Deployment | Docker Compose                          |
| CI         | GitHub Actions                          |

I dati finanziari restano nel database PostgreSQL. Il repository contiene solo
codice e configurazione, mai dati reali.

## Struttura

```text
apps/
  backend/       Django + DRF, autenticazione e API finance
  frontend/      React + TypeScript, build servita da Nginx
packages/        spazio per contratti e codice condiviso
scripts/         backup globale e test di ripristino
deploy/          unità systemd, backup e configurazione NPM
compose.yaml     PostgreSQL, backend, worker delle automazioni e frontend
.env.example     variabili di ambiente di esempio
VERSION          versione corrente
```

## Avvio rapido con Docker

Requisiti: Docker Engine e Docker Compose plugin.

```bash
git clone https://github.com/Loreexe/Spendy.git
cd Spendy
cp .env.example .env
```

Modifica `.env` prima dell'avvio:

- `DJANGO_SECRET_KEY`: valore casuale lungo;
- `POSTGRES_PASSWORD`: password robusta;
- `DJANGO_ALLOWED_HOSTS`: host/IP usati per raggiungere l'app;
- `CSRF_TRUSTED_ORIGINS`: origini complete, ad esempio `https://spendy.example.com`.

Poi:

```bash
docker compose up -d --build
docker compose ps
curl http://localhost:8080/api/health/
```

Il frontend risponde su `http://localhost:8080` e inoltra `/api` al backend.
PostgreSQL non è pubblicato all'esterno.

### Primo setup dell'admin

Il primo setup è consentito solo da **localhost o Tailscale**.

1. Accedi a `http://<host>:8080`.
2. Imposta la password dell'utente `admin`.
3. Il setup si disabilita in modo permanente.

> In sviluppo locale con Docker il browser arriva al backend tramite il gateway
> Docker, che non è considerato localhost. Usa il backend e il frontend in
> modalità sviluppo, oppure aggiungi temporaneamente la rete bridge Docker a
> `SETUP_ALLOWED_CIDRS` nel `.env`.

## Sviluppo locale

### Backend

```bash
python3 -m venv .venv
.venv/bin/pip install -r apps/backend/requirements.txt
export DJANGO_DEBUG=1
cd apps/backend
../../.venv/bin/python manage.py migrate
../../.venv/bin/python manage.py runserver
```

Senza `POSTGRES_HOST` il backend usa SQLite solo come comodità locale; Docker e
CI usano PostgreSQL.

### Frontend

In un altro terminale:

```bash
cd apps/frontend
npm install
npm run dev
```

Vite serve `http://localhost:5173` e proxya `/api` su `http://localhost:8000`.

## Ambiente demo

Per prove e dimostrazioni è disponibile un database demo con dati finti
(conti, salvadanai, quattro mesi di movimenti, automazioni, cestino e sei
posizioni di investimento). Lo snapshot è in `demo/` ed è escluso da Git.

```bash
./scripts/load_demo.sh
```

Credenziali: `demo@spendy.test` / `Demo-Preview-2026` (admin globale:
`admin` / `Admin-Preview-2026`). Dettagli in [demo/README.md](demo/README.md).

## Test e controlli

```bash
cd apps/backend && DJANGO_DEBUG=1 ../../.venv/bin/python manage.py test
cd apps/frontend && npm run lint && npm run build
docker compose config
```

Stato verificato: **383 test backend**, **31 test unitari Android**, lint e
build frontend, `assembleDebug`/`lintDebug`, configurazione Compose valida,
configurazione Nginx e pagina di manutenzione verificate, procedura di
aggiornamento provata in dry-run e con Docker simulato (successo e rollback).
La versione `v0.8.4` comprende l'API v1 con token per dispositivo, UUID e
archivio schema 5, il pairing via QR e l'app Android con Home, conti, movimenti
con ora, salvadanai, investimenti, automazioni, cestino, import/export,
migrazione, profilo con foto, impostazioni, dispositivi e pairing. Restano
inclusi backup reale su Backblaze B2, test di ripristino automatico e ripristino
completo su host pulito.

## Automazioni periodiche

Dalla pagina **Automazioni** puoi creare due tipi di regola:

- un **versamento periodico** da un conto a un salvadanaio;
- una **spesa ricorrente** da un conto, ad esempio Netflix, l'affitto o la palestra.

L'importo è fisso. La periodicità è personalizzabile: ad esempio ogni 2
settimane, ogni 45 giorni, ogni 3 mesi o ogni anno. Il servizio `automation-worker` in `compose.yaml` controlla le
scadenze ogni minuto; puoi anche forzare il controllo dalla pagina o con:

```bash
docker compose exec backend python manage.py run_automations
```

Comportamento:

- ogni occorrenza ha una chiave univoca (regola + data prevista), quindi un riavvio o un doppio controllo non crea movimenti duplicati;
- una sola occorrenza persa viene recuperata automaticamente con la **data originale**; con due o più occorrenze perse l'app chiede quali recuperare e salta le altre;
- saldo insufficiente o dati mancanti: l'occorrenza viene saltata con una notifica e la regola resta attiva;
- errore tecnico: fino a 3 tentativi con attese crescenti (60, 300 e 900 secondi, configurabili con `SPENDY_AUTOMATION_MAX_ATTEMPTS` e `SPENDY_AUTOMATION_RETRY_DELAYS`); esauriti i tentativi la regola viene sospesa e l'utente avvisato;
- modificare o annullare un movimento generato aggiorna lo stato dell'occorrenza e non la riesegue;
- eliminare un salvadanaio rimuove i versamenti collegati ma non le spese ricorrenti; in entrambi i casi lo storico delle esecuzioni resta disponibile;
- una spesa ricorrente genera un normale movimento di spesa, quindi entra nella dashboard, nel registro e nelle esportazioni;
- per ogni regola si possono scegliere quanti giorni prima avvisare (default 3, `0` per disattivare). L'avviso considera i movimenti registrati e le altre automazioni attive sullo stesso conto; viene ripetuto ogni giorno finché il saldo previsto resta insufficiente, una sola volta al giorno per occorrenza.

Le notifiche sono per ora **in-app**, nella pagina Automazioni. Canale e
preferenze delle notifiche, parametri definitivi del retry e sorte dello storico
alla cancellazione della regola restano da confermare.

## Investimenti

Dalla pagina **Investimenti** puoi seguire le posizioni e le operazioni del
profilo:

- scegli la **fonte del denaro**: un conto personale oppure un salvadanaio
  (in questo caso il movimento passa dal conto di appoggio, come una spesa dal
  salvadanaio). La fonte si può cambiare senza riscrivere lo storico;
- crea una **posizione** con nome, categoria e identificativo opzionali,
  quantità e prezzo;
- registra **acquisti**, **vendite** e **dividendi**; per gli importi basta
  indicare **due valori su tre** tra quantità, prezzo unitario e controvalore
  totale: il terzo viene calcolato. La commissione è separata;
- se possiedi già una posizione, usa l'**apertura** con costo storico: la fonte
  non cambia e il patrimonio include il costo;
- aggiorna a mano il **prezzo corrente**: il valore corrente è mostrato a parte,
  insieme alla plusvalenza non realizzata; il patrimonio usa il **costo
  residuo** a costo medio ponderato, non il valore di mercato;
- acquisti e vendite possono essere modificati o eliminati, con ricalcolo del
  costo medio e delle plusvalenze; non puoi vendere più di quanto possiedi né
  portare un conto sotto zero;
- quando la quantità scende a zero la posizione viene **archiviata da sola** e
  torna attiva se la riapri; le archiviate si consultano da un'icona accanto al
  titolo «Posizioni». Il dettaglio si apre in sovrimpressione.

Gli acquisti di investimenti **non sono spese**: riducono il saldo del periodo
ma non le uscite. I dividendi sono entrate. Le operazioni di investimento
compaiono anche nel **registro Movimenti in sola lettura**, con il nome della
posizione e un collegamento alla pagina Investimenti; creazione, modifica ed
eliminazione restano nella pagina Investimenti. I loro effetti restano nei
totali della dashboard.

Restano fuori da questa release i contributi senza acquisto di quote, le
posizioni a valore manuale (case, fondi pensione, beni senza quantità), i
rendimenti percentuali, i prezzi automatici e lo storico del valore corrente.

## Importazione dei movimenti

Dalla pagina **Impostazioni → Import ed export** puoi scaricare un modello CSV e
caricare il tuo registro storico. Il file viene analizzato **prima** di scrivere
qualsiasi dato: le righe con errori si possono correggere o scartare, e solo dopo
la conferma l'importazione avviene in modo atomico.

Il file deve essere un CSV UTF-8 con queste colonne (la colonna `ora` è
facoltativa: se manca, il movimento vale 12:00):

```csv
data;descrizione;categoria;conto;importo;ora
25-11-2026;Spesa di prova;esempio;Contanti;12,50;12:30
25-11-2026;Entrata di prova;esempio;Contanti;-100,00;09:00
```

- il formato della data, il separatore di colonna e il separatore decimale vengono **rilevati automaticamente** e si possono correggere dall'anteprima (es. `GG-MM-AAAA`, `AAAA-MM-GG`, `;` o `,`, virgola o punto decimale);
- importi senza `€` e senza migliaia; gli interi sono accettati (`150` equivale a `150,00`);
- importo positivo = uscita, negativo = entrata;
- la prima riga per data di un **nuovo conto** è la sua apertura e deve essere negativa; i conti esistenti ricevono solo movimenti;
- se importi in un conto già esistente, il suo saldo iniziale resta quello già registrato: righe più vecchie dell'apertura possono risultare in un saldo insufficiente nel passato. Per uno storico completo usa un conto nuovo, che l'importazione crea con l'apertura presa dal file;
- ogni riga è indipendente: trasferimenti e salvadanai non sono importabili;
- la colonna `categoria` viene confrontata con le categorie del profilo (senza corrispondenza finisce su «Altro»); `ora` accetta `HH:MM` o `H:MM` e un valore non valido blocca la riga;
- righe identiche nel file o già presenti nell'app sono segnalate come duplicati (stesso segno: un'uscita e un'entrata dello stesso importo non lo sono); puoi scartarle oppure confermare singolarmente che non lo sono.

### Esportazione

Dal registro movimenti, **Esporta CSV** scarica i movimenti filtrati con le
stesse colonne (inclusa `ora`) e la stessa convenzione di segno dell'importazione,
così il file può essere aperto in un foglio di calcolo o reimportato. La colonna
`categoria` contiene il nome reale della categoria del movimento. I
trasferimenti diventano una riga per conto; dei salvadanai viene esportata solo
la parte che passa dal conto. Le operazioni di investimento con un movimento di
conto sono incluse nel registro e nell'export; la pagina Investimenti resta il
punto di gestione e ha il suo export dedicato.

### Backup personale del profilo

Da **Impostazioni → Import ed export** puoi scaricare un archivio ZIP con tutti i dati
del profilo:

- `conti.csv`, `salvadanai.csv`, `movimenti.csv`, `righe.csv`, `posizioni.csv`, `operazioni_investimenti.csv`;
- `manifest.json` con data, versione, conteggi e checksum SHA-256.
- schema **5**: ora dei movimenti e icona delle categorie; gli archivi degli
  schemi 1–4 restano ripristinabili (ora 12:00 e icona dedotta dal nome).

L'archivio conserva anche le due parti dei trasferimenti, le righe tecniche dei
salvadanai, le coperture parziali, le posizioni e le operazioni di investimento
(comprese le aperture senza movimento di conto). Può essere ricaricato con
**Ripristina un archivio** su un profilo vuoto: Spendy valida il contenuto,
mostra un'anteprima e scrive in modo atomico. Gli archivi creati con le versioni precedenti (schemi 1–4) restano ripristinabili. Le regole di automazione e il
loro storico non sono ancora incluse in questo archivio CSV: sono protette dal
backup globale del database PostgreSQL. Il ripristino è pensato per il passaggio
a un altro server; non sostituisce il backup globale.

## Configurazione di produzione

- Segui la guida di go-live [deploy/GO-LIVE.md](deploy/GO-LIVE.md) per DNS, firewall, NPM/TLS, staging, verifiche e rollback.
- Servire l'app tramite **HTTPS** con Nginx Proxy Manager: procedura e header in [deploy/npm/README.md](deploy/npm/README.md).
- Impostare `SECURE_COOKIES=1` quando HTTPS è attivo.
- Impostare `SECURE_SSL_REDIRECT=1` se NPM non forza già HTTPS.
- Impostare `DJANGO_SECRET_KEY` con un valore casuale lungo: senza questa variabile il backend non parte quando `DJANGO_DEBUG=0`.
- Impostare `DJANGO_ALLOWED_HOSTS` e `CSRF_TRUSTED_ORIGINS` con il dominio reale.
- Impostare `SPENDY_FRONTEND_BIND` con l'IP LAN dell'LXC (non `0.0.0.0`) e limitare `TRUSTED_PROXY_CIDRS` all'IP di NPM e alla rete Docker.
- Attivare la **2FA TOTP dell'admin** da Impostazioni → Sicurezza prima dell'esposizione.
- Non esporre PostgreSQL.
- Conservare il volume PostgreSQL e includerlo nel backup.
- Non mantenere `SETUP_ALLOWED_CIDRS` aperto alla LAN dopo il primo setup.

Django espone la documentazione OpenAPI solo all'admin; i log dei container
ruotano a 10 MB × 3 file. Le sessioni web durano al massimo 12 ore, scadono
dopo 2 ore di inattività e il cambio password chiude le altre sessioni. Il
registro attività è visibile all'admin con retention di 180 giorni.

Il frontend Nginx invia già `Content-Security-Policy`, `X-Content-Type-Options`,
`X-Frame-Options`, `Referrer-Policy` e `Permissions-Policy`. HSTS va gestito da
NPM per evitare header duplicati.

### Aggiornamento e backup

L'aggiornamento a una release si esegue sull'host con lo script dedicato, che
verifica il tag, crea un backup locale, attiva la pagina di manutenzione,
ricostruisce lo stack e fa rollback in caso di errore:

```bash
./scripts/update.sh --dry-run v0.11.2
./scripts/update.sh v0.11.2
```

Dettagli e limiti in [deploy/README.md](deploy/README.md#aggiornamento-a-una-release).

Per un backup manuale del database, lo script incluso scrive in `backups/`
(escluso da Git), imposta i permessi a `600` e genera un checksum SHA-256:

```bash
./scripts/backup.sh
```

Non lanciare `git add .` con dump o backup presenti nella directory del
progetto: `*.sql`, `*.dump` e `backups/` sono esclusi, ma i file già tracciati
restano nella storia del repository.

### Backup globale automatico

Il backup globale del database e della configurazione, cifrato con age e
caricato su Backblaze B2 tramite rclone, è descritto in
[deploy/README.md](deploy/README.md). Include dump PostgreSQL, `.env`,
`compose.yaml`, manifesto con checksum e un test di ripristino mensile.
Con `SPENDY_EXTRA_BACKUP_PATHS` include anche configurazione e certificati NPM
(o altri percorsi dell’host) nello stesso bundle cifrato. Lo stato è visibile
nella sezione **Sistema** del pannello admin.

Gli **alert operativi** (backup fallito o troppo vecchio, disco pieno,
certificato TLS in scadenza) sono inviati via webhook ntfy da
`deploy/systemd/spendy-healthcheck.timer` e dalle unità di backup; la
configurazione è in [deploy/README.md](deploy/README.md) § «Alert e monitoraggio».

Per l'accesso iniziale è consigliato **Tailscale**; l'esposizione pubblica
richiede ancora hardening, rate limiting perimetrale, verifica email e monitoraggio (la 2FA TOTP dell'admin è implementata sul web).

## Sicurezza e privacy

- Non inserire mai `.env`, dump del database, backup o dati finanziari reali nel repository.
- I segreti vanno conservati fuori dal repository e ruotati se esposti.
- Login e registrazione hanno rate limiting; dopo 5 tentativi falliti per lo stesso IP e identificativo, l'accesso resta bloccato per 15 minuti.
- Il database è la fonte di verità: nessun saldo viene mantenuto solo in memoria.

## Limiti attuali

- Gruppi, MCP e notifiche push/email non sono inclusi.
- Le spese ricorrenti usano solo un conto, non un salvadanaio come metodo di pagamento; gli importi variabili e le categorie automatiche non sono ancora disponibili.
- Il cambio del conto di appoggio di un salvadanaio non è ancora disponibile.
- L'LXC su Proxmox è già stato creato e ospita l'app; configurazione NPM, verifica email e SSO non sono completati. La 2FA TOTP dell'admin globale è implementata sul web; il flusso API è provato sul demo, mentre la verifica visiva nel browser e l'attivazione in produzione restano da eseguire.
- Il servizio MCP è implementato e provato in locale, ma non ancora attivato in produzione: richiede l’unità host-side per il toggle e la verifica con un client reale.

## Licenza

Spendy è distribuito sotto **GNU General Public License v3.0** (SPDX:
`GPL-3.0-only`). Vedi il file [LICENSE](LICENSE).

Copyright (C) 2026 Loreexe.