# Matrice delle piattaforme

Stato di riferimento: **2026-12-04**. Release di prodotto **0.11.2** (pubblicata): la pagina Conti
«Mazzo vivo» (DC-128) è **implementata, verificata e rilasciata** su web e Android, con prova visiva
dell'utente sul device eseguita e approvata. Il **frontend web dei gruppi** (DC-130) è implementato
e verificato con lint/build e controlli; Android resta non previsto per i gruppi.
Le sezioni storiche conservano la data della loro verifica. Backend e web sono **verificati**;
Android è **compilato e testato** (`assembleDebug`, test unitari, `lintDebug`) ma **non provato su
device/emulatore** in questa sessione. Nessun client è inventato: quello che non esiste è elencato
come non previsto.

## Client

| Client | Stato | Tecnologia | Note |
| --- | --- | --- | --- |
| Web desktop | implementato, distribuito | React 19 + TypeScript, CSS puro, Vite | `apps/frontend` |
| Web mobile | implementato | **stessa SPA responsive**, nessun client separato | ≤760 px: bottom bar |
| PWA installabile | manifest presente, **solo online** | `manifest.webmanifest`, icone, theme-color | nessun service worker (DC-096); non funziona offline |
| Android nativo | implementato con limiti (Fase Q + `0.10.0`) | Kotlin + Jetpack Compose, Material 3 + token Spendy | `apps/android`, minSdk 31, versione 0.10.0/versionCode 13; nessuna prova su device in questa sessione |
| iOS / desktop nativo | **non previsto** | — | nessun codice, nessun piano approvato |

Un APK non implica una seconda UI «disegnata a mano»: l'app Android è un client nativo con la stessa
identità, non una copia pixel-per-pixel del web.

## Parti condivise

| Ambito | Condiviso |
| --- | --- |
| Colori, superfici, semantica | token `tokens.css` ↔ costanti `Color.kt`/`Theme.kt` |
| Tipografia | Inter 400/500/600/700, cifre tabulari |
| Icone | set Lucide (web: `lucide-react`; Android: vector drawable) |
| Icone degli stati vuoti | web: **7 glifi Lucide** (`wallet`, `receipt-text`, `piggy-bank`, `trending-up`, `clock`, `trash`, `users` per i gruppi); Android: 6, senza `users` finché i gruppi non saranno previsti (DC-120; gruppi web 2026-12-04) |
| Forma | raggi 18/20, pillole 999, ombra singola, motion standard 150/200 |
| Materiali e motion Conti | token `--mat-*`, `--wallet-*`, `--chip-*`, `--aura-*`, `--object-ink*` ↔ `SpendyMat*`/`SpendyWallet*`/`SpendyChip*`/`SpendyAura*`/`SpendyObjectInk*`; `--motion-scene/detail/aura` ↔ `SpendyMotion` (DC-128) |
| Formati | `it-IT`, EUR, date `gg/mm/aaaa`, ore `HH:MM`, `Europe/Rome` |
| Icone delle categorie | catalogo di 29 icone Lucide condiviso: whitelist backend ↔ `CategoryIcon`/`CategorySelect` web ↔ `CategoryIcons.kt`/drawable Android (0.8.4, DC-117) |
| Feedback | toast/notice/modale con la stessa semantica, skeleton, empty state |

## Differenze intenzionali (approvate o esistenti dichiarate)

| Ambito | Web | Android | Stato |
| --- | --- | --- | --- |
| Navigazione | topbar **7 voci** (Home, Movimenti, Conti, Salvadanai, Automazioni, Investimenti, **Gruppi**) + menu avatar; bottom bar ≤760 | bottom bar **5 voci** (Home, Movimenti, Salvadanai, Investimenti, Automazioni) + **menu avatar in alto**, barra «Minimal» piena con sfumatura (60 dp), FAB, swipe, ⋮; **Gruppi (beta)** nel menu avatar, solo server | implementato 0.8.4 (DC-114), Gruppi web 2026-12-04 e Android beta nella 0.12.0: web verificato con lint/build e controlli; Android build/test/lint senza prova device |
| Conti | voce dedicata nella topbar e pagina `/accounts` | **nessuna voce** nella bottom bar: si aprono dal **portafoglio in Home** | implementato 0.8.4 (DC-114): web verificato, Android build/test/lint senza prova device |
| Portafoglio in Home | icona wallet → **popover** con conti, saldi e «Tutti i conti» | icona wallet → **pagina Conti** | implementato 0.8.4 (DC-114): web verificato, Android build/test/lint senza prova device |
| Foto del profilo | foto dal server con fallback iniziali; menu con testata | foto dal server **solo in modalità server**; in archivio locale solo iniziali, nessun upload | implementato 0.8.4 (DC-115): web verificato, Android build/test/lint senza prova device |
| Tema predefinito | Scuro | **Sistema**, impostazione locale | approvato (DC-091/102) |
| Ricerca | solo interna alle Impostazioni | globale (server e archivio locale), voce nel menu avatar | esistente documentato (DESIGN.md §06); non è una regola approvata come vincolo |
| Modalità dati | solo server, online | server **o** archivio locale standalone | approvato (DC-102/104) |
| Blocco screenshot | non previsto | opzionale in modalità locale | approvato (DC-102) |
| Ambito schermate | anche admin/setup e **gruppi** | niente admin, setup, gruppi | approvato (DC-102); gruppi web implementati il 2026-12-04, Android rinviato |
| Gruppi e spese condivise | **implementato** (`/groups` e pagine collegate): inviti, membri/ruoli, conti di gruppo, ricariche, spese e quote, pareggiamenti, prelievi/rimborsi, notifiche in-app | **beta** dal menu avatar, solo server: elenco/inviti, bacheca, saldi, cassa, membri, spesa equalitaria; limiti dichiarati in `components.md` | DC-130/DC-131; release 0.12.0 |
| Blocco app / biometria | non applicabile | biometria obbligatoria in locale, blocco opzionale in server | approvato (DC-102) |
| Aggiornamento app | nessun avviso | all'avvio, se GitHub Releases ha una versione più nuova, overlay in sovraimpressione con versione, note in Markdown, «Scarica» (browser) e «Ignora» per versione | approvato (DC-124, 2026-11-19); solo Android |
| Conti «Mazzo vivo» | **showroom** sopra 760 px (tre colonne sopra 900, compatto 761–900 con dettaglio sotto la scena); **mazzo** ≤760; click su carta/rail; form in **modale**; archiviati in **modale** | **mazzo** come web mobile; foglio **Tutti i conti** con Archiviati; foglio azioni; dialog; FAB; nessuno showroom | implementato e pubblicato (DC-128, 2026-12-02): web e Android verificati, prova device eseguita e approvata; differenza intenzionale |

Queste differenze sono adattamenti, non incoerenze. **Una differenza non elencata qui è
un'eccezione da approvare** (procedura in [`decisions.md`](./decisions.md)).

## Conti «Mazzo vivo» (DC-128, approvata e implementata il 2026-12-02; web e Android verificati e pubblicati nella 0.11.0)

| Ambito | Web desktop (>900 px) | Web mobile (≤760 px) | Android |
| --- | --- | --- | --- |
| Layout | **showroom** a tre colonne con **sfondo continuo** (nessun pannello): rail, scena con ventaglio, dettaglio/azioni; 761–900 px compatto con dettaglio sotto la scena | **mazzo** verticale con totale, **barra per conto senza legenda** e «Tutti i conti» sopra, dettaglio sotto | **mazzo** verticale, stessa gerarchia del web mobile; FAB |
| Distribuzione | **una sezione per conto attivo** con il materiale del conto, proporzionale al saldo, **senza legenda** | stessa barra per conto | stessa barra per conto |
| Selezione | click su carta o rail, tastiera; ventaglio ordinato: precedenti a sinistra, successivi a destra, selezionato al centro | scroll a snap; carta presa e messa sotto | scroll/pager a snap; carta presa e messa sotto; mazzo **circolare** (ultima → prima e viceversa, 0.11.1) |
| Dettaglio e alone | pannello a destra; alone dietro la scena; scena 560 ms, dettaglio 320 ms, alone 520 ms | dettaglio sotto la carta; stessa coreografia | dettaglio sotto la carta; `SpendyMotion` |
| Form conto | **modale** web | **modale** web | **dialog** Compose |
| Archiviati | **modale** dedicata | **modale** dedicata, raggiungibile dal foglio | sezione **Archiviati** nel foglio Tutti i conti |
| Azioni | pannello di dettaglio | **foglio azioni** | **foglio azioni** + conferma distruttiva |
| Accessibilità | rail e carte da tastiera, focus visibile | foglio Tutti i conti come via alternativa | foglio Tutti i conti come via accessibile; TalkBack e scala font da provare |
| Dati | `last_used_at` dal server | stesso | server o archivio locale; `lastUsedAt` in `AccountData` |

Differenze **intenzionali**: il web mobile usa lo stesso mazzo del telefono invece dello showroom;
Android non ha lo showroom ma una resa Compose del mazzo; i form sono modali sul web e dialog su
Android; gli archiviati sono una modale sul web e una sezione di foglio su Android. I materiali,
l'inchiostro e le durate sono condivisi. **Stato:** web verificato, **revisione 1 inclusa**
(1440/390 px, temi, 761–900 px, barra per conto senza legenda, ventaglio ordinato, sfondo
continuo, interazioni, tastiera/focus, reduced motion); Android build/test/lint verde, APK
firmata e pubblicata, **prova visiva sul device eseguita e approvata**; release `0.11.0`
pubblicata.

Regole chiuse: **foresta è un token riservato** e il conto contanti singolo usa **cognac** su
entrambi i client; il testo informativo degli oggetti è a **0,90** (brand a **0,55** decorativo);
la query `@media (max-width: 760px) and (max-height: 740px)` è un'**eccezione geometrica** dentro
il mobile, non un nuovo breakpoint di layout (vedi `layout-rules.md` e `decisions.md`).

## Divergenze tecniche note (aperte)

- **Conti — velature e riflessi**: il web usa `--qr-surface`/`--overlay` come bianco/nero
  decorativi; Compose usa `Color.White`/`Color.Black` con alpha. Sono decorazioni non semantiche,
  ma non hanno ancora token dedicati e il controllo statico non li verifica su Kotlin. Da
  valutare in U3 se tokenizzare o dichiarare la geometria decorativa.
- **Conti — fogli Android**: i `ModalBottomSheet` usano l'animazione Material 3 di sistema, non
  la durata custom 150–200 ms dei controlli; i contenuti e i pulsanti interni restano standard.
  È una differenza di piattaforma da verificare sul device, non una nuova variante visiva.
- **Palette chiara**: i token web `--danger`/`--warn` del tema chiaro sono stati cambiati nella
  release 0.8.2 (AA sui fondi soft, vedi `DESIGN.md` §03), ma `Color.kt` usa ancora i valori della
  palette approvata in DC-090. Il `check_design.py` la segnala come divergenza nota: serve una
  decisione (allineare Android o registrare la differenza).
- **Proiezione Android incompleta**: `warn-soft`, `accent-hover`, `accent-ink`, aloni e `--overlay`
  non hanno un equivalente Compose; i componenti Android usano `MaterialTheme` o derivazioni
  locali. Non è un problema finché i valori derivati restano coerenti, ma va documentato quando un
  componente Android usa un colore nuovo.
- **PWA**: senza service worker l'installazione è solo una scorciatoia, non un'app offline. Non
  dichiarare funzionamento offline.
- **Archivi personali**: dalla `0.13.0` il backend usa lo **schema 7** (salvadanai eliminati con
  data e transazione di chiusura, oltre a UUID, ora, icone e colori; lettura compatibile con gli
  schemi 1–6), mentre l'archivio locale Android ha un formato proprio (schema 2, con campo
  opzionale `closingTransactionUuid` e import dello schema 1): non esiste parità formale tra i due
  archivi. Va dichiarato quando si parla di migrazione.
- **Orario e Room**: sul web l'ora arriva dall'API; su Android la catena Room 6→7→8→9 aggiunge
  `time`/`icon`, il colore dei conti e `closingTransactionUuid` (migrazione 8→9); il fallback
  distruttivo è stato rimosso nella `0.13.0`. Le migrazioni sono compilate e coperte dai test
  unitari, ma **non sono verificate a runtime su device**.
- **Traffico HTTP Android (`0.13.0`, DC-132)**: il web è servito dallo stesso origin; l'app
  Android consente HTTP anche verso host pubblici con conferma esplicita e avviso rafforzato sul
  rischio di intercettazione (rischio accettato dall'utente); HTTPS resta raccomandato.

## Verifiche per piattaforma

| Piattaforma | Verifica reale possibile | Cosa non dimostra |
| --- | --- | --- |
| Web | `tsc` + build, controlli statici, ispezione a 390/1440 px, temi | nulla sul client nativo |
| Android | `assembleDebug`, test unitari, `lintDebug` (comandi CI) | non sostituiscono una prova su emulatore/dispositivo |
| PWA | manifest e icone ispezionabili; prova installazione manuale | non verifica offline (non previsto) |

Non dichiarare verificato su Android ciò che è stato provato solo nel browser.
