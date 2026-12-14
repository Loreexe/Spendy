# Verifiche

Controlli **esistenti** e realmente eseguibili. Non tutti sono automatici: quelli manuali vanno
dichiarati come tali. Lo stato riportato è l'ultima esecuzione conosciuta, non una promessa.

> **Release 0.8.4 (2026-11-11, pubblicata):** backend e web sono **verificati**;
> Android è **compilato e testato** ma **non provato su device/emulatore**. Gli esiti sono nella
> sezione dedicata; i limiti sono dichiarati e non vanno nascosti.
> **Release 0.8.6 (2026-11-13, pubblicata):** nuovo flusso movimento verificato su web (browser,
> creazione/eliminazione e modifica) e su Android (build, 31 test unitari, `lintDebug`, prova
> visuale sul telefono RMX5061 per i quattro passi). Il backend non è stato modificato.
>
> **Rifiniture 2026-12-01 (DC-125…127, non rilasciate):** backend **453 test verdi**, web
> `lint`/`build` verdi, Android `compileDebugKotlin`, **49 test unitari** e `lintDebug` verdi.
> **Ispezione visiva web non eseguita** in questa sessione perché il browser in-app non era
> collegato; nessuna baseline visiva aggiunta.
>
> **Nota 2026-12-02:** `DESIGN.md` e `design/*` sono stati aggiornati per DC-128; le note «in sola
> lettura» nelle sezioni storiche si riferiscono alle sessioni precedenti e non valgono più.
> **Conti «Mazzo vivo» (2026-12-02):** web verificato con ispezione 1440/390 px nei due temi,
> showroom compatto 761–900 px, interazioni, tastiera/focus e reduced motion; Android build/test/lint
> verde e prova visiva sul device eseguita e approvata. Release `0.11.0` pubblicata. Dettagli nella sezione Fase U.

## Gruppi — web (2026-12-04, DC-130)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Typecheck + build | `cd apps/frontend && npm run lint && npm run build` | **verde** (solo warning preesistente sui chunk >500 kB) |
| Design e contrasti | `python3 design/checks/check_design.py`; `python3 docs/design/build/check_contrast.py` | **verdi**: nessun colore/durata/raggio grezzo nei nuovi CSS; coppie AA |
| Flussi API principali | database demo temporaneo in `/tmp`, backend e Vite locali | **verde**: creazione gruppo, invito e accettazione, conto di gruppo e ricarica, spesa personale con quota, accettazione quota, pareggiamento |
| Ispezione visiva browser | browser in-app | **non eseguita**: nessun browser allegato alla sessione; verificare 1440/390 px nei due temi prima della release |
| Test frontend automatici | — | non esistono nel repository; non aggiunti |

## Gruppi — Android beta (2026-12-04, DC-131)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Compilazione | `:app:compileDebugKotlin` | **verde** |
| Test unitari | `:app:testDebugUnitTest` | **74 test**, 0 failure/error; 6 nuovi su ripartizione equalitaria e parsing DTO gruppi |
| Lint | `:app:lintDebug` | **0 errori**, 16 warning preesistenti |
| Build | `:app:assembleDebug`, `:app:assembleRelease` | **verdi**; APK release firmata `Spendy-0.12.0.apk` (`versionCode 21`) |
| Prova su device/emulatore | — | **non eseguita**: nessun device ADB collegato; la UI Compose non è verificata a runtime |
| Modalità | server | i gruppi sono nascosti in archivio locale; la voce è nel menu avatar come «Gruppi (beta)» |
| Limiti dichiarati | — | divisione equalitaria, niente trasferimenti tra conti di gruppo, archiviazione conti senza modifica completa, niente conto personale nel gruppo, niente storico movimenti cassa, niente gruppi in locale |

## Fase U — Pagina Conti «Mazzo vivo» (DC-128, implementata e rilasciata nella 0.11.0 il 2026-12-02; web e Android verificati)

**Stato al 2026-12-02:** UI **implementata e pubblicata** in web e Android (release `0.11.0`), **revisioni 1–3 incluse** (sfondo
continuo, barra per conto senza legenda, ventaglio ordinato, colori selezionabili e sincronizzati,
rotella/trackpad web, skeleton coerenti). Il **web è verificato** con lint/build, controlli design,
ispezione 1440/390 px nei due temi, showroom compatto 761–900 px, viewport basso 390×740,
interazioni, colori, rotella, skeleton, tastiera/focus trap e reduced motion. **Android** è
compilato e testato (**66 test**, `assembleDebug`/`lintDebug` verdi), l'APK `versionCode 18` è
firmata con la chiave di release ed è **pubblicata**; la **prova visiva sul device è stata eseguita
e approvata dall'utente**. Release `0.11.0` pubblicata il 2026-12-02. Le checklist qui sotto restano i
criteri; gli esiti sono nelle tabelle «Esiti».

### Web — U1/U3

| Controllo | Prova richiesta | Criterio |
| --- | --- | --- |
| Build e controlli | `cd apps/frontend && npm run lint && npm run build`; `python3 design/checks/check_design.py`; `python3 docs/design/build/check_contrast.py` | verdi, nessun colore/durata grezza nei nuovi componenti |
| 1440×900, tema scuro e chiaro | showroom con rail, scena/ventaglio, dettaglio/azioni; click su carta e rail; modali Nuovo/Modifica/Archiviati | selezione, dettaglio, alone e conteggi coerenti; oggetti scuri in entrambi i temi |
| 390×844, tema scuro e chiaro | mazzo verticale: snap, carta presa/sollevata/di lato/sotto, carte sotto che salgono, foglio Tutti i conti, archiviati, FAB | nessun attraversamento; nessuno scroll orizzontale; bottom bar e safe area rispettate |
| 761–900 px | showroom compatto | rail, scena e dettaglio leggibili; nessun nuovo breakpoint |
| Tastiera | Tab su carte e rail, Enter/Spazio, focus visibile, `Esc` in modali/fogli, focus trap e ritorno | tutti i comandi raggiungibili; focus non perso |
| Reduced motion | `prefers-reduced-motion: reduce` | nessuna coreografia né scroll morbido; stato finale e contenuti accessibili |
| Confronto anteprima | affiancamento a `.preview/mazzo-vivo.html` e agli storyboard `.preview/mazzo-vivo/*.png` (locali, esclusi da Git) | differenze visive e di movimento dichiarate, non nascoste |
| Materiali | testo informativo `--object-ink` sulle carte e `--object-ink-warm` sul portafoglio a **0,90**; brand/watermark a **0,55** decorativo; nessun testo su `--mat-*-3`, `--chip-*`, `--aura-*` | AA del testo informativo (minimo 5,38:1 su `--mat-green-2`); il brand non è soggetto ad AA |
| Stati | caricamento, vuoto, errore, busy delle modali | skeleton/empty/errore coerenti; nessuna didascalia |

Nota U1: la query `@media (max-width: 760px) and (max-height: 740px)` è un'**eccezione geometrica**
(riduce spaziature/altezze sui viewport bassi), non un nuovo breakpoint di layout; la regola 760/900
resta invariata. Verificare che non compaiano altri breakpoint di larghezza.

### Esiti web (2026-12-02)

| Controllo | Esito |
| --- | --- |
| Build e lint | `cd apps/frontend && npm run lint && npm run build` **verdi** (solo warning preesistente sui chunk >500 kB) |
| Controlli design | `check_design.py`: **OK**, 30 token condivisi DC-128, 2 divergenze note preesistenti; `check_contrast.py`: **tutte le coppie AA**, minimo 5,38:1 per `--object-ink` al 90% su `--mat-green-2`, 8,52:1 per `--object-ink-warm` sul portafoglio; brand 0,55 escluso perché decorativo |
| 1440×900 (e 1000), scuro e chiaro | showroom con rail, ventaglio, dettaglio/azioni; **sfondo continuo senza pannello** (`backgroundColor` trasparente); **barra con 4 sezioni, una per conto**, colori dei materiali, **nessuna legenda**; materiali scuri anche nel tema chiaro; screenshot temporanei `revision-web-dark-1440.png` e `revision-web-light-1440.png` |
| Ventaglio ordinato | selezionando il **primo** conto gli altri stanno a destra; selezionando il **secondo** il primo è a sinistra e gli altri a destra; selezionando l'**ultimo** tutti gli altri sono a sinistra; il selezionato resta al centro, sollevato e davanti; tutti i conti attivi sono presenti |
| 390×844, scuro e chiaro | mazzo verticale, totale/**barra per conto senza legenda**/Tutti i conti, dettaglio, azioni, puntini, FAB e bottom bar; 4 sezioni; nessun overflow orizzontale (`scrollWidth` = viewport); screenshot temporanei `revision-web-dark-390.png` e `revision-web-light-390.png` |
| 761–900 px | showroom compatto con rail e scena affiancati, dettaglio **sotto** la scena, ventaglio dentro la colonna; provati 761 e 800 px, nessun overflow; 760 px passa correttamente al mazzo |
| Viewport basso | 390×740: mazzo, dettaglio e FAB sopra la bottom bar, nessun taglio; eccezione geometrica attiva |
| Interazioni | click su carta del ventaglio e su riga del rail; apertura modali Nuovo/Archiviati, foglio Tutti i conti, azione archivio, conferma eliminazione con annullamento/ripristino; conto nuovo mai usato mostrato come **Mai**; dataset demo 4 attivi + 1 archiviato; **revisione 1**: barra a 4 sezioni senza legenda, ventaglio ordinato e sfondo continuo verificati |
| Colori selezionabili | nel form di modifica compaiono Cognac/Foresta per i contanti e Verde/Blu/Prugna per le carte; il salvataggio di Blu ha aggiornato l'API e il materiale della carta; colore ripristinato dopo la prova |
| Scroll web | rotella/trackpad sulla scena: due eventi ravvicinati hanno portato da Carta viaggi a Carta principale senza attendere la fine della transizione; nessuno scroll di pagina |
| Skeleton | desktop: rail + 4 carte + dettaglio; mobile: summary, barra a 4 segmenti, stack, info/azioni e FAB; compatto: dettaglio sotto la scena; screenshot temporanei `revision3-skeleton-*` |
| Tastiera e focus | Enter/Spazio su rail e carte; Tab confinato nelle modali/fogli; `Esc` chiude e riporta il focus al trigger; scroll di pagina bloccato durante la modale e ripristinato |
| Reduced motion | con `prefers-reduced-motion: reduce` niente coreografia né transizioni; mazzo a stack statico, cambio conto/dettaglio allo snap; showroom e modali senza animazioni |
| Confronto anteprima | identità, oggetti, palette, gerarchia e gesto verificati a 1440/390 px; differenze dichiarate: dati demo diversi, resa nativa Compose, dettaglio sotto nello showroom compatto, nessuna baseline visiva nel repository |
| Limiti | nessuna prova con screen reader reale; nessuna baseline visiva versionata; il dataset demo non è reale; la build è servita da Vite dev, non produzione |

### Android — U2/U3

| Controllo | Prova richiesta | Criterio |
| --- | --- | --- |
| Build/test/lint | `cd apps/android && ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` | verdi; nessuna dipendenza nuova |
| Test unitari | path del mazzo, `lastUsedAt` server/locale, ordinamento, riduzione del movimento | coperti e verdi |
| Mazzo | presa/sollevamento/lato/sotto, snap, nessun attraversamento, carte sotto che salgono, alone, dettaglio | corrisponde all'anteprima nella resa Compose |
| Fogli e dialog | Tutti i conti, Archiviati, azioni, dialog conto, conferme | focus/back, safe area, eliminazione consentita |
| Device | installazione APK e **prova visiva dell'utente sul telefono** | eseguita e approvata prima della release; TalkBack e scala font dichiarati |
| Temi e reduced motion | scuro/chiaro/Sistema; animazioni di sistema disattivate | oggetti scuri in entrambi i temi; nessuna coreografia con reduced motion |

### Esiti Android (2026-12-02)

| Controllo | Esito |
| --- | --- |
| Build/test/lint | `./gradlew --offline :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` **BUILD SUCCESSFUL**; debug e release prodotti |
| Test unitari | **66 test, 0 fallimenti, 0 saltati**; includono `DeckMotion` (anche gesto all'indietro), `AccountVisuals` (colori), `LastUsed`, mapping `lastUsedAt`/`color` server/locale e API |
| Lint | **0 errori, 16 warning** (baseline: risorse inutilizzate, manifest, offset Compose, icona adattiva); nessun warning nei nuovi file Conti |
| APK | firmata con la chiave di release (certificato SHA-256 `7F:67:3B:8F:…:4B:EA:0D`), `versionCode 18`/`versionName 0.11.0`, zipalign OK, verifica APK v3 OK; SHA-256 APK **58af7dbccb698d0c728e2d55e6e26a82d5bc2dd580298f6e4b265e4bbb7c0967** (revisioni 1–3 + wallet contenuto, aggiornamento in place dalla 0.10.0 e dalle 0.11.0/14–17); **pubblicata** il 2026-12-02 come `Spendy-0.11.0.apk` |
| Device | **eseguita e approvata dall'utente** sul telefono; TalkBack, scala font e gesti restano dichiarati come limiti |
| Codice | mazzo **bidirezionale**, **nome del conto** su carte/portafogli, **logo Spendy reale**, materiali, **barra per conto senza legenda a 6 dp**, ultimo utilizzo, fogli, dialog, riduzione del movimento implementati e verificati a livello di test/compilazione; la resa Compose non è un confronto pixel col browser |
| Limiti | i `ModalBottomSheet` usano l'animazione Material 3 di sistema, non la durata custom 150–200 ms; TalkBack, scala font e gesti su device restano dichiarati come limiti della verifica |

### Controlli automatici e artefatti

| Controllo | Esito |
| --- | --- |
| `python3 design/checks/check_design.py` | **verde**: 30 token standard × 2 temi, 30 token condivisi DC-128, parità materiali/inchiostro/motion, 2 divergenze note già documentate (danger/warn chiaro) |
| `python3 docs/design/build/check_contrast.py` | **verde**: 12 coppie semantiche × 2 temi + 8 basi carte e 6 basi portafoglio con inchiostro informativo al **90%**; minimo **5,38:1** (`--object-ink` su `--mat-green-2`), `--object-ink-warm` minimo 8,52:1; brand/watermark al 55% escluso perché decorativo |
| Backend mirato | `finance.test_last_used` **9 test verdi** + `finance.test_account_color` **6 test verdi** (creazione, default, foresta, colore errato, modifica, cambio tipo); la suite completa non è stata rieseguita in questa sessione (backend non toccato oltre al nuovo campo; 453 test verdi nella 0.10.0) |
| Build web | `npm run lint` e `npm run build` **verdi** |
| Verifica visiva web | eseguita a 1440/390 px nei due temi, 761/800/760 e 390×740; screenshot temporanei in `/tmp/opencode/spendy-preview/`, nessuna baseline nel repository |

Limite del controllo: `check_design.py` verifica i colori grezzi nei CSS/TSX e la parità dei token
Android, ma **non** rileva `Color.White`/`Color.Black` usati nelle velature Compose.
`check_contrast.py` misura il testo informativo degli oggetti al **90%**; il **brand/watermark
SPENDY** al **55%** è decorativo e non è soggetto ad AA. La posizione effettiva del testo sul
materiale resta una verifica manuale. Le divergenze sono annotate in
[`platform-matrix.md`](./platform-matrix.md) e [`decisions.md`](./decisions.md).

## Comandi

| Controllo | Comando | Verifica | Stato 2026-12-02 |
| --- | --- | --- | --- |
| Typecheck + build web | `cd apps/frontend && npm run lint && npm run build` | TypeScript e bundle di produzione | **verde** (Conti «Mazzo vivo»; unico warning preesistente sui chunk >500 kB) |
| Contrasti AA token | `python3 docs/design/build/check_contrast.py` | 12 coppie testo/sfondo x 2 temi + 8 basi carte + 6 basi portafoglio, inchiostro informativo al 90% | **verde** (tutte AA; minimo 5,38:1) |
| Controlli design system | `python3 design/checks/check_design.py` | token obbligatori e condivisi DC-128 (materiali, inchiostro, motion), colori grezzi nei CSS, mirror JS/HTML, parità web↔Android, raggi, durate | **verde** (0 violazioni, 2 divergenze note documentate) |
| Versione allineata | `python3 scripts/check_version.py` (+ test dello script) | `VERSION` = package/Android | **verde**: 0.11.0 allineato (APK pubblicata) |
| Backend | `cd apps/backend && python manage.py test` | suite Django | **verde**: **459 test** (2026-12-02, release 0.11.0), inclusi i mirati `finance.test_last_used` e `finance.test_account_color` |
| Android build/test/lint | `cd apps/android && ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` | compilazione Compose, test unitari, lint, APK debug/release | **verde** (2026-12-02: **66 test**, 0 errori lint, 16 warning baseline, debug+release, `versionCode 18`); prova visiva sul device eseguita e approvata dall'utente |
| Tavola grafica | `python3 docs/design/build/build_html.py` + cattura CDP (`docs/design/README.md`) | rigenerazione della rappresentazione | **non rigenerata** in questa sessione: la tavola statica descrive ancora la 0.8.3 |
| CI | `.github/workflows/ci.yml` (job `version`, `design-system`, `backend`, `frontend`), `android.yml` | gli stessi controlli in CI | il job `design-system` è nuovo: vale dal prossimo push, non eseguito qui |

## Verifica visiva eseguita (2026-11-10, percorso Profilo)

Verifica della prima applicazione concreta (`InlineMessage` nel Profilo), su server demo già attivo:

- Login reale su `http://127.0.0.1:5173` con l'utente demo, navigazione a `/account`, Chromium
  headless 156 via CDP (DevTools Protocol), screenshot temporanei poi rimossi (nessuna baseline
  aggiunta al repository).
- **390×844 (mobile), tema scuro e chiaro**: bottom bar fissa con icone + etichette e
  `safe-area`, form a colonna, nessun overflow orizzontale della pagina.
- **1440×900 (desktop), tema scuro**: topbar con 6 voci + avatar, contenuto entro `max-width`
  1080 px, campi su due colonne, footer con versione.
- **Temi**: il profilo demo ha il tema **chiaro** salvato; per la cattura scura il tema è stato
  applicato a runtime con `data-theme` (non salvato nel profilo). Sfondo letto da
  `getComputedStyle`: `rgb(11, 15, 13)` scuro, `rgb(244, 247, 245)` chiaro. Il cambio tema tramite
  l'interfaccia Impostazioni non è stato provato in questa sessione.
- **Stato di errore verificato** (non solo per equivalenza di markup): inviato il form «Cambia
  password» con password attuale errata; il backend ha risposto con l'errore validato e il Profilo ha
  mostrato `<InlineMessage tone="error">` («La password attuale non è corretta.») con colori letti da
  `getComputedStyle`: `rgb(242, 109, 109)` su `rgb(42, 21, 24)`, cioè `--danger` su `--danger-soft`
  del tema scuro; bottom bar non sovrapposta al messaggio.
- **Tono success non riprodotto** in questa sessione: produce lo stesso markup `.notice success` già
  usato in tutta l'app e il CSS è identico a quello precedente (solo spostato di file).
- **Non verificato**: client Android (nessuna build/emulatore in questa sessione).
- **Nota ambiente demo**: per le azioni autenticate usare `http://localhost:5173`, non
  `http://127.0.0.1:5173`: `CSRF_TRUSTED_ORIGINS` predefinito contiene `localhost:5173`, mentre da
  `127.0.0.1` le POST/PATCH autenticate falliscono con errore CSRF (comportamento preesistente, non
  introdotto da questa modifica).

Controllo negativo del `check_design.py`: aggiungendo temporaneamente una regola con colore grezzo,
raggio `999px` e durata `120ms`, lo script ha rilevato 3 violazioni ed è uscito con codice 1; il file
è stato ripristinato (hash verificato). Il controllo quindi non è un falso positivo permanente.

## Home — rifiniture da critique (2026-11-12, non rilasciate)

Critique Impeccable con due assessment isolati (design review + detector/evidenza browser) sulla **sola Home web**; correzioni approvate dall'utente e applicate in questa sessione. Verifiche eseguite sul server demo con Chromium headless 156 via CDP, viewport 1440×900, 768×1024 e 390×844, temi scuro e chiaro; nessuna baseline visiva aggiunta al repository.

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Typecheck + build web | `cd apps/frontend && npm run lint && npm run build` | **verde** |
| Contrasti AA token | `python3 docs/design/build/check_contrast.py` | **verde**: tutte le coppie ≥ 4.5:1 |
| Controlli design system | `python3 design/checks/check_design.py` | **verde**: 0 violazioni (2 divergenze note) |
| Detector Impeccable | `impeccable detect --json` su `DashboardPage.tsx` e `Charts.tsx` | **0 finding** (62 regole); il detector non legge CSS/JSX inline → falsi negativi possibili |
| 390×844 — overflow | `documentElement.scrollWidth` vs `clientWidth` | **390/390** in normale, vuoto, errore, aggiornamento (prima: 465/390) |
| 768×1024 e 1440×900 | stesse misure | **nessun overflow**; toolbar su una riga |
| Grafico Andamento | bounding box delle etichette SVG | etichette **≥11 px resi**: bbox 14 px a 390 (prima ≈5,4 px), 14 px a 768, 20 px a 1440; etichetta Y superiore interamente dentro l'SVG (padding superiore dinamico), nessuna sovrapposizione |
| Movimenti compatti — importi | DOM + colore calcolato | spese «−68,00 €», «−500,00 €», «−517,00 €» con `--down`; trasferimento «3,00 €» neutro; entrate «+»/`--up` (verificate dal codice e dalla convenzione Android, il dataset demo non ha entrate) |
| Movimenti compatti — righe | rect a 390 | righe 101,8 / 101,8 / 77,8 / 76,8 px: titolo troncato, importo e icona del tipo sulla stessa riga (Δy ≤ 4 px); prima la riga arrivava a 169,8 px e l'icona andava a capo |
| Conti — doppio importo | DOM | nota visibile «Saldo del periodo; tra parentesi il saldo attuale con i salvadanai»; «Saldo conti» della hero **neutro** |
| Stato vuoto | risposte dashboard/serie vuote | **3 `EmptyState`** (Conti, Salvadanai, Ultimi movimenti) con CTA «Crea conto», «Crea salvadanaio», «Registra movimento»; card grafici **assente**; nessun overflow |
| Stato di errore | risposte 500 | blocco `role="alert"` con «Riprova»; nessun dato residuo nell'errore iniziale; con dati già caricati compare la nota «I dati mostrati sono quelli dell'ultimo caricamento riuscito» |
| Caricamento iniziale | richieste dashboard sospese | skeleton dentro un unico `.dash-content[aria-busy="true"]` che riproduce le 5 card reali (hero, Grafici, Conti, Salvadanai, Ultimi movimenti) con `role="status"` «Caricamento della Home…»; altezze a 1440: 254/732/247/247/408 px contro 283/724/263/263/412 reali; a 390: 317/682/285/215/416 contro 355/651/308/199/436. Con setup/auth lenti la Home mostra lo stesso skeleton di pagina dalla prima pittura (`.dash-skeleton-pill`, `.dash-skeleton-amount`; nessuna `.loading-card`), status «Caricamento della Home…» |
| Aggiornamento periodo | richieste sospese dopo «Applica» | `.dash-content.is-updating` con `aria-busy="true"` e status live «Aggiornamento del periodo in corso…» |
| Filtri periodo e date | DOM + focus programmatico | `aria-pressed` true/false sui 4 preset; input data con `aria-label` «Data iniziale»/«Data finale»; focus visibile `outline 2px accent` con offset 2 dopo 2 rAF; target 44 px su pill, «Applica», «Riprova» e label data; voci bottom bar ≥44 px |
| Android | device/emulatore | **non eseguito** (nessun device in sessione): le modifiche sono solo web; il client Android ha già importi firmati e stati dedicati (dedotto dal codice, non verificato a runtime) |

Limiti dichiarati: nessuna prova con screen reader o tastiera reali (solo focus programmatico); `prefers-reduced-motion: reduce` forzato nelle catture; dataset demo unico (nessun importo negativo, conto archiviato o nome lungo); build di produzione non servita (Vite dev); nessuna baseline visiva. `design/components.md` e `DESIGN.md` sono in sola lettura nel workspace: l'aggiornamento del catalogo (`EmptyState` adottato in Home) e ogni ritocco identitario restano da fare quando i file saranno sbloccati; l'identità visiva non è cambiata.

## Rifiniture 2026-12-01 — grafico, ultimo utilizzo e categoria (DC-125…127)

| Controllo | Prova | Esito |
| --- | --- | --- |
| Backend — ultimo utilizzo | `python manage.py test finance.test_last_used` | **9 test verdi**: ordine conti/salvadanai, archiviati, mai usati, default ultima spesa da conto, spese da salvadanaio, conti archiviati/eliminati, isolamento profili |
| Backend — modello categoria | `python manage.py test finance.test_category_model` | **5 test verdi**: modello pronto, predizione, «Altro» escluso, isolamento, fallback, invalidazione cache |
| Backend — suite completa | `python manage.py test` | **453 test verdi** |
| Benchmark modello (demo) | predizione su `demo/spendy-demo.sqlite3` | prima predizione ~**0,24 s**, cache ~**2 ms**; nessuna dipendenza |
| Web | `cd apps/frontend && npm run lint && npm run build` | **verde** |
| Android | `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug` | **verde**: compilazione, 49 test unitari, lint 0 errori |
| Visuale web 390/1440, temi e tastiera | browser in-app | **non eseguita**: browser non collegato alla sessione |
| Android device/emulatore | — | **non eseguita** |

Il grafico ha tooltip, crosshair, punto attivo, legenda con `aria-pressed`, tabella `visually-hidden`, frecce/Home/End/Esc e `touch-action: pan-y`. Il default spesa e l'ordine per ultimo utilizzo sono calcolati dal server; Android locale usa Room con `lastExpenseAccountUuid()` e l'ordine equivalente.

## Skeleton di pagina — web (2026-11-12, non rilasciati)

Verifiche con Chromium headless via CDP, server demo, viewport 1440×900 e 390×844, temi scuro/chiaro; setup/auth tenuti in pausa per vedere il fallback di route e chiamate finance in pausa per il caricamento interno delle pagine.

| Controllo | Prova | Esito |
| --- | --- | --- |
| `npm run lint` / `npm run build` | build web | **verde** |
| Fallback di route | `/movements`, `/accounts`, `/settings`, `/investments` con setup/auth lenti | heading reale (Movimenti/Registro, Conti/Patrimonio, Impostazioni, Investimenti/Patrimonio), 2–5 card, 7–21 blocchi skeleton, **nessuna** `.loading-card` centrata, nessun overflow |
| Caricamento pagina | `/movements` e `/accounts` a 390 con chiamate finance sospese | skeleton della pagina (filtri/righe per Movimenti, form+elenco per Conti), 2 card, nessun overflow |
| Skeleton della Home | vedi sezione dedicata | invariato e verificato |
| Android | skeleton Compose al posto degli spinner | implementazione delegata e verificata con `assembleDebug` (vedi sezione Android) |

Limiti: la forma dello skeleton è una **approssimazione** delle card reali (numero di card e righe coerente, altezze non pixel-identiche); nessuna baseline visiva. `design/components.md` e `DESIGN.md` sono in sola lettura: manca la riga di catalogo per `PageSkeletons`.

## Skeleton di pagina — Android (2026-11-12, non rilasciati)

Implementazione delegata e verificata dal Lead con build; **nessuna prova su device/emulatore**.

| Controllo | Prova | Esito |
| --- | --- | --- |
| Build Android | `cd apps/android && source build/toolchain/env.sh && ./gradlew --console=plain :app:assembleDebug` | **BUILD SUCCESSFUL** (41 task; nessuna dipendenza nuova, versionName/versionCode invariati) |
| Componente | `ui/components/Skeleton.kt` | shimmer unico per pagina (`rememberInfiniteTransition` + `drawBehind`), statico in `LocalInspectionMode`, solo token (`surfaceVariant`/`primaryContainer`/`outline`), primitive e pagine `SpendyListSkeleton`, `SpendyFormSkeleton`/`SpendyProfileSkeleton`, `SpendyDashboardSkeleton`, `SpendyInlineSkeleton`; semantica «Caricamento…» con live region |
| Schermate coperte | 15 rami di caricamento sostituiti | Home dashboard, Accounts, Savings, Movements, Automations, Investments, Trash, Categories, Search, Devices, Profile (hero+sezioni), Data e Pairing (inline); error/empty e padding invariati |
| Non coperto (motivato) | loader d'azione | avatar upload/cambio password (spinner 18–20 dp nei bottoni), versione in Impostazioni, login in ServerFlow, boot `AppNavHost`: non sono caricamenti di pagina e non hanno uno stato di pagina da skeletonizzare |
| Limiti | device/emulatore | **non eseguito**: forme e shimmer non verificati a runtime su device; nessun `lintDebug` in questa sessione |

## Navbar «Minimal» (2026-11-10, DC-109)

- **Implementazione**: `ui/components/SpendyBottomBar.kt` (barra 60 dp + inset, senza linea/indicatore, etichette sempre visibili) con superficie piena e sfumatura di 16 dp in alto; `MainScreen` è passato da `Scaffold` a top bar + pager a tutta altezza + barra in overlay, con `LocalBottomBarInset` per contenuti e FAB.
- **Correzione 0.11.1 (BUG-042)**: l'inset fornito ai contenuti e ai FAB è **72 dp + navigazione di sistema** (`WindowInsets.navigationBars`). Prima l'inset fisso non copriva la barra di sistema sui dispositivi con navigazione a tre pulsanti: il «+» della tab Automazioni finiva sotto la barra. Ora tutte le tab usano lo stesso spazio reale e il FAB resta 12 dp sopra la barra.
- **Revisione**: il primo giro usava il blur reale (`rememberGraphicsLayer` + `BlurEffect`) con Compose 1.8.3; l'utente ha chiesto di toglierlo perché non gradito. Blur rimosso, superficie piena, Compose BOM riportato a **Compose 1.7.6** (BOM 2024.12.01).
- **Verifiche eseguite**: `assembleDebug` e `assembleRelease` verdi; 18 test unitari; `lintDebug` 0 errori; APK release firmato e **installato in place** sul telefono (`install -r`, `versionName 0.8.2`, dati conservati).
- **Verifica a schermo**: barra ancorata senza linea e senza blur, sfumatura in alto, tab Dashboard e Movimenti funzionanti, FAB sollevato sopra la barra, scorrimento del contenuto. **Non verificati**: TalkBack, scala del testo, tema chiaro e tablet/foldable.
- La preview locale della variante è `docs/design/navbar-lab-preview.html` (non tracciata), non è una verifica del client nativo.

## Release 0.11.1 — verifiche eseguite (2026-12-03)

| Ambito | Esito |
| --- | --- |
| Test unitari Android | **68 test**, 0 fallimenti (2 nuovi: mazzo circolare e indici successivo/precedente) |
| Lint | `lintDebug` **0 errori** (76 warning + 2 informazioni preesistenti) |
| Build | `assembleDebug` e `assembleRelease` verdi |
| APK | `Spendy-0.11.1.apk`, `versionCode 19`, `versionName 0.11.1`, firmata con la chiave di release (SHA-256 certificato invariato) |
| Device | **non eseguita in questa sessione**: conferma visiva a carico dell'utente dopo l'installazione |

- **Mazzo circolare:** `DeckMotion.activeIndex` a modulo, `nextIndex`/`previousIndex`; gesto e azioni di accessibilità precedente/successiva sempre disponibili con più di un conto.
- **Inset della barra:** `LocalBottomBarInset = 72 dp + WindowInsets.navigationBars`; il FAB resta 12 dp sopra la barra su tutti i dispositivi.

## Release 0.8.4 — verifiche eseguite (2026-11-11)

Decisioni: DC-114…117. Esiti reali; dove non si è verificato qualcosa è dichiarato come limite.

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Backend — suite | `cd apps/backend && ../../.venv/bin/python manage.py test` | **verde: 383 test**, inclusi ora, ordinamento, icone, CSV e archivio schema 5 |
| Backend — migrazioni | `python manage.py makemigrations --check` | **verde**: nessuna migrazione mancante |
| Backend — API dal vivo | ambiente demo (`scripts/demo_server.sh`) | `time` in `HH:MM`; `POST` senza ora = ora corrente `Europe/Rome`; `PATCH` senza ora invariata; `icon` in categorie, movimenti e serie; migrazione demo con movimenti a 12:00 e icone predefinite |
| CSV / archivio | export e import dal vivo | export 6 colonne, import 5 e 6 colonne, template a 6 colonne; archivio schema 5 con `movimenti.csv` + `ora` e `categorie.csv` + `icona`; ripristino schemi 1–4 |
| Web — typecheck + build | `npm run lint && npm run build` | **verde** |
| Web — controlli design | `check_design.py`, `check_contrast.py` | **verdi** (0 violazioni; 2 divergenze note già documentate) |
| Web — visiva 390×844 | ispezione reale, temi scuro e chiaro | Home in colonna (hero → wallet/popover → azioni rapide → ultimi 3 movimenti → Entrate/Uscite → Andamento → Categorie), menu avatar con testata, campo Ora, profilo con foto; nessun overflow |
| Web — visiva 1440×900 | ispezione reale, temi scuro e chiaro | topbar a 6 voci con Home, popover conti, azione `+ Movimento` che apre `/movements` con Spesa preselezionata, tre card separate nell'ordine previsto |
| Android — build/test/lint | `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` | **verde**: assembleDebug, **31 test**, lint 0 errori; versione 0.8.4/versionCode 5, APK debug prodotto |
| Versione | `python3 scripts/check_version.py` | **verde**: 0.8.4 allineato |
| Tastiera web — `CategorySelect`/`CategoryIconPicker` | prova completa da browser | **non eseguita**: solo build/API e ispezione visiva → limite dichiarato |
| Wizard di import da browser | prova completa del flusso | **non eseguito**: verificato via API/build → limite dichiarato |
| Android — runtime | device/emulatore | **non eseguito** (assente in sessione, no KVM): migrazione Room 6→7, upload/rimozione foto e flussi UI **non provati a runtime** → limite dichiarato |

Note obbligatorie:

- I test browser **non** dimostrano il client Android e viceversa.
- Nessuna baseline visiva è approvata: gli screenshot non sono riferimenti di regressione.
- La tavola `docs/design/` **non è stata rigenerata** in questa sessione: rappresenta ancora la 0.8.3.
- La `0.8.4` è pubblicata con tag `v0.8.4`; l'aggiornamento dell'LXC resta in carico all'utente.

## Scenari manuali per ogni modifica UI

Eseguire almeno quelli pertinenti alla modifica; dichiarare quelli saltati e perché.

| Scenario | Cosa controllare |
| --- | --- |
| Larghezza stretta (390×844) | bottom bar non copre contenuti/toast, testi lunghi vanno a capo, niente scroll orizzontale della pagina |
| Larghezza media (768×1024) | griglie a 2 colonne, nessun salto di layout tra 760 e 900 |
| Larghezza larga (1440×900) | `.app-main` max 1080, gerarchia e allineamenti |
| Temi | scuro, chiaro e «Sistema»; nessun flash al primo paint; `theme-color` coerente |
| Stati | hover (dove c'è puntatore), focus visibile da tastiera, disabled, caricamento (skeleton), errore, vuoto, successo |
| Tastiera | Tab raggiunge tutto, `Esc` chiude menu/modali, focus trap nella modale, focus restituito |
| Ingrandimento | zoom 200% e testo lungo: nessun contenuto tagliato o sovrapposto |
| Movimento | `prefers-reduced-motion: reduce`: animazioni e scroll morbido disattivati |
| Accessibilità | contrasto, etichette, ruoli (`dialog`, `status`), icone degli stati vuoti `aria-hidden`, target ≥ 44 px |
| Android (se toccato) | emulatore/dispositivo reale, TalkBack, scala font, tema Sistema; non basta il browser |

## Cosa non esiste (non dichiararlo come verificato)

- **Nessun test unitario/end-to-end frontend**: non c'è Vitest/Playwright/Jest; `npm test` non esiste.
- **Nessuna baseline visiva approvata**: gli screenshot in `docs/screenshots/` sono dimostrativi, non
  riferimenti di regressione. Non aggiornarli per far passare un controllo.
- **Nessuna verifica automatica di accessibilità** (axe o simili) e nessun test su emulatore nella
  CI: `android.yml` compila, testa e fa lint, ma non esegue l'app.
- **Nessun service worker**: non c'è nulla da verificare offline.

Introdurre test frontend o baseline visive richiede **nuove dipendenze e approvazione**
(proposta P-5 in [`decisions.md`](./decisions.md)).

## Regole

1. Usa prima gli strumenti esistenti; aggiungine uno solo se giustificato e approvato.
2. Non dichiarare una verifica non eseguita: distingui verde, non eseguito e limite noto.
3. I test browser non dimostrano il client Android e viceversa.
4. Non aggiornare baseline o screenshot per nascondere differenze: una differenza intenzionale si
   revisiona e si approva.
5. Se una modifica tocca i token, aggiorna anche la tavola `docs/design/` quando il valore è
   mostrato.

## Wizard movimento (2026-11-13, implementazione in corso)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Web — typecheck + build | `cd apps/frontend && npm run lint && npm run build` | **verde** |
| Web — design/contrasti | `check_design.py`, `check_contrast.py` | **verdi** (0 violazioni, 2 divergenze note) |
| Web — wizard | browser demo via CDP, 1440×1100 e 390×844; apertura, passi 1–3, calendario in portal, riepilogo, chiusura con X/`Esc` | **verde**; nessuna baseline visiva aggiunta |
| Web — creazione/eliminazione | `localhost:5173` (CSRF): creato «TEST WIZARD 3» a 12,50 €, notifica «Movimento registrato.», poi eliminato dalla riga | **verde** |
| Web — modifica | apertura da «Modifica», titolo e importo precompilati, passo 1 | **verde** |
| Web — mobile | 390×844: modale a larghezza utile, riepilogo sotto, azioni raggiungibili, nessun overflow orizzontale | **verde** (ispezione) |
| Android — build/test/lint | `source apps/android/build/toolchain/env.sh && cd apps/android && ./gradlew --console=plain :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` | **verde**: BUILD SUCCESSFUL, 31 test, 0 failure, lint 0 errori; APK debug prodotto |
| Android — runtime | device/emulatore | **non eseguito**: wizard non provato a runtime (touch, rotazione, temi, TalkBack); limite dichiarato |

Nota: `design/components.md` e `DESIGN.md` sono **in sola lettura** in questo workspace; i nuovi
componenti `AppSelect`, `DateField`/`TimeField` e la composizione del wizard sono registrati qui e
nelle decisioni, ma non nel catalogo componenti finché il file non torna scrivibile.

Limiti Android dichiarati dal teammate: nessuna prova su device/emulatore; le categorie/tag “recenti”
derivano dalle transazioni caricate (risentono dei filtri); il vecchio `AddMovementDialog` privato
resta nel file `MovementsScreen.kt` ma non è più invocato (codice morto, pulizia successiva).

## Verifica a due fattori admin (2026-11-13, DC-121)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Backend — test 2FA | `cd apps/backend && DJANGO_DEBUG=1 ../../.venv/bin/python manage.py test accounts.test_2fa` | **verde**: 13 test (setup, conferma, login con codice, anti-replay, codici di recupero monouso, disattivazione, rigenerazione, token Android, admin escluso dal token) |
| Backend — regressioni accounts | `... manage.py test accounts` | **verde**: 55 test preesistenti + 13 nuovi |
| Web — typecheck + build | `cd apps/frontend && npm run lint && npm run build` | **verde** |
| Web — design/contrasti | `check_design.py`, `check_contrast.py` | **verdi** (0 violazioni, 2 divergenze note) |
| Web — flusso 2FA via API | server demo + proxy Vite: login admin, challenge, TOTP, anti-replay, codice di recupero, disattivazione, OpenAPI 401 | **verde** (2026-11-16); la verifica visiva nel browser del QR e dei codici non è stata eseguita |
| Android | — | **non applicabile**: il login a token dell'admin resta escluso (DC-121) |

### Audit log e sessioni (2026-11-16, DC-122)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Backend — audit e sessioni | `manage.py test accounts.test_audit_sessions` | **verde**: 9 test (eventi login/2FA/password/admin, endpoint admin-only, retention, idle timeout, revoca altre sessioni, policy) |
| Backend — suite completa | `manage.py test` | **verde**: 408 test |
| Web — typecheck + build | `npm run lint && npm run build` | **verde** |
| Web — design/contrasti | `check_design.py`, `check_contrast.py` | **verdi** (0 violazioni, 2 divergenze note) |
| Web — audit/sessioni nel browser | server demo + browser | **non eseguito**: API e build verdi; la tabella del registro e il modale di revoca non sono stati provati visivamente |

Nota: `design/components.md` è in **sola lettura** in questo workspace; la voce `SessionsSection` è registrata qui e non nel catalogo componenti.

Catalogo aggiornato in `design/components.md` (`TwoFactorSection`). Il flusso non introduce token,
colori o dipendenze nuove: riusa `InlineMessage`, `SkeletonLines`, `.pairing-*`, `.badge`,
`.button`/`.secondary`/`.danger`/`.ghost` e il QR già usato dal pairing.

## Hardening P0 (2026-11-13)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Backend — suite completa | `cd apps/backend && DJANGO_DEBUG=1 ../../.venv/bin/python manage.py test` | **verde**: 399 test (383 preesistenti, 13 2FA, 3 hardening) |
| Throttle con IP reale | `accounts.test_hardening.ClientIpThrottleTests` (XFF falsificato, 11 richieste) | **verde**: `429` all'11ª nonostante l'header cambiato |
| OpenAPI admin-only | `accounts.test_hardening.ApiDocumentationTests` + test aggiornato in `finance/test_api_v1.py` | **verde**: anonimo 401/403, admin 200 |
| Revoca sessioni al cambio password | `accounts.test_hardening.PasswordChangeSessionTests` | **verde**: la seconda sessione non è più autenticata |
| Frontend | nessuna modifica UI in questo blocco | build e controlli design restano quelli del blocco 2FA |
| Compose | `docker compose config` | **non eseguito**: Docker non disponibile nell'ambiente; il file è validato dalla CI |

Nota: il bind del frontend ora è `${SPENDY_FRONTEND_BIND:-127.0.0.1}` e i log Docker ruotano a 10 MB × 3; in produzione va impostato l'IP LAN dell'LXC. NPM/TLS e gli altri bloccanti restano da applicare sull'host.


## MCP — T1 backend e T2 UI (2026-11-18, DC-123)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Backend — MCP | `manage.py test accounts.test_mcp` | **verde**: 12 test (token, password, permessi, default deny, rate limit, audit, tag AI, toggle admin) |
| Backend — suite completa | `manage.py test` | **verde**: 420 test |
| Web — typecheck + build | `npm run lint && npm run build` | **verde** |
| Web — design/contrasti | `check_design.py`, `check_contrast.py` | **verdi** |
| Web — Impostazioni → MCP e pannello admin | browser | **non eseguito**: matrice, creazione token e toggle non provati visivamente |

Nota: `design/components.md` è in sola lettura; `McpSection` è registrata qui e non nel catalogo. Il servizio MCP (T3) e le verifiche end-to-end (T5) non esistono ancora.


## MCP — T3 servizio (2026-11-18, DC-123)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Servizio — import/build | `python apps/mcp/server.py` con backend demo | **verde**: app ASGI avviata, `/health` ok, 63 tool registrati |
| MCP — initialize | richiesta JSON-RPC su `/mcp` | **verde**: `serverInfo` Spendy |
| MCP — tools/list filtrato | token con soli `accounts.list` e `dashboard.get` | **verde**: restituisce solo `accounts_list`, `dashboard_get` |
| MCP — lettura | `accounts_list` | **verde**: contenuto restituito, `isError: false` |
| MCP — scrittura + AI | `transactions_create` con token abilitato | **verde**: movimento creato, tag `AI` presente |
| MCP — permesso negato | `transactions_list` non abilitato | **verde**: `isError: true`, rifiutato dal backend |
| Compose/NPM/toggle host-side | stack Compose reale + Nginx + MCP | **verde**: `/mcp` via frontend, E2E initialize/tools/list/read/write/tag AI/denied; toggle reale ON→OFF→ON con 502 a servizio spento e MCP operativo al riavvio |


## MCP — UX endpoint e permessi (2026-11-19)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Web — typecheck + build | `cd apps/frontend && npm run lint && npm run build` | **verde** |
| Web — design/contrasti | `check_design.py`, `check_contrast.py` | **verdi** |
| Guida endpoint/token | URL derivato da `window.location.origin`, header Bearer, avviso esplicito “non usare un token Dispositivi” | implementato; verifica visiva nel browser **non eseguita** |
| Matrice permessi | aree con icone, conteggi, ricerca, segmenti Off/Lettura o Off/Scrittura, azioni per area, salvataggio con password | implementata; verifica visiva e tastiera nel browser **non eseguite** |
| MCP service — errori auth | `cd apps/mcp && python -m unittest -v test_server.py` | **verde**: 6 test su Bearer, 401, filtro tool e token non MCP |

## Avviso di aggiornamento Android (2026-11-19, DC-124)

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Build Android | `cd apps/android && source build/toolchain/env.sh && ./gradlew --console=plain --offline :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` | **verde**: BUILD SUCCESSFUL in 1m 28s, APK debug prodotto |
| Test unitari | stessi task; report `app/build/test-results/testDebugUnitTest` | **verde**: **46 test** (31 precedenti + 15 nuovi: semver, policy, anteprima/parsing Markdown, parsing del DTO GitHub), 0 failure/error/skip |
| Lint | `:app:lintDebug` | **0 errori**, 20 warning preesistenti (icona adattiva, offset Compose, ecc.) |
| Prova su device | overlay, Markdown, apertura browser, Ignora/back | **non eseguita** (nessun device in sessione) |

Limiti: l'overlay non è stato visto a runtime; la resa Markdown e il Dialog non sono verificati su schermo. Il codice non introduce dipendenze, permessi, migrazioni o modifiche al backend.

## Revisione completa e release 0.13.0 (2026-12-14, DC-132)

Revisione con 14 agenti e risoluzione di 168 finding più rilievi minori. Nessun nuovo token o
componente visivo: le modifiche UI riusano componenti esistenti e migliorano stato, accessibilità
funzionale (focus, aria-live, tastiera, conferme) e prestazioni (lazy route, code-splitting,
memoizzazione). I font restano Inter TTF (nessun convertitore WOFF2 disponibile nell'ambiente,
`font-display: swap` già presente).

| Controllo | Prova eseguita | Esito |
| --- | --- | --- |
| Backend — check e migrazioni | `manage.py check`; `manage.py makemigrations --check --dry-run` | **puliti**: migrazioni `finance.0019` e `accounts.0008` presenti |
| Backend — suite completa | `manage.py test --parallel 1` | **670 test verdi** |
| Web — lint e build | `cd apps/frontend && npm run lint && npm run build` | **verdi**: bundle principale ~326 KB con pagine lazy; chunk separati; restano TTF |
| Web — design e contrasti | `python3 design/checks/check_design.py`; `python3 docs/design/build/check_contrast.py` | **verdi** (solo le 2 divergenze note documentate) |
| Android — test, lint, build | `./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | **verdi**: 141 test unitari, 0 errori lint, APK debug |
| Android — release | `./gradlew --no-daemon :app:assembleRelease` + firma con chiave esistente | **verde** (APK `Spendy-0.13.0.apk`, `versionCode 24`, certificato verificato) |
| Ops — script | `check_version.py`, `test_check_version.py`, `test_mcp_smoke_test.py`, `test_healthcheck.py`, `test_backup_global.py`, `test_update.sh`, `test_mcp_toggle.sh`, `bash -n` | **verdi**: 14 test versioni, 8 smoke test, 20 healthcheck, 17 backup, update/toggle |
| MCP — test servizio | `cd apps/mcp && python3 -m unittest -v test_server.py` | **non eseguito**: dipendenza `mcp` non installata nell'ambiente (nessuna installazione ammessa); test estesi comunque nel codice |
| Ispezione visiva browser | — | **non eseguita** in questa sessione: da verificare 1440/390 px nei due temi, focus e flussi modali/gruppi prima di considerare chiusa la QA visiva |
| Prova su device Android | — | **non eseguita**: nessun device/emulatore collegato; in particolare migrazione Room 8→9 e dialoghi/gesture restano da provare a runtime |
| Deploy LXC | `./scripts/update.sh v0.13.0` | **non eseguito da questo ambiente**: Docker e accesso SSH all'LXC non sono disponibili; dopo la pubblicazione eseguire il comando sull'host LXC |
