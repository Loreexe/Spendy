# Decisioni e stato del design system

Registro del livello operativo. Le decisioni **approvate** vivono in `.spendy-wiki/DECISIONS.md`
(privata) e sono qui riportate per riferimento; le incoerenze osservate **non** sono decisioni.

Legenda: **Approvato** = scelta esplicita dell'utente · **Osservato** = presente nel codice ma non
approvato come regola · **Proposto** = raccomandazione in attesa di approvazione · **Deprecato** =
non usare per nuovo codice (serve approvazione per dichiararlo tale).

## Decisioni approvate rilevanti

| Decisione | Contenuto | Impatto sul design system |
| --- | --- | --- |
| DC-128 | pagina Conti «Mazzo vivo»: showroom desktop, mazzo web mobile e Android, materiali decorativi, inchiostro oggetti, eccezione motion 520–560 ms, modale/dialog/foglio; **approvata, implementata e pubblicata nella 0.11.0 il 2026-12-02; web e Android verificati, prova device eseguita e approvata** | `DESIGN.md` §03/06/07/08/10/12, token `--mat-*`/`--wallet-*`/`--chip-*`/`--aura-*`/`--object-ink*` e motion in `tokens.css`/`Color.kt`/`Motion.kt`; componenti web e Android implementati; APK pubblicata |
| DC-084 | identità visiva e logo Spendy (flat/mono, tre lockup, pacchetto asset) | logo, favicon/PWA/OG; `DESIGN.md` §01 |
| DC-085 | design system, tema scuro di default, AA, forma 18–20 px, CSS puro + token, topbar desktop/bottom bar mobile, feedback, motion 150–200 ms, Lucide, line-art, empty state con azione (line-art **superata da DC-120** per gli stati vuoti) | fondamenta del sistema; `DESIGN.md` §02–11 |
| DC-090 | Inter self-hosted, palette AA, `tokens.css` come unico file di token | fonte autorevole dei token |
| DC-091 | preferenza tema nel profilo e sincronizzazione web; nessuna libreria i18n (solo italiano, formati centralizzati) | `theme.ts`, `format.ts`, tema chiaro/scuro |
| DC-092 | shell, tema scuro applicato, topbar/bottom bar, componenti base migrati ai token | `Layout.tsx`, `styles.css` |
| DC-096 | QA e PWA: manifest + icone, nessun service worker (solo online), `DESIGN.md` pubblico | `manifest.webmanifest`, limiti PWA |
| DC-098 | topbar continua con avatar e menu, Profilo/Impostazioni separati, niente didascalie | `Layout.tsx`, `AccountPage`, `SettingsPage` |
| DC-102 | Android Kotlin + Compose, Material 3 con token Spendy, bottom bar 5 voci, tema Sistema locale, solo italiano | `apps/android`, `platform-matrix.md` |
| DC-124 | avviso di nuova versione Android in sovraimpressione: GitHub Releases, note Markdown, «Scarica» apre la release, «Ignora» per versione | `ui/update/`, `data/update/`, `platform-matrix.md`; solo Android, nessuna dipendenza nuova |
| DC-125 | ultimo utilizzo: conti/salvadanai ordinati per ultima riga non tecnica; default spesa = ultima spesa da conto; calcolo server-side, nessuna migrazione | `REQ-CNT-10/11`, `services.py`, serializer, `movement-defaults`, `MovementsPage`, Room Android; pagine e selettori |
| DC-126 | categoria automatica con rete leggera per profilo: Python puro, n-grammi+conto+importo, soglia 0,45, fallback rule-based/«Altro», cache invalidata; sostituisce il «no ML» di DC-086 per questa funzione | `REQ-CAT-03`, `category_model.py`, `suggest-category`, web e Android server; locale rule-based |
| DC-127 | grafico Andamento esplorabile: tooltip, crosshair, legenda attiva, tastiera, tabella per screen reader, tap/drag Android | `REQ-DASH-13`, `Charts.tsx`, `MainScreen.kt`, `layout-rules.md`, `verification.md`; nessuna dipendenza |
| DC-109 | navbar mobile Android «Minimal»: ancorata 60 dp, nessuna linea/indicatore, superficie piena con sfumatura di 16 dp in alto (niente blur, rivista su richiesta); Compose resta 1.7.6 | `ui/components/SpendyBottomBar.kt`, `MainScreen.kt`; `DESIGN.md` §06/§08 |
| DC-114 | Home e navigazione: Home (icona `house`) al posto di Dashboard, topbar web a 6 voci, bottom bar Android a 5 voci senza «Altro», Conti dal portafoglio, Home con azioni rapide, popover conti, ultimi 3 movimenti e tre card separate, menu avatar con testata e voci | **implementato e verificato** (2026-11-11): web verificato con build, controlli e ispezione visiva 390/1440 px nei due temi; Android compilato e testato (31 test, lint), **senza prova su device**; `DESIGN.md` §05/§06/§08, catalogo e layout |
| DC-115 | Profilo, avatar e foto: foto del profilo su web e Android con fallback iniziali, upload Android solo in modalità server, testata del menu con foto/nome/cognome/email | **implementato e verificato** (2026-11-11): web verificato (foto profilo e testata del menu); Android compilato e testato, upload/rimozione non provati su device |
| DC-116 | Orario dei movimenti: `time` con default 12:00, API `HH:MM`, POST opzionale (ora corrente `Europe/Rome`), migrazione, CSV a 6 colonne, archivio schema 5, Room v7 | **implementato e verificato** (2026-11-11): backend 383 test e API provata dal vivo; web verificato; Android compilato e testato, migrazione Room non provata a runtime |
| DC-117 | Icone delle categorie: `Category.icon` con whitelist di 29 icone Lucide, mappatura delle 9 predefinite, catalogo extra, «Altro» con icona modificabile | **implementato e verificato** (2026-11-11): backend 383 test e API provata dal vivo; web verificato; Android compilato e testato, resa non provata su device |
| DC-120 | Stati vuoti: sostituite le illustrazioni line art disegnate a mano con **un glifo Lucide per stato vuoto** (stesso soggetto dell'icona di navigazione: `wallet`, `receipt-text`, `piggy-bank`, `trending-up`, `clock`, `trash`), 96 px, tratto 1,5, accento con opacità 0,85; parità web ↔ Android | **implementato** (2026-11-12): web verificato con lint/build, controlli e ispezione visiva nei due temi; Android compilato e testato (`assembleDebug`, 31 test unitari, `lintDebug` 0 errori), resa non provata su device; `DESIGN.md` §05/§10, catalogo, matrice |
| DC-103/104 | API v1 per il client nativo; archivio locale standalone e migrazione | differenza web/Android sulla modalità dati |
| DC-105/106 | distribuzione APK, verifiche e fasi della Fase Q | stato «Android implementato con limiti» |

## Pagina Conti «Mazzo vivo» (DC-128, approvata il 2026-12-02)

- **Stato:** design **approvato dall'utente** con la preview del 2026-12-02 («Così è tutto
  perfetto», quattro risposte). Al 2026-12-02 la UI è **implementata nel workspace**; il **web è
  verificato** con lint/build, controlli design, ispezione 1440/390 px nei due temi, showroom
  compatto 761–900 px, interazioni, tastiera/focus trap e reduced motion; **revisione 1 inclusa**
  (sfondo continuo, barra per conto senza legenda, ventaglio ordinato). **Android** è
  compilato e testato (`assembleDebug`, test unitari, `lintDebug` verdi); l'APK è
  firmata con la chiave di release e **pubblicata**; la **prova visiva sul device è stata
  eseguita e approvata dall'utente**. La versione di prodotto **0.11.0** è **rilasciata** il
  2026-12-02 (stessa chiave release, `versionCode 18`, tag `v0.11.0`, push e GitHub release);
  LXC di produzione da aggiornare.
- **Layout:** showroom a tre colonne sul web desktop con **sfondo continuo** (niente pannello),
  showroom compatto 761–900 px (rail e scena affiancati, dettaglio sotto la scena), mazzo verticale
  su web mobile (≤760 px) e Android. Nessun nuovo breakpoint: si usano 760 e 900.
- **Ventaglio e distribuzione (revisione 1, 2026-12-02):** sul web il ventaglio è **ordinato**
  attorno al selezionato — conti precedenti a sinistra, successivi a destra, selezionato al centro
  e sollevato; mostra tutti gli attivi. La barra sotto il totale ha **una sezione per conto**
  (materiale del conto, proporzionale al saldo), **senza legenda**, su web e Android.
- **Interazione:** la carta in cima è presa, sollevata, portata di lato e messa sotto; le carte
  sotto salgono; nessun attraversamento. Sul desktop click su carta o rail; il ventaglio si
  riordina con i precedenti a sinistra e i successivi a destra, selezionato al centro. Il foglio
  **Tutti i conti** resta la via accessibile.
- **Revisione 2 (collaudo Android, 2026-12-02):** gesto **bidirezionale** (si torna alla carta
  precedente), **tipo e nome del conto** stampati sull'oggetto, **logo Spendy reale** al posto
  della S stilizzata, barra Android a **6 dp** con traccia coerente. Web allineato per il nome.
  Build/test/lint Android verdi (**65 test**); APK `versionCode 15`;
  prova visiva sul device eseguita e approvata; release pubblicata con `versionCode 18`.
- **Revisione 3 (2026-12-02):** **colore selezionabile** in creazione/modifica
  (Cognac/Foresta per contanti; Verde/Blu/Prugna per carte e conti), salvato in `Account.color` e
  sincronizzato web/Android; migrazione backend `0015`, Room 7→8, colore nell'archivio locale.
  Web: **rotella/trackpad** sullo showroom con passi multipli e throttle breve; **skeleton**
  coerenti su desktop, compatto e mobile (anche Android). Build/test/lint Android verdi
  (**66 test**, 0 errori lint, 16 warning baseline); APK `versionCode 18` firmata e pubblicata.
  Prova device eseguita e approvata.
- **Materiali:** `--mat-*` (carte), `--wallet-*` (portafogli), `--chip-*` (chip), `--aura-*`
  (aloni), `--object-ink`/`--object-ink-warm` (inchiostro fisso) sono **decorativi, non semantici**,
  identici nei due temi e limitati alla pagina Conti. Gli aloni sono tinte autonome
  (`--aura-clay` non coincide con `--mat-clay-3`). Il testo informativo piccolo usa l'inchiostro
  dedicato a **0,90** (minimo 5,38:1 su `--mat-green-2`); il brand/watermark a **0,55** è
  decorativo e non soggetto ad AA. Le basi dei materiali sono AA; gli accenti `--mat-*-3`,
  `--chip-*`, `--aura-*` non sono fondi di testo. **Foresta è un token riservato**: il contante
  singolo usa cognac su entrambi i client.
- **Eccezione di movimento:** `--motion-scene` 560 ms, `--motion-detail` 320 ms,
  `--motion-aura` 520 ms per mazzo, dettaglio e alone. Controlli, fogli, hover e pulsanti restano
  150–200 ms; su Android i `ModalBottomSheet` usano l'animazione Material 3 di sistema (differenza
  di piattaforma, non una nuova variante). Con reduced motion la coreografia salta allo stato
  finale.
- **Form e archiviati:** modale web per creazione/modifica, dialog Android, archiviati in modale
  web e sezione del foglio Android. Restano le regole di eliminazione/archiviazione e i controlli
  di saldo esistenti.
- **Accessibilità:** carta e rail da tastiera, focus visibile, focus trap nelle modali/fogli,
  `Esc`/back e ritorno del focus, etichette delle carte, foglio Tutti i conti come alternativa,
  TalkBack e scala font da provare sul device.
- **Perimetro:** l'eccezione materiali/inchiostro/motion vale solo per la pagina Conti e non
  diventa standard; niente dipendenze, nuovi breakpoint, colori o durate fuori dai token. La
  query per viewport bassi è geometria, non un breakpoint.

## Eccezioni geometriche registrate

- **Conti — viewport bassi (2026-12-02, DC-128):** la query
  `@media (max-width: 760px) and (max-height: 740px)` riduce spaziature e altezze del mazzo sui
  telefoni bassi. È un adattamento di **geometria** dentro il breakpoint mobile, **non** un nuovo
  breakpoint di layout; la regola 760/900 resta invariata. Non è una nuova variante visiva.

## Convenzioni osservate (esistenti, non approvate)

1. `tokens.css` è l'unico file con valori di colore; i CSS dei componenti condivisi stanno in
   `styles/*.css` (`empty-state.css`, `inline-message.css`) importati da `main.tsx`.
2. Primitive CSS piatte (`.card`, `.button.secondary`, `.badge.pending`, …) riusate nelle pagine.
3. Scala tipografica e spaziature applicate con valori letterali, non con token dedicati.
4. Feedback inline scritto a mano (`<p className="notice…">` / `<p className="error">`) accanto ai
   componenti condivisi `Toast` e `ConfirmModal`.
5. `docs/design/build/` è la pipeline dati→tavola (HTML autonomo, poster, verifica contrasti).
6. Nessun test frontend né baseline visiva: le verifiche sono build, controlli statici e ispezione.

## Wizard movimento (approvato dall’utente il 2026-11-13)

- **Web (implementato):** inserimento e modifica movimento in una modale a 3 passi (Importo →
  Dettagli → Conferma) con riepilogo laterale sempre visibile; tipo a pillola; importo digitabile
  con ± e slider a tacche 0–100 € a scatti di 0,50 €; conti in listbox app-style; due selettori
  Da/A per i trasferimenti; descrizione, categoria con icone e pillole recenti; data/ora con mini
  calendario e mini orologio; tag recenti; Conferma finale.
- **Android (implementato nella stessa modifica, build verde):** stesso flusso su 4 passi con riepilogo
  finale, tastierino custom, selettori conto in sovrimpressione, calendario/orologio e tag; verificato
  con `assembleDebug`/31 test/`lintDebug`, **non provato su device**.
- Non è un cambio di identità visiva: token e componenti condivisi restano la fonte. Il dettaglio
  operativo è in `layout-rules.md`; le verifiche in `verification.md`.

## Incoerenze osservate (aperte, non standard)

| # | Incoerenza | Evidenza | Effetto |
| --- | --- | --- | --- |
| 1 | palette chiara `--danger`/`--warn` cambiata dal 0.8.2 senza una DC dedicata | `tokens.css` `#b53535`/`#8a5604`; DC-090 approvava `#C23B3B`/`#9A6206`; `DESIGN.md` 0.9 documenta i nuovi valori; `Color.kt` usa ancora quelli DC-090 | web e Android divergono sul tema chiaro; il `check_design.py` la segnala come divergenza nota |
| 2 | tabelle su mobile: DC-085 prevedeva «tabelle→card» | implementazione e `DESIGN.md` §06 documentano tabelle con **scroll orizzontale** | divergenza tra decisione e realtà: da registrare o correggere |
| 3 | markup inline duplicato (`notice`/`error`) | 15+ file; `InlineMessage` introdotto solo sul Profilo | costo di manutenzione e stati incoerenti |
| 4 | `.page-heading`/`.section-heading` scritti a mano in 9+ pagine | `grep` su `pages/` | struttura ripetuta senza componente |
| 5 | proiezione Android incompleta (`warn-soft`, `accent-hover`, `accent-ink`, aloni, overlay) | `Color.kt`/`Theme.kt` | possibili derivazioni locali non tracciate |
| 6 | spaziature non tokenizzate | valori `rem` letterali nel CSS | nessun controllo automatico sul ritmo 4/8/12/16/24/32 |
| 7 | Home: importi dei movimenti firmati e colorati per direzione (spese «−»/`down`, entrate «+»/`up`, trasferimenti neutri), come sul client Android | `DashboardPage.tsx` (`compactAmount`), confronto con `RecentMovementsCard` Android | convenzione unica web↔Android per la direzione degli importi |
| 8 | Home: la card Conti mostra il saldo del periodo e tra parentesi il saldo attuale con i salvadanai, con una nota esplicita | `DashboardPage.tsx`, nota `.dash-note` | evita di confondere i due importi; `/accounts` mantiene la parentesi con il saldo attuale (allineamento in P-11) |
| 9 | Conti «Mazzo vivo»: riflessi e velature usano `--qr-surface`/`--overlay` sul web e `Color.White`/`Color.Black` con alpha in Compose | `accounts.css`, `AccountVisuals.kt` | decorazione non semantica; il controllo non rileva i colori Kotlin. Se serve parità formale, aggiungere token decorativi dedicati in U3, senza cambiarne il significato |

## Chiusure QA (2026-12-02)

- **Etichette degli oggetti (DC-128) — chiuso:** il testo informativo piccolo (tipo conto: CARTA,
  CONTO CORRENTE, CONTANTI) usa `--object-ink`/`--object-ink-warm` a **alpha 0,90**. Il contrasto
  effettivo minimo è **5,38:1** (`--object-ink` su `--mat-green-2`) e **8,52:1** per il caldo sul
  portafoglio: resta AA. Il **brand/watermark SPENDY** a **0,55** è decorativo e **non è soggetto
  ad AA**. `check_contrast.py` verifica il 90%; il residuo “etichette attenuate” non è più aperto.

## Proposte (in attesa di approvazione)

| # | Proposta | Perché | Impatto / approvazione |
| --- | --- | --- | --- |
| P-1 | registrare in una DC la palette chiara attuale e **allineare `Color.kt`** (`danger`, `warn`) a `tokens.css` | chiudere la divergenza web/Android con una fonte unica | cambia leggermente due colori Android; richiede approvazione e prova su dispositivo |
| P-2 | completare la migrazione a `InlineMessage` in tutte le pagine, inclusi gli errori di form | markup unico, stati coerenti | refactor meccanico senza cambio visivo; da fare in una modifica dedicata con build verde |
| P-3 | introdurre un componente `PageHeading`/`SectionHeading` condiviso | elimina la ripetizione in 9+ pagine | estensione compatibile; richiede approvazione perché tocca molte schermate |
| P-4 | introdurre token di spaziatura (`--space-*` sul ritmo 4/8/12/16/24/32) e migrare i valori | rendere il ritmo verificabile | migrazione estesa: approvazione esplicita |
| P-5 | infrastruttura di test frontend e baseline visive (es. Vitest + Playwright) | oggi non c'è alcun test UI automatico | **nuove dipendenze**: approvazione esplicita prima di installare |
| P-6 | completare la proiezione Android dei token mancanti | parità verificabile anche su Compose | da valutare per componente; nessuna urgenza |
| P-7 | service worker per la PWA offline | — | **non proposto**: DC-008/096 prevedono solo online |
| P-8 | navbar mobile Android: tre varianti valutate (01 Bolla, 02 Pillola, 03 Barretta) in `docs/design/navbar-preview.html` | riferimento esterno rivisto con i token Spendy | **ritirata**: la 01 è stata implementata e rifiutata in collaudo (bolla troppo grande, barra staccata, icona tagliata); codice ripristinato. Nuovo prototipo M3-style in valutazione (P-9) |
| P-9 | navbar mobile Android in stile **Material 3** (barra agganciata 80 + inset, indicatore a pillola, etichette 12 sp): prototipo in `docs/design/navbar-m3-preview.html` | risposta al rifiuto della «Bolla» | **ritirata in collaudo**: non gradita all'utente; sostituita dal laboratorio di cinque prototipi (P-10) |
| P-10 | **cinque prototipi navbar** agganciati al bordo (Linea, Blocco, Cerchio, Segmenti, Minimal in vetro) in `docs/design/navbar-lab-preview.html` | risposta al rifiuto di «Bolla» e M3 | **approvata come DC-109**: scelta la 05 «Minimal» in vetro; implementata; prova su device ancora da fare (telefono scollegato durante l'installazione) |
| P-11 | unificare la convenzione della parentesi saldo tra Home e `/accounts` (etichetta «nel periodo» / «saldo», oppure un solo importo) | la stessa forma oggi ha due significati tra le due schermate | richiede approvazione; può cambiare la lista conti di `/accounts` |

P-8 è stata implementata come DC-108 e poi **ritirata**: la variante 01 «Bolla» non è piaciuta in prova sul dispositivo (bolla troppo grande e rialzata, barra flottante staccata dal resto, spazio vuoto, icona tagliata durante il sollevamento). Il codice è ripristinato alla `NavigationBar` Material 3 e il dispositivo è tornato all'APK ufficiale `0.8.2`. La preview locale `docs/design/navbar-preview.html` resta come memoria delle varianti scartate. **P-9** (Material 3) è stato **ritirato in collaudo** su richiesta dell'utente. **P-10** è stato **approvato come DC-109**: la variante 05 «Minimal» è implementata (senza blur, dopo revisione); le altre quattro proposte restano documentate nella preview locale.

## Deprecati

Nessun elemento è stato approvato come deprecato. Candidati da valutare (richiedono approvazione):

- markup `<p className="notice…">` / `<p className="error">` scritto a mano al posto di
  `InlineMessage` (dopo la migrazione completa);
- `.page-heading`/`.section-heading` scritti a mano al posto del futuro componente condiviso.

## Procedura per nuove varianti ed eccezioni

1. **Classifica**: uso esistente · estensione compatibile · nuova variante · eccezione di
   piattaforma · nuova decisione.
2. **Verifica** se un componente/token esistente risolve già il caso; documenta perché non basta.
3. **Proponi** all'utente con 1–3 alternative, impatto visivo, costo e verifiche possibili. Non
   approvare da solo.
4. **Se approvato**: registra la decisione in `.spendy-wiki/DECISIONS.md` (`DC-*`), aggiorna
   `DESIGN.md` se cambia l'identità e questo file; per un'eccezione di piattaforma aggiorna
   `platform-matrix.md`.
5. **Implementa** con token/componenti riusati, aggiorna catalogo e verifiche nella stessa modifica.
6. **Se non approvato**: resta `Proposto` qui; non entra nel codice come regola implicita.

## Nota sul versionamento

`DESIGN.md` **0.10.0** (2026-12-02) è allineato alla release di prodotto **0.11.0** e descrive la
pagina Conti «Mazzo vivo» **approvata, implementata e pubblicata; web e Android verificati**
(DC-128), oltre a grafico esplorabile, ultimo utilizzo, categoria automatica (DC-125…127) e avviso
di aggiornamento Android (DC-124).
La release di prodotto **0.11.0** è **rilasciata** il 2026-12-02. Le modifiche del livello
operativo (catalogo, regole, controlli, consolidamenti di token senza cambio visivo) **non**
cambiano la versione dell'identità; cambiano solo quando cambia un valore visivo approvato.
