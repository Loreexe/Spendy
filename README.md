# Spendy

**Gestione delle finanze personali, self-hosted.**

Spendy è un'app web per tenere sotto controllo conti, movimenti e salvadanai,
con un'app Android nativa opzionale per l'uso da telefono e un archivio locale
standalone. Nasce per essere ospitata sul proprio server, senza servizi
finanziari esterni e senza integrazioni bancarie.

![CI](https://github.com/Loreexe/Spendy/actions/workflows/ci.yml/badge.svg)![Release](https://img.shields.io/github/v/release/Loreexe/Spendy?label=release)![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)

> **Stato:** release **v0.13.0** (2026-12-14). Web responsive, app Android nativa
> (modalità server e archivio locale), backup personale e globale, 2FA per
> l'admin, MCP opzionale e gruppi in beta. Il design system operativo è in
> `design/` (token, componenti, layout, matrice piattaforme, verifiche) con
> controlli automatici in CI. L'avanzamento e le versioni precedenti sono nelle
> [release GitHub](https://github.com/Loreexe/Spendy/releases).

## Novità 0.13.0

- **Sicurezza:** il timeout delle sessioni web non è aggirabile con header
  `Authorization` arbitrari; controllo dell'origine su verifica 2FA, registrazione
  e pairing; il cambio password con revoca dispositivi revoca anche i token MCP;
  il pairing non emette token per utenti non attivi e il rifiuto invalida i pairing
  pendenti; limiti di lunghezza su credenziali e campi; setup atomico; validazione
  rigorosa di archivi, avatar, CSV e ZIP; `/mcp` rispetta la modalità manutenzione;
  catalogo MCP verificato all'avvio con health check affidabile; rollback di
  aggiornamento verifica anche il frontend.
- **Integrità:** modificare un movimento ricontrolla il conto di origine;
  eliminare un salvadanaio e ripristinare dal cestino sono operazioni atomiche con
  lock e rollback completo; idempotenza e controllo versione sono atomici; i
  gruppi correggono quote miste, rimborsi, crediti da saldo netto, notifiche e
  modifica delle spese; backup ed export/import dei salvadanai hanno round-trip
  completo con archivio schema 7 compatibile con gli schemi 1–6; i test di
  ripristino globali verificano manifest e checksum.
- **Android:** import CSV/archivio locali transazionali con manifest e validazione,
  migrazioni server↔locale con conferma e mapping UUID, operazioni di investimento
  e dividendi corretti, Room 9 con ripristino del salvataggio di chiusura, saldi
  locali mai negativi, automazioni allineate, paginazione dei movimenti e ricerca
  senza N+1, logout con revoca del token sul server, blocco biometrico dopo un
  minuto in background, token solo verso l'origin del profilo attivo e profili per
  utente. HTTP resta consentito anche verso host pubblici con conferma esplicita e
  avviso rafforzato sul rischio di intercettazione (HTTPS raccomandato).
- **Web:** gestione centrale delle sessioni scadute, CSRF e download; caricamento
  per pagina con bundle principale ridotto; accessibilità di popover, modali,
  selettori e form; mazzo Conti circolare anche su web mobile; gestione dei
  conflitti di versione; «Svuota tutto il cestino» con conteggio reale; esecuzioni
  automazioni recenti e in attesa; import robusto; modifica delle spese di gruppo e
  scelta del conto personale negli inviti; conservazione di token MCP e codici 2FA
  monouso; form inviabili con Enter.
- **Ops:** controllo delle versioni su Compose, MCP e Android; smoke test MCP con
  pulizia; documentazione aggiornata; migrazioni `finance.0019` e `accounts.0008`,
  archivio personale schema 7.
- **Verifiche:** **670 test backend**, lint/build web e controlli design/contrasti
  verdi, **141 test Android** con lint e build debug/release, script ops verdi. APK
  `versionCode 24` con la stessa chiave dalla `0.10.0` (aggiornamento in place
  dalla `0.12.2`).

<details>
<summary><strong>Note delle versioni precedenti</strong></summary>

- **0.12.2** — Corretto il login web da indirizzi con porta non standard: Nginx
  inoltra l'`Host` completo di porta (`$http_host`) e Django accetta l'origine.
  Nessuna modifica a API, dati o schema; Android invariato (`versionCode 23`).
- **0.12.1** — Correzioni a saldi, backup personale e sicurezza: saldi dei
  salvadanai protetti su modifica/eliminazione movimenti, backup ripristinabile
  dopo eliminazioni normali, reimport CSV senza doppio saldo di apertura, cestino
  e parametri non validi senza errori 500, CSRF su login/setup, throttle password,
  pairing non utilizzabile dall'admin globale, rate limit MCP effettivo, cache
  Redis condivisa, lock e controllo versione ottimistico su conti e movimenti.
  Archivio schema 6 (colore conti); APK `versionCode 22`.
- **0.12.0** — **Gruppi in beta** su web e Android: ruoli e inviti, conti e cassa
  comune, spese condivise con quote, pareggiamenti, richieste di cassa e notifiche
  in-app. Android: sezione nel menu avatar, solo modalità server, con limiti
  dichiarati; APK `versionCode 21`.
- **0.11.2** — Operazioni di investimento nel registro Movimenti in sola lettura
  con collegamento alla posizione; modifica operazioni su Android; ripristino dei
  salvadanai senza saldo duplicato; ripristini con controllo saldi; cestino e
  pulizia a 30 giorni senza `ProtectedError`; archivi con investimenti da
  salvadanaio ripristinabili. Migrazione `finance.0016`.
- **0.11.1** — Solo Android: mazzo Conti circolare e FAB delle tab sopra la barra
  inferiore.
- **0.11.0** — Pagina **Conti «Mazzo vivo»** su web e Android: mazzo verticale su
  telefono/web mobile, showroom con ventaglio su desktop, colore del conto
  selezionabile e sincronizzato, skeleton coerenti. Migrazione `finance.0015`,
  Room 8.
- **0.10.0** — Grafico Home esplorabile (tooltip, crosshair, legenda, tastiera;
  tap/drag su Android), conto predefinito dall'ultima spesa, ordinamento per ultimo
  utilizzo, categoria automatica con rete leggera per profilo, avviso di nuova
  versione Android e nuova chiave di firma Android (aggiornamento in place non
  possibile dalle versioni precedenti).
- **0.9.x** — Server MCP opzionale con token per client e permessi per operazione,
  2FA TOTP per l'admin globale, registro attività, sessioni con scadenza, alert
  operativi, backup esteso e nuovo flusso guidato per registrare i movimenti.

</details>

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

- **Home** con saldo totale, patrimonio, saldo del periodo, portafoglio, grafici,
  elenchi di conti e salvadanai e ultimi movimenti.
- **Conti personali** con nome, tipo e colore modificabili, saldo iniziale e
  archiviazione; il saldo è mostrato tra parentesi accanto al nome.
- **Movimenti**: entrate, spese, trasferimenti tra conti e modifica/annullamento,
  con **data e ora**, categorie con icona e tag.
- **Categoria automatica** suggerita dal profilo con fallback alle regole e ad
  «Altro»; la scelta manuale resta sempre rispettata.
- **Salvadanai** con conto di appoggio, versamenti e prelievi.
- **Pagamento di spese dal salvadanaio**, con movimenti tecnici e copertura
  parziale dal conto di appoggio.
- **Eliminazione dei salvadanai** con trasferimento del saldo residuo.
- **Investimenti**: posizioni con quantità e prezzo, apertura di posizioni già
  possedute senza movimento, acquisti, vendite e dividendi; costo storico a costo
  medio ponderato, commissioni incluse, valore corrente mostrato separatamente. La
  fonte del denaro può essere un conto personale oppure un salvadanaio; per gli
  importi bastano due valori su tre (quantità, prezzo unitario, controvalore) e le
  posizioni chiuse vengono archiviate da sole.
- **Automazioni periodiche**: trasferimenti ricorrenti verso i salvadanai e spese
  ricorrenti come abbonamenti, affitto o palestra, con periodicità personalizzata,
  recupero delle occorrenze perse, gestione dei fallimenti e storico delle
  esecuzioni.
- **Avviso anticipato di saldo insufficiente**: qualche giorno prima della
  scadenza Spendy calcola il saldo previsto e avvisa se l'addebito rischia di non
  riuscire.
- **Importazione dei movimenti da CSV**, con modello scaricabile, anteprima
  correggibile, controllo dei duplicati e riepilogo prima della conferma; supporta
  anche i movimenti da salvadanaio.
- **Esportazione** di movimenti, investimenti e archivio personale completo (ZIP
  con CSV e manifesto).
- **Backup personale del profilo**: archivio ZIP con conti, salvadanai, movimenti,
  righe contabili, categorie, tag, automazioni ed esecuzioni, posizioni e
  operazioni di investimento in CSV, profilo in JSON e manifesto con checksum;
  ripristino guidato su un profilo vuoto. Distinto dal backup globale del database.
- **Profilo e impostazioni**: avatar con foto e menu con nome, cognome ed email;
  nome, cognome, foto profilo, email, nome utente e cambio password; tema scuro,
  chiaro o di sistema; ricerca interna alle impostazioni.
- **Cestino** con ripristino, annullamento immediato e filtri per tipo e data;
  «Svuota tutto il cestino» mostra il conteggio totale non filtrato e richiede
  conferma.
- **Saldi mai negativi**: ogni operazione che porterebbe un conto o un salvadanaio
  sotto zero viene rifiutata con il saldo disponibile, sia in modalità server sia
  nell'archivio locale Android.
- **Isolamento tra profili**: ogni account normale ha il proprio spazio finanziario;
  l'admin globale non ha un profilo finanziario.
- **Autenticazione** email/password, registrazione con approvazione, setup iniziale
  protetto e **2FA TOTP per l'admin globale** (QR e codici di recupero, dal web).
- **Gruppi (beta)**: gruppi con ruoli e inviti, conti e cassa comune, spese
  condivise con quote (equalitaria, percentuale o importo fisso sul web), modifica
  delle spese prima del pareggiamento, pareggiamenti, richieste di cassa e
  notifiche in-app. Su Android la sezione è in beta, solo in modalità server e con
  i limiti descritti in [apps/android/README.md](apps/android/README.md).
- **Sistema (admin)**: controllo manuale delle release GitHub, versione
  backend/frontend, stato del database e stato del backup globale, in sola lettura.
- **Backup globale automatico**: dump PostgreSQL ogni 15 minuti, configurazione
  cifrata con age, copia su Backblaze B2 tramite rclone e test di ripristino
  mensile con verifica di manifest e checksum. La procedura è in
  [deploy/README.md](deploy/README.md).
- **MCP (opzionale)**: servizio separato per collegare client come Claude Code o
  Hermes, con token per client, permessi per singola operazione, audit e tag AI sui
  movimenti scritti dall'agente. Procedura in [deploy/README.md](deploy/README.md)
  § «4ter. Servizio MCP»; configurazione client in
  [apps/mcp/README.md](apps/mcp/README.md).

## Stack

| Componente | Tecnologia                              |
|------------|-----------------------------------------|
| Backend    | Python, Django 6, Django REST Framework |
| Database   | PostgreSQL 16                           |
| Frontend   | React 19, TypeScript, Vite              |
| Android    | Kotlin, Jetpack Compose, Room, SQLCipher |
| Serving    | Nginx                                   |
| Deployment | Docker Compose                          |
| CI         | GitHub Actions                          |

I dati finanziari restano nel database PostgreSQL (o nell'archivio cifrato locale
dell'app Android). Il repository contiene solo codice e configurazione, mai dati
reali.

## Struttura

```text
apps/
  backend/       Django + DRF, autenticazione, API finance e gruppi
  frontend/      React + TypeScript, build servita da Nginx
  android/       App Android Kotlin + Jetpack Compose (server e archivio locale)
  mcp/           Servizio MCP opzionale (Streamable HTTP)
design/          Design system operativo: token, componenti, layout, verifiche
docs/            Screenshot e tavole del design system
deploy/          Guide go-live/NPM, unità systemd, configurazione backup e MCP
scripts/         Backup globale, aggiornamento, healthcheck, smoke test e test ops
compose.yaml     PostgreSQL, backend, worker automazioni, frontend, MCP opzionale
.env.example     Variabili di ambiente di esempio
VERSION          Versione corrente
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

### Android

La build richiede JDK 17 e Android SDK 35; Gradle wrapper incluso.

```bash
cd apps/android
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

Istruzioni, firma release e limiti dichiarati sono in
[apps/android/README.md](apps/android/README.md). Le APK firmate sono pubblicate
nelle [release GitHub](https://github.com/Loreexe/Spendy/releases).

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
# Backend (senza POSTGRES_HOST usa SQLite di test)
cd apps/backend
DJANGO_DEBUG=1 ../../.venv/bin/python manage.py check
DJANGO_DEBUG=1 ../../.venv/bin/python manage.py makemigrations --check --dry-run
DJANGO_DEBUG=1 ../../.venv/bin/python manage.py test

# Frontend e design system
cd apps/frontend && npm run lint && npm run build
python3 design/checks/check_design.py
python3 docs/design/build/check_contrast.py

# Android
cd apps/android
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug

# Script operativi
python3 scripts/check_version.py
python3 scripts/test_check_version.py
python3 scripts/test_backup_global.py
python3 scripts/test_healthcheck.py
python3 scripts/test_mcp_smoke_test.py
bash scripts/test_update.sh
bash scripts/test_mcp_toggle.sh

# Servizio MCP (richiede le dipendenze di apps/mcp/requirements.txt)
cd apps/mcp && python3 -m unittest -v test_server.py
```

Stato verificato per la **0.13.0**: **670 test backend**, **141 test unitari
Android**, lint e build frontend, controlli design e contrasti, `assembleDebug`/
`lintDebug`/`assembleRelease`, script operativi verdi, configurazione Compose
valida; APK `versionCode 24` firmata e verificata. La suite completa del servizio
MCP richiede il pacchetto Python `mcp`. Restano da verificare su device reale la
migrazione Room 8→9 e le prove visive nel browser.

## Gruppi (beta)

Dalla voce **Gruppi** (web) o **Gruppi (beta)** nel menu avatar (Android, solo
modalità server) si gestiscono gruppi con ruoli e inviti, conti di gruppo e cassa
comune, spese condivise con quote, pareggiamenti e richieste di cassa.

- **Inviti:** l'invitato sceglie il conto personale predefinito; gli inviti hanno
  scadenza e possono essere revocati dagli admin.
- **Spese:** fonte unica, conto personale o conto di gruppo. Le spese da conto
  personale generano quote equalitarie, percentuali o a importo fisso (Web); le
  quote possono essere accettate, rifiutate o contestate e un admin decide le
  contestate. Una spesa può essere modificata prima del primo pareggiamento; le
  quote accettate tornano in attesa. Le spese da conto di gruppo non generano
  quote.
- **Cassa e saldi:** ricariche dal conto personale, richieste di prelievo/rimborso
  con approvazione admin (pagamento anche parziale), pareggiamenti tra membri e
  saldo netto per membro.
- **Limiti Android beta:** divisione equalitaria, niente trasferimenti tra conti
  di gruppo, gestione conti limitata all'archiviazione, nessuno storico movimenti
  della cassa, gruppi non disponibili nell'archivio locale e alcune azioni
  amministrative limitate rispetto al web. Dettagli in
  [apps/android/README.md](apps/android/README.md).

## Automazioni periodiche

Dalla pagina **Automazioni** puoi creare due tipi di regola:

- un **versamento periodico** da un conto a un salvadanaio;
- una **spesa ricorrente** da un conto, ad esempio Netflix, l'affitto o la palestra.

L'importo è fisso. La periodicità è personalizzabile: ad esempio ogni 2
settimane, ogni 45 giorni, ogni 3 mesi o ogni anno. Il servizio
`automation-worker` in `compose.yaml` controlla le scadenze ogni minuto; puoi anche
forzare il controllo dalla pagina o con:

```bash
docker compose exec backend python manage.py run_automations
```

Comportamento:

- ogni occorrenza ha una chiave univoca (regola + data prevista), quindi un
  riavvio o un doppio controllo non crea movimenti duplicati;
- una sola occorrenza persa viene recuperata automaticamente con la **data
  originale**; con due o più occorrenze perse l'app chiede quali recuperare e
  salta le altre. Le regole con date molto vecchie vengono materializzate a lotti;
- saldo insufficiente o dati mancanti: l'occorrenza viene saltata con una notifica
  e la regola resta attiva;
- errore tecnico: fino a 3 tentativi con attese crescenti (60, 300 e 900 secondi,
  configurabili con `SPENDY_AUTOMATION_MAX_ATTEMPTS` e
  `SPENDY_AUTOMATION_RETRY_DELAYS`); esauriti i tentativi la regola viene sospesa e
  l'utente avvisato;
- modificare o annullare un movimento generato aggiorna lo stato dell'occorrenza e
  non la riesegue;
- eliminare un salvadanaio rimuove i versamenti collegati ma non le spese
  ricorrenti; in entrambi i casi lo storico delle esecuzioni resta disponibile;
- una spesa ricorrente genera un normale movimento di spesa, quindi entra nella
  dashboard, nel registro e nelle esportazioni;
- per ogni regola si possono scegliere quanti giorni prima avvisare (default 3, `0`
  per disattivare). L'avviso considera i movimenti registrati e le altre automazioni
  attive sullo stesso conto, comprese quelle già scadute; viene ripetuto ogni
  giorno finché il saldo previsto resta insufficiente, una sola volta al giorno per
  occorrenza.

Le notifiche sono per ora **in-app**, nella pagina Automazioni. Canale e preferenze
delle notifiche, parametri definitivi del retry e sorte dello storico alla
cancellazione della regola restano da confermare.

## Investimenti

Dalla pagina **Investimenti** puoi seguire le posizioni e le operazioni del
profilo:

- scegli la **fonte del denaro**: un conto personale oppure un salvadanaio (in
  questo caso il movimento passa dal conto di appoggio, come una spesa dal
  salvadanaio). La fonte si può cambiare senza riscrivere lo storico;
- crea una **posizione** con nome, categoria e identificativo opzionali, quantità e
  prezzo;
- registra **acquisti**, **vendite** e **dividendi**; per gli importi basta
  indicare **due valori su tre** tra quantità, prezzo unitario e controvalore
  totale: il terzo viene calcolato. La commissione è separata;
- se possiedi già una posizione, usa l'**apertura** con costo storico: la fonte non
  cambia e il patrimonio include il costo;
- aggiorna a mano il **prezzo corrente**: il valore corrente è mostrato a parte,
  insieme alla plusvalenza non realizzata; il patrimonio usa il **costo residuo** a
  costo medio ponderato, non il valore di mercato;
- acquisti e vendite possono essere modificati o eliminati, con ricalcolo del costo
  medio e delle plusvalenze; non puoi vendere più di quanto possiedi né portare un
  conto sotto zero;
- quando la quantità scende a zero la posizione viene **archiviata da sola** e
  torna attiva se la riapri; le archiviate si consultano da un'icona accanto al
  titolo «Posizioni». Il dettaglio si apre in sovrimpressione.

Gli acquisti di investimenti **non sono spese**: riducono il saldo del periodo ma
non le uscite. I dividendi sono entrate. Le operazioni di investimento compaiono
anche nel **registro Movimenti in sola lettura**, con il nome della posizione e un
collegamento alla pagina Investimenti; creazione, modifica ed eliminazione restano
nella pagina Investimenti. I loro effetti restano nei totali della dashboard.

Restano fuori da questa release i contributi senza acquisto di quote, le posizioni
a valore manuale (case, fondi pensione, beni senza quantità), i rendimenti
percentuali, i prezzi automatici e lo storico del valore corrente.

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

- il formato della data, il separatore di colonna e il separatore decimale vengono
  **rilevati automaticamente** e si possono correggere dall'anteprima (es.
  `GG-MM-AAAA`, `AAAA-MM-GG`, `;` o `,`, virgola o punto decimale);
- importi senza `€` e senza migliaia; gli interi sono accettati (`150` equivale a
  `150,00`);
- importo positivo = uscita, negativo = entrata;
- la prima riga per data di un **nuovo conto** è la sua apertura e deve essere
  negativa; i conti esistenti ricevono solo movimenti;
- se importi in un conto già esistente, il suo saldo iniziale resta quello già
  registrato: righe più vecchie dell'apertura possono risultare in un saldo
  insufficiente nel passato. Per uno storico completo usa un conto nuovo, che
  l'importazione crea con l'apertura presa dal file;
- i nomi nella colonna `conto` vengono risolti anche tra i **salvadanai** del
  profilo: i movimenti da salvadanaio sono importabili sul salvadanaio attivo
  corrispondente; un salvadanaio nel cestino viene rifiutato con un errore
  dedicato e non viene creato un conto fantasma;
- ogni riga è indipendente: i trasferimenti tra conti sono salvati come righe
  separate per conto e non vengono ricombinati in un unico trasferimento;
- la colonna `categoria` viene confrontata con le categorie del profilo (senza
  corrispondenza finisce su «Altro»); `ora` accetta `HH:MM` o `H:MM` e un valore non
  valido blocca la riga;
- righe identiche nel file o già presenti nell'app sono segnalate come duplicati
  (stesso segno: un'uscita e un'entrata dello stesso importo non lo sono); puoi
  scartarle oppure confermare singolarmente che non lo sono.

### Esportazione

Dal registro movimenti, **Esporta CSV** scarica i movimenti filtrati con le stesse
colonne (inclusa `ora`) e la stessa convenzione di segno dell'importazione, così il
file può essere aperto in un foglio di calcolo o reimportato. La colonna `categoria`
contiene il nome reale della categoria del movimento. I trasferimenti diventano una
riga per conto; i movimenti da salvadanaio vengono esportati anche sul lato
salvadanaio (con il nome del salvadanaio), così il round-trip CSV è completo. Le
operazioni di investimento con un movimento di conto sono incluse nel registro e
nell'export; la pagina Investimenti resta il punto di gestione e ha il suo export
dedicato.

### Backup personale del profilo

Da **Impostazioni → Import ed export** puoi scaricare un archivio ZIP con tutti i
dati del profilo:

- `conti.csv`, `salvadanai.csv`, `movimenti.csv`, `righe.csv`;
- `categorie.csv`, `tag.csv`, `movimento_tag.csv`;
- `automazioni.csv`, `esecuzioni_automazioni.csv`;
- `posizioni.csv`, `operazioni_investimenti.csv`;
- `profilo.json` e `manifest.json` con data, versione, conteggi, checksum SHA-256
  e dimensioni dei file.

Lo schema corrente è il **7**: include ora dei movimenti, icone delle categorie,
colore dei conti e stato dei salvadanai eliminati (`eliminato`, `eliminato_il`,
`transazione_chiusura_uuid`). Gli archivi degli schemi **1–6** restano
ripristinabili con i valori di default previsti (ad esempio salvadanaio attivo).

L'archivio conserva anche le due parti dei trasferimenti, le righe tecniche dei
salvadanai e delle chiusure, le coperture parziali, le posizioni e le operazioni di
investimento (comprese le aperture senza movimento di conto), categorie, tag,
automazioni e storico delle esecuzioni. Può essere ricaricato con **Ripristina un
archivio** su un profilo vuoto: Spendy valida contenuto, tipi, lunghezze,
riferimenti, saldi, unicità e manifest prima di mostrare l'anteprima e scrivere in
modo atomico. Il ripristino è pensato per il passaggio a un altro server; non
sostituisce il backup globale.

## Configurazione di produzione

- Segui la guida di go-live [deploy/GO-LIVE.md](deploy/GO-LIVE.md) per DNS,
  firewall, NPM/TLS, staging, verifiche e rollback.
- Servire l'app tramite **HTTPS** con Nginx Proxy Manager: procedura e header in
  [deploy/npm/README.md](deploy/npm/README.md).
- Impostare `SECURE_COOKIES=1` quando HTTPS è attivo.
- Impostare `SECURE_SSL_REDIRECT=1` se NPM non forza già HTTPS.
- Impostare `DJANGO_SECRET_KEY` con un valore casuale lungo: senza questa variabile
  il backend non parte quando `DJANGO_DEBUG=0`.
- Impostare `DJANGO_ALLOWED_HOSTS` e `CSRF_TRUSTED_ORIGINS` con il dominio reale.
- Impostare `SPENDY_FRONTEND_BIND` con l'IP LAN dell'LXC (non `0.0.0.0`) e limitare
  `TRUSTED_PROXY_CIDRS` all'IP di NPM e alla rete Docker.
- Attivare la **2FA TOTP dell'admin** da Impostazioni → Sicurezza prima
  dell'esposizione.
- Non esporre PostgreSQL.
- Conservare il volume PostgreSQL e includerlo nel backup.
- Non mantenere `SETUP_ALLOWED_CIDRS` aperto alla LAN dopo il primo setup.

Django espone la documentazione OpenAPI solo all'admin; i log dei container ruotano
a 10 MB × 3 file. Le sessioni web durano al massimo 12 ore, scadono dopo 2 ore di
inattività e il cambio password chiude le altre sessioni. Il registro attività è
visibile all'admin con retention di 180 giorni.

Il frontend Nginx invia già `Content-Security-Policy`, `X-Content-Type-Options`,
`X-Frame-Options`, `Referrer-Policy` e `Permissions-Policy`. HSTS va gestito da NPM
per evitare header duplicati.

### Aggiornamento e backup

L'aggiornamento a una release si esegue sull'host con lo script dedicato, che
verifica il tag, crea un backup locale, attiva la pagina di manutenzione,
ricostruisce lo stack, verifica backend/frontend/MCP e fa rollback in caso di
errore:

```bash
./scripts/update.sh --dry-run v0.13.0
./scripts/update.sh v0.13.0
```

Dettagli e limiti in [deploy/README.md](deploy/README.md#aggiornamento-a-una-release).

Per un backup manuale del database, lo script incluso scrive in `backups/` (escluso
da Git), imposta i permessi a `600` e genera un checksum SHA-256:

```bash
./scripts/backup.sh
```

Non lanciare `git add .` con dump o backup presenti nella directory del progetto:
`*.sql`, `*.dump` e `backups/` sono esclusi, ma i file già tracciati restano nella
storia del repository.

### Backup globale automatico

Il backup globale del database e della configurazione, cifrato con age e caricato
su Backblaze B2 tramite rclone, è descritto in [deploy/README.md](deploy/README.md).
Include dump PostgreSQL, `.env`, `compose.yaml`, manifesto con checksum e dimensioni
e un test di ripristino mensile che verifica il manifest prima di ripristinare.
Con `SPENDY_EXTRA_BACKUP_PATHS` include anche configurazione e certificati NPM (o
altri percorsi dell'host) nello stesso bundle cifrato. Lo stato è visibile nella
sezione **Sistema** del pannello admin.

Gli **alert operativi** (backup fallito o troppo vecchio, disco pieno, certificato
TLS in scadenza) sono inviati via webhook ntfy da
`deploy/systemd/spendy-healthcheck.timer` e dalle unità di backup; la
configurazione è in [deploy/README.md](deploy/README.md) § «Alert e monitoraggio».

Per l'accesso iniziale è consigliato **Tailscale**; l'esposizione pubblica richiede
ancora configurazione NPM/TLS, verifica email e monitoraggio perimetrale. La 2FA
TOTP dell'admin è implementata sul web.

## Sicurezza e privacy

- Non inserire mai `.env`, dump del database, backup o dati finanziari reali nel
  repository.
- I segreti vanno conservati fuori dal repository e ruotati se esposti.
- Login e registrazione hanno rate limiting; dopo 5 tentativi falliti per lo stesso
  IP e identificativo, l'accesso resta bloccato per 15 minuti.
- Il database è la fonte di verità: nessun saldo viene mantenuto solo in memoria.
- L'app Android consente anche HTTP verso host pubblici con conferma esplicita e
  avviso rafforzato sul rischio di intercettazione; HTTPS resta raccomandato.
- I tool MCP di import archivio non sono esposti: import ed export dell'archivio
  personale si gestiscono dalla pagina web.

## Limiti attuali

- **Gruppi** sono in beta; su Android mancano alcune funzioni disponibili sul web
  (divisioni a importo/percentuale, trasferimenti tra conti di gruppo, modifica
  completa dei conti, cambio del conto personale nel gruppo, storico movimenti della
  cassa e gruppi in archivio locale).
- Le notifiche sono in-app; notifiche push ed email non sono incluse.
- Le spese ricorrenti usano solo un conto, non un salvadanaio come metodo di
  pagamento; gli importi variabili non sono ancora disponibili.
- Il cambio del conto di appoggio di un salvadanaio non è ancora disponibile.
- Restano fuori dagli investimenti contributi, valore manuale delle posizioni,
  rendimenti percentuali, prezzi automatici e storico del valore corrente.
- L'LXC su Proxmox ospita l'app; configurazione NPM/TLS, verifica email e SSO non
  sono completati. La 2FA TOTP dell'admin è implementata sul web; attivazione e
  verifica visiva in produzione restano da completare.
- Il servizio MCP è implementato e provato in locale, ma non ancora attivato in
  produzione: richiede l'unità host-side per il toggle e la verifica con un client
  reale.
- La migrazione Room 8→9 dell'app Android e le prove visive nel browser non sono
  state verificate su device/emulatore in questa sessione.

## Licenza

Spendy è distribuito sotto **GNU General Public License v3.0** (SPDX:
`GPL-3.0-only`). Vedi il file [LICENSE](LICENSE).

Copyright (C) 2026 Loreexe.
