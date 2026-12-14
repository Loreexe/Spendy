# Spendy

**Gestione delle finanze personali, self-hosted.**

Spendy riunisce conti, movimenti, salvadanai, investimenti, automazioni e spese
condivise in un'app web responsive e in un'app Android nativa. Puoi ospitarla sul
tuo server, senza servizi finanziari esterni e senza integrazioni bancarie.

![CI](https://github.com/Loreexe/Spendy/actions/workflows/ci.yml/badge.svg)![Release](https://img.shields.io/github/v/release/Loreexe/Spendy?label=release)![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)

> **Stato:** release **v0.13.0** (2026-12-14). Design system operativo in
> `design/` con controlli automatici in CI. Storico completo nelle
> [release GitHub](https://github.com/Loreexe/Spendy/releases).

**Vai a:** [Avvio rapido](#avvio-rapido-con-docker) · [Funzionalità](#funzionalità-in-dettaglio) · [Test e controlli](#test-e-controlli) · [Configurazione di produzione](#configurazione-di-produzione) · [Limiti attuali](#limiti-attuali)

## In breve

- **Web + Android:** app web responsive e app Android nativa, con modalità server
  oppure archivio locale cifrato e standalone.
- **Conti e movimenti:** entrate, spese, trasferimenti, categorie con icona, tag,
  data e ora, saldi mai negativi e isolamento tra profili.
- **Salvadanai e investimenti:** obiettivi di risparmio, pagamento di spese dal
  salvadanaio, posizioni con quantità/prezzo, acquisti, vendite, dividendi e
  plusvalenze.
- **Automazioni:** versamenti periodici, spese ricorrenti, periodicità
  personalizzata, avvisi di saldo e recupero delle occorrenze perse.
- **Gruppi (beta):** spese condivise con quote, cassa comune, pareggiamenti,
  inviti e ruoli.
- **Dati e sicurezza:** backup personale e globale, import/export CSV, 2FA TOTP per
  l'admin, registro attività, sessioni con scadenza e servizio MCP opzionale.

## Screenshot

Immagini catturate dall'ambiente demo con dati finti, tema scuro.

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

## Novità 0.13.0

- **Sicurezza:** sessioni web non aggirabili con header `Authorization`
  arbitrari; controllo dell'origine su 2FA, registrazione e pairing; revoca dei
  token MCP al cambio password con revoca dispositivi; pairing solo per utenti
  attivi e invalidato al rifiuto; validazione rigorosa di archivi, avatar, CSV e
  ZIP; `/mcp` bloccato in manutenzione; catalogo MCP verificato all'avvio; rollback
  degli aggiornamenti con verifica del frontend.
- **Integrità dei dati:** saldi protetti su modifica movimenti, eliminazione
  salvadanaio e ripristino dal cestino, con operazioni atomiche e rollback;
  idempotenza e controllo versione atomici; quote, rimborsi, crediti netti e
  notifiche dei gruppi corretti; archivio personale **schema 7** con salvadanai
  eliminati e transazione di chiusura; export/import CSV ridisegnato per i
  salvadanai; backup con verifica di manifest e checksum.
- **Android:** import CSV/archivio transazionali con manifest e validazione,
  migrazioni server↔locale con conferma e mapping UUID, operazioni di investimento
  e dividendi corretti, **Room 9** con ripristino del salvataggio di chiusura,
  saldi locali mai negativi, paginazione completa dei movimenti, logout con revoca
  del token, blocco biometrico dopo un minuto in background, token solo verso
  l'origin del profilo attivo. HTTP resta consentito anche verso host pubblici con
  conferma esplicita e avviso rafforzato (HTTPS raccomandato).
- **Web:** caricamento per pagina con bundle principale ridotto, accessibilità
  migliorata per popover/modali/form, mazzo Conti circolare anche su web mobile,
  conflitti di versione gestiti, «Svuota tutto il cestino» con conteggio reale,
  automazioni recenti e in attesa, modifica delle spese di gruppo e scelta del
  conto personale negli inviti.
- **Operazioni:** controllo versioni su Compose, MCP e Android, smoke test MCP con
  pulizia, healthcheck e alert con exit code corretti, lock su update e toggle.
- **Verifiche:** **670 test backend**, lint/build web e controlli design/contrasti
  verdi, **141 test Android** con lint e build debug/release, script ops verdi. APK
  `versionCode 24`, aggiornabile in place dalla `0.12.2`.
- **Migrazioni:** `finance.0019`, `accounts.0008`, Room 8→9, archivio schema 7
  (compatibile schemi 1–6).

<details>
<summary><strong>Versioni precedenti</strong></summary>

- **0.12.2** — Login web corretto da URL con porta non standard (Nginx inoltra
  l'`Host` completo). Nessuna modifica a API o dati; Android invariato.
- **0.12.1** — Correzioni a saldi, backup e sicurezza: salvadanai protetti,
  backup ripristinabile, reimport CSV senza doppio saldo, CSRF su login/setup,
  throttle password, pairing non utilizzabile dall'admin, lock e controllo
  versione ottimistico. Archivio schema 6.
- **0.12.0** — **Gruppi in beta** su web e Android: ruoli, inviti, conti e cassa,
  spese con quote, pareggiamenti, richieste di cassa e notifiche in-app.
- **0.11.2** — Operazioni di investimento nel registro Movimenti in sola lettura;
  modifica operazioni su Android; ripristino dei salvadanai senza saldo duplicato;
  cestino e archivi più robusti. Migrazione `finance.0016`.
- **0.11.1** — Android: mazzo Conti circolare e FAB sopra la barra inferiore.
- **0.11.0** — Pagina **Conti «Mazzo vivo»** su web e Android: mazzo verticale,
  showroom desktop, colore del conto sincronizzato. Migrazione `finance.0015`,
  Room 8.
- **0.10.0** — Grafico Home esplorabile, conto predefinito dall'ultima spesa,
  ordinamento per ultimo utilizzo, categoria automatica e avviso di nuova versione
  Android.
- **0.9.x** — Server MCP opzionale, 2FA TOTP admin, registro attività, sessioni
  con scadenza, alert operativi e backup esteso.

</details>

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

Poi avvia lo stack:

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
> Docker, che non è considerato localhost. Usa backend e frontend in modalità
> sviluppo, oppure aggiungi temporaneamente la rete bridge Docker a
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

Servono JDK 17 e Android SDK 35; il Gradle wrapper è incluso.

```bash
cd apps/android
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

Istruzioni, firma release e limiti dichiarati sono in
[apps/android/README.md](apps/android/README.md). Le APK firmate sono pubblicate
nelle [release GitHub](https://github.com/Loreexe/Spendy/releases).

## Ambiente demo

Per prove e dimostrazioni è disponibile un database demo con dati finti: conti,
salvadanai, quattro mesi di movimenti, automazioni, cestino e sei posizioni di
investimento. Lo snapshot è in `demo/` ed è escluso da Git.

```bash
./scripts/load_demo.sh
```

Credenziali: `demo@spendy.test` / `Demo-Preview-2026` (admin globale:
`admin` / `Admin-Preview-2026`). Dettagli in [demo/README.md](demo/README.md).

## Funzionalità in dettaglio

### Conti, movimenti e categoria automatica

- Conti personali con nome, tipo e colore modificabili, saldo iniziale e
  archiviazione; il saldo è mostrato tra parentesi accanto al nome.
- Movimenti di entrata, spesa e trasferimento con data, ora, descrizione,
  categoria con icona e tag; modifica e annullamento con cestino e undo.
- Categoria suggerita automaticamente dal profilo con fallback alle regole e ad
  «Altro»; la scelta manuale resta sempre rispettata.
- Saldi mai negativi: ogni operazione che porterebbe un conto o un salvadanaio
  sotto zero viene rifiutata con il saldo disponibile, anche in modalità locale
  Android.
- Ogni account normale ha il proprio spazio finanziario; l'admin globale non ha un
  profilo finanziario.

### Salvadanai

- Salvadanai con conto di appoggio, versamenti, prelievi e pagamento di spese dal
  salvadanaio, anche con copertura parziale dal conto di appoggio.
- Eliminazione con trasferimento del saldo residuo; il ripristino dal cestino
  annulla il movimento di chiusura.
- Il cambio del conto di appoggio non è ancora disponibile.

### Gruppi (beta)

- **Inviti:** l'invitato sceglie il conto personale predefinito; gli inviti hanno
  scadenza e possono essere revocati dagli admin.
- **Spese:** fonte unica, conto personale o conto di gruppo. Le spese personali
  generano quote equalitarie, percentuali o a importo fisso; un admin decide le
  quote contestate. Le spese possono essere modificate prima del primo
  pareggiamento e le quote accettate tornano in attesa.
- **Cassa e saldi:** ricariche dal conto personale, richieste di prelievo/rimborso
  con approvazione admin (anche parziale), pareggiamenti tra membri e saldo netto
  per membro.
- **Android beta:** solo modalità server, divisione equalitaria, niente
  trasferimenti tra conti di gruppo, gestione conti limitata all'archiviazione,
  nessuno storico movimenti della cassa e gruppi assenti dall'archivio locale.
  Dettagli in [apps/android/README.md](apps/android/README.md).

### Automazioni periodiche

Dalla pagina **Automazioni** puoi creare:

- un **versamento periodico** da un conto a un salvadanaio;
- una **spesa ricorrente** da un conto, ad esempio abbonamenti, affitto o palestra.

L'importo è fisso e la periodicità è personalizzabile (ogni 2 settimane, ogni 45
giorni, ogni 3 mesi, ogni anno...). Il servizio `automation-worker` in
`compose.yaml` controlla le scadenze ogni minuto; puoi forzare un controllo anche
con:

```bash
docker compose exec backend python manage.py run_automations
```

Comportamento:

- ogni occorrenza ha una chiave univoca (regola + data prevista), quindi un
  riavvio o un doppio controllo non crea duplicati;
- una sola occorrenza persa viene recuperata con la data originale; con due o più
  occorrenze perse l'app chiede quali recuperare. Le regole con date molto vecchie
  vengono materializzate a lotti;
- saldo insufficiente o dati mancanti: l'occorrenza viene saltata con una
  notifica e la regola resta attiva;
- errore tecnico: fino a 3 tentativi con attese crescenti (60, 300, 900 secondi,
  configurabili con `SPENDY_AUTOMATION_MAX_ATTEMPTS` e
  `SPENDY_AUTOMATION_RETRY_DELAYS`); esauriti i tentativi la regola viene sospesa;
- modificare o annullare un movimento generato aggiorna l'occorrenza senza
  rieseguirla;
- eliminare un salvadanaio rimuove i versamenti collegati ma non le spese
  ricorrenti;
- per ogni regola si possono scegliere i giorni di avviso anticipato (default 3,
  `0` per disattivare). L'avviso considera i movimenti registrati e le altre
  automazioni attive sullo stesso conto, comprese quelle già scadute.

Le notifiche sono per ora in-app nella pagina Automazioni; canale e preferenze
delle notifiche restano da definire.

### Investimenti

- Scegli la **fonte del denaro**: un conto personale o un salvadanaio (in questo
  caso il movimento passa dal conto di appoggio). La fonte si può cambiare senza
  riscrivere lo storico.
- Crea posizioni con nome, categoria e identificativo opzionali; registra
  acquisti, vendite e dividendi indicando due valori su tre tra quantità, prezzo
  unitario e controvalore totale (il terzo viene calcolato). La commissione è
  separata.
- Per posizioni già possedute usa l'apertura con costo storico; aggiorna a mano il
  prezzo corrente. Il valore corrente è mostrato a parte con la plusvalenza non
  realizzata, mentre il patrimonio usa il costo residuo a costo medio ponderato.
- Acquisti e vendite sono modificabili con ricalcolo di costo medio e plusvalenze;
  non puoi vendere più di quanto possiedi né portare un conto sotto zero.
- Quando la quantità scende a zero la posizione viene archiviata da sola e torna
  attiva se la riapri. Le operazioni compaiono anche nel registro Movimenti in
  sola lettura, con collegamento alla pagina Investimenti; gli acquisti non sono
  spese, i dividendi sono entrate.

Restano fuori contributi senza acquisto di quote, posizioni a valore manuale,
rendimenti percentuali, prezzi automatici e storico del valore corrente.

### Importazione ed esportazione movimenti

Da **Impostazioni → Import ed export** puoi scaricare un modello CSV e caricare il
registro storico. Il file viene analizzato **prima** di scrivere: le righe con
errori si correggono o si scartano e la conferma scrive in modo atomico.

Il CSV è UTF-8 con queste colonne (`ora` è facoltativa; se manca vale 12:00):

```csv
data;descrizione;categoria;conto;importo;ora
25-11-2026;Spesa di prova;esempio;Contanti;12,50;12:30
25-11-2026;Entrata di prova;esempio;Contanti;-100,00;09:00
```

Regole principali:

- formato data, separatore di colonna e separatore decimale vengono rilevati
  automaticamente e si possono correggere dall'anteprima;
- importi senza `€` e senza migliaia; gli interi sono accettati (`150` equivale a
  `150,00`); positivo = uscita, negativo = entrata;
- la prima riga per data di un nuovo conto è la sua apertura e deve essere
  negativa; i conti esistenti ricevono solo movimenti;
- i nomi nella colonna `conto` vengono risolti anche tra i **salvadanai** del
  profilo: un salvadanaio attivo viene movimentato correttamente, uno nel cestino
  viene rifiutato con errore dedicato senza creare conti fantasma;
- ogni riga è indipendente: i trasferimenti tra conti restano righe separate per
  conto e non vengono ricombinati in un unico trasferimento;
- la categoria viene confrontata con quelle del profilo (senza corrispondenza
  finisce su «Altro»); `ora` accetta `HH:MM` o `H:MM`;
- righe identiche nel file o già presenti sono segnalate come duplicati (un'uscita
  e un'entrata dello stesso importo non lo sono) e si possono scartare o
  confermare come non duplicate.

Da **Esporta CSV** scarichi i movimenti filtrati con le stesse colonne e la stessa
convenzione di segno. I trasferimenti diventano una riga per conto; i movimenti da
salvadanaio vengono esportati anche sul lato salvadanaio, così il file può essere
reimportato. Le operazioni di investimento con movimento di conto sono incluse nel
registro e nell'export; la pagina Investimenti ha il suo export dedicato.

### Backup personale del profilo

Da **Impostazioni → Import ed export** scarichi un archivio ZIP con:

- `conti.csv`, `salvadanai.csv`, `movimenti.csv`, `righe.csv`;
- `categorie.csv`, `tag.csv`, `movimento_tag.csv`;
- `automazioni.csv`, `esecuzioni_automazioni.csv`;
- `posizioni.csv`, `operazioni_investimenti.csv`;
- `profilo.json` e `manifest.json` con data, versione, conteggi, checksum SHA-256
  e dimensioni dei file.

Lo schema corrente è il **7**: include ora dei movimenti, icone delle categorie,
colore dei conti e stato dei salvadanai eliminati (`eliminato`, `eliminato_il`,
`transazione_chiusura_uuid`). Gli archivi degli schemi **1–6** restano
ripristinabili con i valori di default previsti.

Il backup conserva anche le due parti dei trasferimenti, le righe tecniche dei
salvadanai e delle chiusure, le coperture parziali, le posizioni e le operazioni di
investimento (comprese le aperture senza movimento), categorie, tag, automazioni e
storico delle esecuzioni. **Ripristina un archivio** accetta un profilo vuoto:
Spendy valida contenuto, tipi, lunghezze, riferimenti, saldi, unicità e manifest
prima di mostrare l'anteprima e scrivere in modo atomico.

Il backup personale serve per il passaggio a un altro server; non sostituisce il
backup globale del database.

### MCP (opzionale)

Il servizio MCP collega client come Claude Code o Hermes a Spendy tramite token per
client, permessi per singola operazione, audit e tag AI sui movimenti scritti
dall'agente. Procedura in [deploy/README.md](deploy/README.md) § «4ter. Servizio
MCP»; configurazione client in [apps/mcp/README.md](apps/mcp/README.md).

I tool MCP di import archivio non sono esposti: import ed export dell'archivio
personale si gestiscono dalla pagina web.

## Stack e struttura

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

```text
apps/
  backend/       Django + DRF, autenticazione, API finance e gruppi
  frontend/      React + TypeScript, build servita da Nginx
  android/       App Android Kotlin + Jetpack Compose
  mcp/           Servizio MCP opzionale (Streamable HTTP)
design/          Design system operativo: token, componenti, layout, verifiche
docs/            Screenshot e tavole del design system
deploy/          Guide go-live/NPM, unità systemd, backup e MCP
scripts/         Backup, aggiornamento, healthcheck, smoke test e test ops
compose.yaml     PostgreSQL, backend, worker automazioni, frontend, MCP opzionale
.env.example     Variabili di ambiente di esempio
VERSION          Versione corrente
```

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
Android**, lint e build frontend, controlli design e contrasti, build
debug/release, script operativi verdi e configurazione Compose valida. APK
`versionCode 24` firmata e verificata. La suite del servizio MCP richiede il
pacchetto Python `mcp`. Restano consigliate una prova su device della migrazione
Room 8→9 e un'ispezione visiva nel browser.

## Configurazione di produzione

- Segui la guida [deploy/GO-LIVE.md](deploy/GO-LIVE.md) per DNS, firewall,
  NPM/TLS, staging, verifiche e rollback.
- Servi l'app tramite **HTTPS** con Nginx Proxy Manager: procedura e header in
  [deploy/npm/README.md](deploy/npm/README.md).
- Imposta `SECURE_COOKIES=1` quando HTTPS è attivo e `SECURE_SSL_REDIRECT=1` se NPM
  non forza già HTTPS.
- Imposta `DJANGO_SECRET_KEY` con un valore casuale lungo: senza questa variabile il
  backend non parte quando `DJANGO_DEBUG=0`.
- Imposta `DJANGO_ALLOWED_HOSTS` e `CSRF_TRUSTED_ORIGINS` con il dominio reale.
- Imposta `SPENDY_FRONTEND_BIND` con l'IP LAN dell'LXC (non `0.0.0.0`) e limita
  `TRUSTED_PROXY_CIDRS` all'IP di NPM e alla rete Docker.
- Attiva la **2FA TOTP dell'admin** da Impostazioni → Sicurezza prima
  dell'esposizione.
- Non esporre PostgreSQL, conserva il volume e includilo nel backup.
- Non mantenere `SETUP_ALLOWED_CIDRS` aperto alla LAN dopo il primo setup.

Django espone la documentazione OpenAPI solo all'admin; i log dei container ruotano
a 10 MB × 3 file. Le sessioni web durano al massimo 12 ore, scadono dopo 2 ore di
inattività e il cambio password chiude le altre sessioni. Il registro attività è
visibile all'admin con retention di 180 giorni.

Il frontend Nginx invia già `Content-Security-Policy`, `X-Content-Type-Options`,
`X-Frame-Options`, `Referrer-Policy` e `Permissions-Policy`; HSTS va gestito da NPM.

### Aggiornamento e backup

L'aggiornamento si esegue sull'host con lo script dedicato, che verifica il tag,
crea un backup locale, attiva la manutenzione, ricostruisce lo stack, verifica
backend/frontend/MCP e fa rollback in caso di errore:

```bash
./scripts/update.sh --dry-run v0.13.0
./scripts/update.sh v0.13.0
```

Dettagli e limiti in
[deploy/README.md](deploy/README.md#aggiornamento-a-una-release).

Per un backup manuale del database, lo script scrive in `backups/` (escluso da
Git), imposta i permessi a `600` e genera un checksum SHA-256:

```bash
./scripts/backup.sh
```

Non lanciare `git add .` con dump o backup nella directory del progetto: `*.sql`,
`*.dump` e `backups/` sono esclusi, ma i file già tracciati restano nella storia.

### Backup globale automatico

Il backup globale di database e configurazione, cifrato con age e caricato su
Backblaze B2 tramite rclone, è descritto in
[deploy/README.md](deploy/README.md). Include dump PostgreSQL, `.env`,
`compose.yaml`, manifesto con checksum e dimensioni e un test di ripristino mensile
che verifica il manifest prima di ripristinare. Con `SPENDY_EXTRA_BACKUP_PATHS`
include anche configurazione e certificati NPM (o altri percorsi dell'host) nello
stesso bundle cifrato. Lo stato è visibile nella sezione **Sistema** dell'admin.

Gli **alert operativi** (backup fallito o troppo vecchio, disco pieno, certificato
TLS in scadenza) sono inviati via webhook ntfy da
`deploy/systemd/spendy-healthcheck.timer` e dalle unità di backup; configurazione
in [deploy/README.md](deploy/README.md) § «Alert e monitoraggio».

Per l'accesso iniziale è consigliato **Tailscale**; l'esposizione pubblica richiede
ancora configurazione NPM/TLS, verifica email e monitoraggio perimetrale. La 2FA
TOTP dell'admin è implementata sul web.

## Sicurezza e privacy

- Non inserire mai `.env`, dump del database, backup o dati finanziari reali nel
  repository.
- Conserva i segreti fuori dal repository e ruotali se esposti.
- Login e registrazione hanno rate limiting: dopo 5 tentativi falliti per lo stesso
  IP e identificativo, l'accesso resta bloccato per 15 minuti.
- Il database è la fonte di verità: nessun saldo viene mantenuto solo in memoria.
- L'app Android consente anche HTTP verso host pubblici con conferma esplicita e
  avviso rafforzato; HTTPS resta raccomandato.

## Limiti attuali

- **Gruppi (beta):** su Android mancano alcune funzioni disponibili sul web
  (divisioni a importo/percentuale, trasferimenti tra conti di gruppo, modifica
  completa dei conti, cambio del conto personale nel gruppo, storico movimenti
  della cassa e gruppi in archivio locale).
- Notifiche push ed email non sono incluse: le notifiche sono in-app.
- Le spese ricorrenti usano solo un conto, non un salvadanaio come metodo di
  pagamento; gli importi variabili non sono disponibili.
- Il cambio del conto di appoggio di un salvadanaio non è disponibile.
- Restano fuori dagli investimenti contributi, valore manuale delle posizioni,
  rendimenti percentuali, prezzi automatici e storico del valore corrente.
- L'LXC su Proxmox ospita l'app; configurazione NPM/TLS, verifica email e SSO non
  sono completati. La 2FA TOTP dell'admin è implementata sul web; attivazione e
  verifica visiva in produzione restano da completare.
- Il servizio MCP è implementato e provato in locale, ma non ancora attivato in
  produzione: richiede l'unità host-side per il toggle e la verifica con un client
  reale.

## Licenza

Spendy è distribuito sotto **GNU General Public License v3.0** (SPDX:
`GPL-3.0-only`). Vedi il file [LICENSE](LICENSE).

Copyright (C) 2026 Loreexe.
