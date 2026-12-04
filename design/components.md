# Catalogo componenti

Solo componenti **realmente presenti**, con percorso e uso veri. Il dettaglio visivo normativo è in
`DESIGN.md` §08–09; qui c'è il catalogo operativo per riuso e modifica.

Legenda adozione: **condiviso** = usato da più schermate · **locale** = in una schermata ·
**parziale** = introdotto e usato in alcuni punti, migrazione del resto proposta.

> **Stato 2026-11-11 (release `0.8.4`, DC-114…117):** i componenti nuovi sono nel codice e nel
> catalogo reale; sono **verificati sul web** (build, controlli statici, ispezione visiva 390/1440 px
> nei due temi) e **compilati/testati su Android** (`assembleDebug`, 31 test unitari, `lintDebug`).
> Non c'è stata una prova Android su device/emulatore: gli stati nativi non sono verificati a runtime.

> **Stato 2026-12-02 (DC-128, revisione 1 inclusa):** i componenti della pagina Conti «Mazzo
> vivo» sono **implementati e pubblicati** nel web e in Android nella `0.11.0`. Il **web è verificato** (lint/build, controlli,
> ispezione 1440/390 px nei due temi, 761–900 px, interazioni, tastiera/focus, reduced motion;
> sfondo continuo, barra per conto senza legenda, ventaglio ordinato); Android è **compilato,
> testato** (`assembleDebug`, test unitari, lint) e **provato sul device dall'utente**.
> Release 0.11.0 pubblicata.

## Componenti React (`apps/frontend/src/components/`)

| Componente | Percorso | Varianti / props | Stati | Adozione |
| --- | --- | --- | --- | --- |
| `Layout` | `Layout.tsx` | shell, topbar con **7 voci** e avatar, menu profilo con testata (foto/nome/cognome/email) e voci Profilo, Impostazioni, Import/Export, Cestino, Esci; prima voce **Home** (icona `house`), ultima **Gruppi** (icona `users`, 2026-12-04); footer (`Spendy · v0.8.4`) | voce attiva, hover, menu aperto/chiuso, `Esc`, click esterno, avatar foto/iniziali | condiviso (tutte le pagine autenticate) |
| `SpendyBottomBar` | `ui/components/SpendyBottomBar.kt` | variante «Minimal» (DC-109): 60 dp + inset, senza linea/indicatore, superficie piena con sfumatura di 16 dp in alto (niente blur); contenuti e FAB riservano **72 dp + inset di navigazione di sistema** (0.11.1). Voci **Home, Movimenti, Salvadanai, Investimenti, Automazioni**, senza «Altro» (DC-114) | default, press (ripple), focus, selected, swipe col pager | condiviso (MainScreen, 5 tab Android) |
| `AccountsMenu` | `AccountsMenu.tsx` | popover ancorato all'icona wallet della card saldo: conti + saldi + «Tutti i conti» | aperto/chiuso, hover, focus, `Esc`, click esterno, vuoto | Home web |
| `CategoryIcon` | `CategoryIcon.tsx` | icona Lucide + nome opzionale, taglia 14–20 px | default, `currentColor`, decorativa/etichettata | movimenti, selettore, gestione categorie, filtri, grafico |
| `CategorySelect` | `CategorySelect.tsx` | listbox accessibile con icone; `value`/`onChange` | chiuso/aperto, focus, tastiera, errore | form movimento e filtri |
| `CategoryIconPicker` | `CategoryIconPicker.tsx` | griglia del catalogo di 29 icone con etichette italiane | selezionata, hover, focus, tastiera | modale gestione categorie |
| `AuthHero` | `AuthHero.tsx` | `glow?: boolean`; lockup theme-swapped | dark/light, glow | condiviso (4 usi: login, registrazione, attesa, setup) |
| `Guards` / `LoadingScreen` | `Guards.tsx` | `ProtectedRoute`, `ProfileRoute`, `AdminRoute`, `LoadingScreen` | caricamento, redirect | condiviso (routing) |
| `EmptyState` | `EmptyState.tsx` | `illustration` (id dell'icona Lucide), `title`, `description?`, `actionLabel?`, `onAction?`; icona 96 px, tratto 1,5, accento opacità 0,85 | con azione / senza azione | condiviso (13 usi in 8 pagine, dal 2026-12-04) |
| `Illustrations` | `Illustrations.tsx` | **7 glifi Lucide** per gli stati vuoti: portafoglio, ricevuta, salvadanaio, andamento, orologio, pattumiera (DC-120) e **persone** per i gruppi (2026-12-04, solo web in questa fase) | `currentColor` (accento), 96 px, tratto 1,5, `aria-hidden` | condiviso via `EmptyState` |
| `SkeletonLines` | `SkeletonLines.tsx` | `rows`, `variant: lines/cards`, `label` | `role="status"`, blocchi `aria-hidden` | condiviso (cestino, investimenti, dispositivi) |
| `ToastProvider` / `useToast` | `Toast.tsx` | `notify(message, action?)`; max 3 visibili, 8 s, chiusura | azione, annulla, chiusura ×, `aria-live="polite"` | condiviso (7 pagine) |
| `ConfirmModal` | `ConfirmModal.tsx` | `title`, `summary[]`, `confirmLabel`, `busy` | focus iniziale su Annulla, focus trap, `Esc`, busy | condiviso (8 usi in 5 pagine) |
| `InlineMessage` | `InlineMessage.tsx` | `tone: success / warning / error` | notice successo/attenzione, errore di form | **parziale**: introdotto su Profilo (8 usi); il resto usa ancora markup ad hoc |
| `TrendChart` | `Charts.tsx` | `points: SeriesPoint[]`; tooltip, crosshair, punto selezionato, legenda a pulsanti, tabella `visually-hidden`, tastiera (frecce/Home/End/Esc) | linea piena saldo, tratteggio patrimonio, serie attive/disattive, hover/focus/tap, `aria-pressed` | Home web |
| `InOutBars` | `Charts.tsx` | `income`, `expense` (totali) | percentuali, barra segmentata `up`/`down`, totali a zero | Home web |
| `CategoryBars` | `Charts.tsx` | `rows: CategoryTotal[]` con icona della categoria (0.8.4) | barre orizzontali, icone, etichette | Home web |
| `TransactionIcon` | `TransactionIcon.tsx` | `transaction`, `size`; esporta `MovementKindIcon` | icona categoria (fallback icona del tipo) a sinistra della riga movimento; icona del tipo nelle righe compatte della Home | dashboard, Movimenti |
| `ImportExportSection` | `ImportExportSection.tsx` | import/export nelle Impostazioni; CSV a 6 colonne e archivio schema 5 (0.8.4) | analisi, anteprima, esito, errore | Impostazioni |
| `DevicesSection` | `DevicesSection.tsx` | dispositivi, pairing QR/codice | caricamento, rinomina, revoca, QR creato/scaduto, errore | Impostazioni |
| `TwoFactorSection` | `TwoFactorSection.tsx` | 2FA TOTP per l'admin (DC-121): stato, QR `otpauth`, segreto, conferma, codici di recupero monouso, rigenerazione, disattivazione | caricamento, attiva/disattiva, conferma, codici mostrati una volta, copia, errore | Impostazioni (solo admin globale) |
| `SessionsSection` | `SessionsSection.tsx` | politica sessioni web (12 h, 2 h di inattività), altre sessioni attive, revoca delle altre sessioni (DC-122) | caricamento, nessuna altra sessione, conferma modale, esito, errore | Impostazioni (tutti gli utenti) |
| `McpSection` | `McpSection.tsx` | endpoint MCP con guida client/token, elenco token con revoca, matrice permessi per singola operazione raggruppata per area (DC-123) | caricamento, token creato mostrato una volta, matrice con ricerca e azioni per area, salvataggio con password, revoca | Impostazioni (account normali) |

I componenti sono esportati con nome e usati direttamente dalle pagine; non c'è un barrel file né
un catalogo interattivo (la tavola `docs/design/` è una rappresentazione, non una storybook).

## Gruppi (web e Android beta, 2026-12-04; DC-130/DC-131)

La sezione condivisa usa la shell e i token esistenti, con la direzione approvata «Variante B —
Bacheca». Non introduce una seconda palette: gli avatar dei membri derivano dai materiali
`--mat-*`, i badge dai token semantici, le superfici da `--bg1`/`--line`. Su Android è una
**beta esplicita**, raggiungibile dal menu avatar e disponibile solo in modalità server.

| Componente | Percorso | Contenuto | Stati |
| --- | --- | --- | --- |
| `GroupUI` | `components/groups/GroupUI.tsx` | `MemberAvatar` (iniziali, tono stabile), `AccountAvatar` (icona per tipo conto), `GroupTabs` (Bacheca, Pareggiamenti, Cassa, Membri), helper dei badge, `GroupPageSkeleton` | attivo/inattivo, caricamento, quote accettate/in attesa/rifiutate |
| Pagine gruppo | `pages/GroupsPage.tsx`, `GroupDetailPage.tsx`, `GroupExpensePage.tsx`, `GroupSettlementsPage.tsx`, `GroupCashPage.tsx`, `GroupMembersPage.tsx`, `GroupCreatePage.tsx` | elenco con inviti e notifiche, bacheca con eventi e azioni, nuova spesa con anteprima quote, pareggiamenti, cassa (conti, ricariche, trasferimenti, prelievi/rimborsi), membri/inviti/ruoli, creazione gruppo | caricamento/errore/vuoto, azioni in corso, conferme distruttive |
| Stili | `styles/groups.css` | `.group-row`, `.group-meta`, `.group-side`, `.group-avatar`, `.member-avatar`, `.group-cover`, `.feed*`, `.group-tabs` | solo token; nessun colore o durata grezzi |

| Componente Android | Percorso | Contenuto | Stati |
| --- | --- | --- | --- |
| `GroupsScreen` / `GroupsViewModel` | `ui/groups/GroupsScreen.kt` | elenco gruppi con inviti, notifiche, beta notice, creazione gruppo, card con cassa/saldo/quote | caricamento, errore, vuoto, locale non disponibile |
| `GroupDetailScreen` / `GroupDetailViewModel` | `ui/groups/GroupDetailScreen.kt`, `GroupDetailViewModel.kt` | tab **Bacheca / Saldi / Cassa / Membri**; quote, approvazioni, saldi, conti, richieste e gestione membri | caricamento, errore, dialoghi, conferme, uscita/eliminazione |
| `GroupDialogs` | `ui/groups/GroupDialogs.kt` | nuova spesa equalitaria, pareggiamento, conto, ricarica, richiesta cassa, invito, impostazioni | salvataggio, annullamento, errori |
| `GroupMath` | `ui/groups/GroupMath.kt` | ripartizione equalitaria in centesimi e formato decimale API | coperto da test unitari |
| `GroupRepository` | `data/GroupRepository.kt` | tutte le chiamate `/api/finance/groups/…` | solo server |

**Perimetro:** web completo; Android **beta** con limiti dichiarati (divisioni a importo/percentuale,
trasferimenti tra conti di gruppo, modifica conti oltre l'archiviazione, conto personale nel gruppo,
storico movimenti della cassa e gruppi in archivio locale). L'icona `users` dello stato vuoto e la
voce di navigazione sono presenti su entrambi i client; su Android la voce è nel menu avatar come
«Gruppi (beta)».

## Componenti Android aggiunti nella 0.8.4

Sono moduli Kotlin di supporto ai componenti sopra; l'app è compilata e testata ma non provata su
device/emulatore in questa sessione.

| Componente | Percorso | Contenuto | Stato |
| --- | --- | --- | --- |
| `CategoryIcons.kt` + selettore | `apps/android/.../ui/`, `data/model/` | mappatura icona → drawable Lucide (29) e griglia di scelta | compilato/testato, resa non provata su device |
| Avatar con foto | `data/AvatarRepository.kt`, top bar | foto da endpoint avatar con cache per `avatar_updated_at`, fallback iniziali; upload/rimozione in modalità server, solo iniziali in locale | compilato/testato, upload/rimozione non provati su device |
| `DatabaseMigrations.kt` (Room 6→7) | `data/local/` | `local_transactions.time` default 12:00, `local_categories.icon` default `tag` | compilato/testato, migrazione non provata a runtime |

## Avviso di aggiornamento Android (DC-124)

| Componente | Percorso | Contenuto | Stato |
| --- | --- | --- | --- |
| `UpdateOverlay` | `apps/android/.../ui/update/UpdateOverlay.kt` | card modale in sovraimpressione sopra l'app: eyebrow «Nuova versione disponibile», titolo = versione, prima parte delle note in Markdown (titoli, grassetto/corsivo, codice, elenchi), azioni **Ignora** e **Scarica**; chiusura con back = Ignora | implementato; build, 46 test unitari e lint verdi (2026-11-19), prova su device non eseguita |
| `UpdateViewModel` + `UpdateChecker` | `ui/update/`, `data/update/` | lettura anonima di GitHub Releases una volta per avvio, confronto semver, versione ignorata persistita; errori di rete silenziosi | implementato; nessuna dipendenza nuova |

## Rifiniture 2026-12-01 (DC-125…127)

| Componente | Percorso | Contenuto | Stato |
| --- | --- | --- | --- |
| `TrendChart` esplorabile | `apps/frontend/src/components/Charts.tsx` | tooltip con data/saldo/patrimonio, crosshair, punto attivo, legenda che mostra/nasconde le serie, tastiera, tabella per screen reader | web lint/build verdi; ispezione visiva non eseguita (browser non disponibile) |
| `BalanceChart` esplorabile | `apps/android/.../ui/main/MainScreen.kt` | tap/drag orizzontale, guida e punto selezionato, riga con data/saldo/patrimonio, hint iniziale | Android compilato, 49 test unitari e `lintDebug` verdi; prova su device non eseguita |
| Default conto spesa | `MovementsPage.tsx`, `MovementWizard.kt` | conto dell'ultima spesa da conto, fallback al primo attivo; scelta manuale prevalente | web lint/build; Android compilato/testato/lint; test backend |
| Ordinamento per ultimo utilizzo | `AccountsPage`, `SavingsPage`, `AccountsMenu`, Android liste | `last_used_at` dal server/Room; attivi prima, mai usati in fondo | test backend; web lint/build; Android compilato/testato/lint |
| Categoria automatica | `MovementsPage.tsx`, `MovementWizard.kt` | auto-selezione sopra soglia, indicatore «Categoria scelta automaticamente», scelta manuale bloccante, fallback rule-based/«Altro» | 453 test backend; web lint/build; Android compilato, 49 test e lint verdi |

## Conti «Mazzo vivo» (DC-128, approvati, implementati e pubblicati il 2026-12-02; web e Android verificati)

Il codice è **implementato e rilasciato** in entrambi i client (`0.11.0`). Il **web è verificato** con build, controlli e
ispezione visiva; Android è **compilato, testato e provato su device dall'utente**. La tabella mappa i
**nomi di design** ai file effettivamente presenti.

### Web (`apps/frontend/src/components/accounts/`)

| Nome di design / componente | Percorso effettivo | Varianti / stati | Adozione |
| --- | --- | --- | --- |
| `WalletCard` / `AccountCard` → `AccountArt` | `AccountArt.tsx` | portafoglio cognac (foresta token riservato) o carta verde/blu/prugna; testo informativo a 0,90 (`--object-ink-warm`/`--object-ink`), brand/watermark 0,55 decorativo; con contenuto o solo oggetto; decorativo `aria-hidden` | pagina Conti: showroom, mazzo, ventaglio |
| `AccountShowroom` → `AccountsShowroom` | `AccountsShowroom.tsx` | rail + scena + dettaglio; **barra per conto senza legenda**; **ventaglio ordinato** (precedenti a sinistra, successivi a destra, selezionato al centro); sfondo continuo; selezione da carta/rail e **rotella/trackpad** (passi multipli, throttle breve); compatto 761–900 px con dettaglio sotto la scena; focus visibile | web desktop; pagina Conti |
| `AccountDeck` → `AccountsDeck` | `AccountsDeck.tsx` | mazzo verticale con snap; riposo, trascinamento, assestato; carta presa e messa sotto; **barra per conto senza legenda**; reduced motion | web mobile ≤760 px; pagina Conti |
| `AccountListSheet` | `AccountsSheets.tsx` (`AccountListSheet`) | foglio «Tutti i conti»; riga attiva, overflow azioni, footer Archiviati, focus trap, `Esc` | web mobile; pagina Conti |
| `AccountActionSheet` | `AccountsSheets.tsx` (`AccountActionsSheet`) | Modifica / Archivia / Elimina; conferma distruttiva | web mobile; pagina Conti |
| `AccountFormModal` | `AccountFormModal.tsx` | creazione/modifica; nome, tipo, **colore** (scelte per tipo), saldo iniziale solo in creazione; busy, errore, focus trap | pagina Conti (web) |
| `ArchivedAccountsModal` | `ArchivedAccountsModal.tsx` | elenco archiviati, vuoto, riattivazione, eliminazione quando consentita, busy/errore | pagina Conti (web) |
| supporto | `ModalFrame.tsx`, `materials.ts`, `AccountsMazzoSkeleton.tsx` | focus trap/`Esc`/ritorno del focus; materiali, colori e tipi; skeleton coerente (showroom desktop, compatto, mazzo mobile) | modali, fogli, pagina Conti |

### Android (`apps/android/.../ui/accounts/`)

| Nome di design / componente | Percorso effettivo | Varianti / stati | Adozione |
| --- | --- | --- | --- |
| `WalletCard` / `AccountCard` → `AccountObject` | `AccountVisuals.kt` | portafoglio cognac (foresta token riservato) o carta; materiali come web; **logo Spendy reale**; **tipo e nome del conto**; testo informativo a 0,90, brand/watermark 0,55 decorativo; oggetti disegnati su Canvas; contenuto o solo oggetto | pagina Conti: mazzo, dettaglio |
| `AccountDeck` → `AccountMazzo` + `DeckMotion` | `AccountsScreen.kt`, `DeckMotion.kt` | pager verticale con snap; presa/sollevamento/lato/sotto; carte sotto che salgono; **gesto bidirezionale**; alone; **barra per conto senza legenda**; **scheletro della scena**; reduced motion | pagina Conti (Android) |
| `AccountListSheet` → `AllAccountsSheet` | `AccountsScreen.kt` | foglio «Tutti i conti» con sezione **Archiviati**; riga attiva, overflow, back, safe area | pagina Conti (Android); via accessibile al cambio carta |
| `AccountActionSheet` → `AccountActionsSheet` | `AccountsScreen.kt` | Modifica / Archivia / Elimina; conferma distruttiva | pagina Conti (Android) |
| `AccountFormDialog` → `AccountDialog` | `AccountsScreen.kt` | creazione/modifica; busy, errore, back, focus | pagina Conti (Android) |
| `ArchivedAccountsSection` | `AccountsScreen.kt` (`AllAccountsSheet`) | sezione del foglio; vuoto, riattivazione, eliminazione quando consentita | pagina Conti (Android) |
| dati | `Models.kt` (`lastUsedAt`), `FinanceRepository.kt`, `util/LastUsed.kt` | server e archivio locale; formattazione relativa, «Mai» | pagina Conti (Android) |
| test | `src/test/.../ui/accounts/DeckMotionTest.kt` | path del mazzo e indice attivo | verifica unitaria, non prova su device |

Note di riuso:

- Sono componenti **locali alla pagina Conti**: non c'è adozione prevista altrove. Non usare i
  materiali per altre card o stati.
- Il foglio Tutti i conti è la via accessibile per cambiare carta; il mazzo non è l'unico modo.
- Web e Android condividono token, testi e formati; la resa nativa è Compose, non pixel del
  browser. Le differenze intenzionali sono in [`platform-matrix.md`](./platform-matrix.md).
- Nessun nuovo colore, raggio o durata fuori da `tokens.css`/`Color.kt`/`Motion.kt`.
- **Stato:** web e Android verificati e pubblicati nella `0.11.0`; prova visiva sul device eseguita e approvata;
  APK firmata e pubblicata.

## Primitive CSS (nessun componente React)

Stanno in `apps/frontend/src/styles.css` e si usano con `className`; sono il livello più riusato.

| Primitive | Classi | Varianti / stati |
| --- | --- | --- |
| Bottoni | `button`, `.button`, `.secondary`, `.ghost`, `.danger`, `.small-button`, `.link-button`, `.icon-button` | default, hover, focus-visible, disabled, busy (testo «Salvataggio…») |
| Campi | `input`, `select`, `label`, `.stack`, `.form-grid`, `.checkbox-row`, `.radio-group`, `.file-field`, `.search-clear` | focus/anello, errore, disabled |
| Card e contenitori | `.card`, `.card.narrow`, `.stack`, `.stack-page`, `.two-columns(.equal/.matched)`, `.grid` | densità/colonne responsive |
| Badge e pillole | `.badge`, `.badge.pending`, `.badge.rejected/.disabled`, `.period-segmented`, `.dash-range`, `.theme-choice` | attivo, hover, stati semantici |
| Modali | `.modal-backdrop`, `.modal`, `.modal-wide`, `.modal-close` | aperta, busy, focus trap |
| Tabelle | `table`, `.table-wrap`, `.import-table` | scroll orizzontale, righe |
| Feedback | `.toast`, `.toast-stack`, `.notice`, `.error`, `.error-text`, `.skeleton`, `.empty-state` | success/warning/errore/caricamento |

Attenzione: `.notice`/`.error` **non** sono più definiti in `styles.css` ma in
`styles/inline-message.css`; per il nuovo codice usare `<InlineMessage>`.

## Markup ad hoc da non imitare (esistente, consolidamento proposto)

| Pattern | Dove (esempi) | Stato |
| --- | --- | --- |
| `<p className="notice success">…</p>` | Admin, Account, Accounts, Savings, Movements, Automations, Investments, Login, Import | esistente; **proposta** di migrazione a `InlineMessage` |
| `<p className="error">…</p>` / `<div className="error">…</div>` | 29 occorrenze in 15 file (Import, Admin, Dashboard, auth, Settings, …) | esistente; proposta di migrazione (attenzione ai `<div>` con contenuto complesso) |
| `.page-heading` + `<h1>` scritto a mano | 9 pagine (Dashboard, Movements, Accounts, Savings, Automations, Investments, Trash, Import) | esistente; un `PageHeading` condiviso è una **proposta**, non una regola |
| `.section-heading` + `<h2>` scritto a mano | Account, Settings, ImportExportSection, DevicesSection | esistente |

## Regole di riuso

1. Cerca prima nel catalogo e con `grep` le classi esistenti: non creare un componente per un solo
   caso senza motivarne l'utilità.
2. Un componente condiviso si modifica considerando **tutti** gli usi elencati qui.
3. Gli stati nuovi (loading, errore, vuoto) si aggiungono al componente, non alla singola pagina.
4. Un componente nuovo entra in questo catalogo nella stessa modifica, con percorso, varianti e
   stato di adozione.
5. Il markup ad hoc non è vietato in assoluto, ma non è il modello da seguire per il nuovo codice.
