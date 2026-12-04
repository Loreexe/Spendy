# Regole di layout e navigazione

Fonte normativa: `DESIGN.md` §06. Qui le regole operative verificate sul codice reale
(`apps/frontend/src/styles.css`, `Layout.tsx`, `App.tsx`).

> **Aggiornamento 2026-11-12 — rifiniture Home (non rilasciate):** toolbar mobile impilata, importi firmati, stati vuoto/caricamento/errore accessibili, grafico leggibile a 390 px. Vedi la sezione «Home e portafoglio».
>
> **Aggiornamento 2026-11-11 — release `0.8.4` (DC-114…117):** le parti contrassegnate «0.8.4»
> sono **implementate e verificate sul web** (ispezione visiva 390/1440 px nei due temi); su Android
> sono **compilate e testate** (`assembleDebug`, 31 test unitari, `lintDebug`) ma **non provate su
> device/emulatore**. Le regole senza etichetta descrivono la base consolidata.

## Shell web

| Elemento | Regola reale | Note |
| --- | --- | --- |
| `.app-shell` | colonna, `min-height: 100vh` | footer in fondo anche con poco contenuto |
| `.app-header` | sticky in alto, sfondo `--page-background` fisso, padding `0.85rem clamp(1rem, 4vw, 2.5rem)` | nessuna linea di stacco (DC-098) |
| `.app-nav` | barra orizzontale centrata, **7 voci** icona + etichetta; admin: una sola voce «Amministrazione». La prima voce è **Home** (icona `house`), poi Movimenti, Conti, Salvadanai, Automazioni, Investimenti e **Gruppi** (icona `users`, 2026-12-04) | voce attiva evidenziata |
| avatar + menu | a destra, dropdown con voci Profilo, Impostazioni, Cestino, Esci. 0.8.4: **testata** con foto/nome/cognome/email e voci Profilo, Impostazioni, **Import/Export**, Cestino, Esci (admin: Profilo, Impostazioni, Amministrazione, Esci) | `Esc`, click esterno, chiusura alla scelta |
| `.app-main` | `max-width: 1080px`, centrato, padding `clamp(1.5rem, 4vw, 3rem) clamp(1rem, 4vw, 2rem)` | nessuna larghezza fissa di pagina |
| `.app-footer` | brand + versione, bordo superiore | |

## Breakpoint effettivi

Nel CSS esistono **due breakpoint di larghezza**, non una scala arbitraria; la query su altezza
≤740 px dei Conti è geometria, non un terzo breakpoint (vedi sotto):

| Breakpoint | Uso |
| --- | --- |
| `max-width: 900px` | dashboard: `.stat-grid` a 2 colonne, `.dash-summary`/`.dash-charts-row` a 1 colonna, `.dash-breakdown` a 2 |
| `max-width: 760px` | **mobile**: topbar → bottom bar fissa, griglie a 1 colonna, righe entità in colonna, padding inferiore `5.5rem` per la barra; Home: toolbar periodo/date impilata, pill a capo (attivo `accent-soft`), target ≥44 px |

Regole:

- Sotto 760 px la navigazione diventa `.app-nav` **fissa in basso**, con blur, `env(safe-area-inset-bottom)`
  e icone + etichette compatte; il contenuto riceve padding di compensazione.
- Non introdurre nuovi breakpoint per una singola schermata: se serve, aggiorna questo file e
  `platform-matrix.md` e proponi la modifica.
- Le griglie usano `minmax(0, 1fr)` e `flex-wrap`; nessuna altezza fissa di card o pagina.
- Tabelle informative: `.table-wrap` con scroll orizzontale anche su mobile; non diventano card.

## Pattern di pagina (approvati)

- **Pagina** per flussi lunghi e liste principali; **modale** per conferme e dettagli brevi;
  **CRUD inline** nella pagina per salvadanai, automazioni e movimenti. **Conti** fa eccezione
  (DC-128): showroom desktop, mazzo mobile, modale web e dialog Android, non form inline.
- **Wizard movimento (2026-11-13, approvato via preview e implementato web):** la pagina Movimenti apre un
  `+ Nuovo movimento` / modifica in una **modale a 3 passi** (Importo → Dettagli → Conferma) con
  **riepilogo laterale sempre visibile** su desktop; a ≤760 px la modale occupa la larghezza utile,
  il riepilogo va sotto il contenuto e le azioni restano raggiungibili; a ≤900 px il riepilogo passa
  sotto. Il passo 1 include pillola tipo, importo digitabile con ± e slider a tacche 0–100 € (0,50 €),
  conti con listbox app-style e due selettori Da/A per i trasferimenti; il passo 2 descrizione,
  categoria con icone e pillole recenti; il passo 3 data/ora con mini calendario e mini orologio,
  tag recenti e **Conferma**. Su Android il flusso è a **4 passi** con riepilogo finale (vedi
  `platform-matrix.md`).
- **Home (web)**: pill periodo → riepilogo con 4 metriche e portafoglio → card «Grafici del periodo» (andamento, entrate vs uscite e categorie) → elenchi Conti/Salvadanai → ultimi 4 movimenti compatti (icona categoria a sinistra, icona del tipo accanto all'importo, senza righe contabili). Su mobile la stessa sequenza in colonna. Modifica successiva alla `0.8.4` (non rilasciata): rimossi i tasti `+ Movimento`/`Trasferimento` e ripristinato il resto della Home precedente, mantenendo la prima card con il portafoglio.
- **Skeleton di pagina (2026-11-12, non rilasciato)**: ogni route usa lo skeleton della propria forma (`components/PageSkeletons.tsx`, `RouteSkeleton` per il fallback setup/auth): heading reale, card e righe corrispondenti alla pagina; Home ha `HomeSkeleton` completa. La vecchia card centrata di `LoadingScreen` non è più usata dai guard né dalle pagine principali.
- **Home — rifiniture 2026-11-12 (non rilasciate)**: a ≤760 px la toolbar va a capo (niente scroll orizzontale), i target salgono a ≥44 px; gli importi dei movimenti sono firmati e colorati per direzione (spese «−»/`--down`, entrate «+»/`--up`, trasferimenti neutri) come su Android; le righe compatte restano su una linea con titolo troncato; i grafici sono nascosti quando non hanno dati; le liste vuote usano `EmptyState` con CTA; caricamento con skeleton che riproduce la struttura delle card reali (hero, grafici, elenchi, movimenti) e `aria-busy`, mostrato **dalla prima pittura** anche durante setup/auth (fallback di route al posto della card centrata), aggiornamento con stato live, errore con `role="alert"`, «Riprova» e nota sui dati non aggiornati; etichette del grafico Andamento con corpo reso ≥11 px. La card Conti mostra la nota «Saldo del periodo; tra parentesi il saldo attuale con i salvadanai» e «Saldo conti» resta neutro.
- **Impostazioni/Profilo**: sezioni `.profile-section` con
  `.section-heading` e form `.stack`; nessuna didascalia esplicativa.
- **Auth/setup**: `.card.narrow` (max 420 px) centrata con `AuthHero` e glow.

## Home e portafoglio (0.8.4, implementato)

Ordine dei contenuti della Home (web e Android hanno contenitori diversi):

**Web** (modifica successiva alla `0.8.4`, non rilasciata):
1. **Eyebrow «Home»** e selettore periodo a pillole.
2. **Card saldo del periodo** con quattro metriche e **icona wallet in alto a destra**.
3. **Card «Grafici del periodo»** con Andamento saldo/patrimonio, poi Entrate vs uscite e Spese
   per categoria affiancate.
4. **Elenchi Conti e Salvadanai** in due colonne, con «Gestisci».
5. **Ultimi 4 movimenti compatti**: data, ora, categoria e icona del tipo; nessuna riga contabile, icona categoria più grande a sinistra.
6. Niente azioni rapide in Home.

**Android** (0.8.4, invariata): card saldo → azioni rapide `+ Movimento`/`Trasferimento` (dialogo
Movimenti col tipo già scelto) → ultimi 3 movimenti → tre card separate (Entrate vs uscite,
Andamento, Spese per categoria).

**Popover del portafoglio** (`AccountsMenu`, solo web): ancorato all'icona wallet della card saldo,
elenca i conti con il saldo e la voce «Tutti i conti»; si chiude con `Esc`, click esterno o scelta;
focus visibile e target ≥ 44 px; non è una pagina e non duplica la destinazione «Conti» della
topbar. Su Android il portafoglio apre direttamente la **pagina Conti**.

## Grafico Andamento e ultimo utilizzo (2026-12-01, DC-125/127)

- **Tooltip web**: ancorato al punto selezionato, larghezza minima ~9,5 rem, superfici `--bg1`,
  bordo `--line`, ombra `--shadow-soft`; si allinea a sinistra/destra agli estremi per non uscire
  dalla card. Non intercetta il puntatore (`pointer-events: none`).
- **Legenda web**: pulsanti con linea piena/tratteggiata, target ≥ 44 px e `aria-pressed`; cliccare
  una serie non può nascondere entrambe. Il grafico ha `touch-action: pan-y` per non bloccare lo
  scroll verticale su mobile.
- **Tastiera/screen reader**: il grafico è focusabile, frecce/Home/End/Esc gestiscono il punto,
  `role="status"` riporta la selezione e una tabella `visually-hidden` contiene tutti i valori.
- **Android**: tap o trascinamento orizzontale selezionano il punto; guida verticale e cerchi sulle
  due serie; sotto il grafico una riga con data, saldo e patrimonio (o l'hint iniziale).
- **Conti e salvadanai**: ordine per `last_used_at` (ultima riga non tecnica), attivi prima,
  archiviati e mai usati in fondo, nome come spareggio; lo stesso ordine in pagine, Home e
  selettori. Il form spesa usa il conto dell'ultima spesa da conto, non il primo alfabetico.

## Pagina Conti — «Mazzo vivo» (DC-128, approvata e implementata il 2026-12-02; web e Android verificati e pubblicati nella 0.11.0)

Sostituisce la lista con form inline. Solo i conti **attivi** stanno nel mazzo e nel totale; gli
archiviati sono separati con conteggio. Il breakpoint mobile resta **760 px** e il breakpoint
intermedio **900 px**: non se ne introducono altri.

### Web desktop (>900 px)

- **Showroom a tre colonne** dentro `.app-main` (max 1080 px): **rail** a sinistra, **scena** al
  centro, **dettaglio** a destra. Lo showroom usa lo **sfondo continuo** della pagina: niente
  pannello con gradiente, pattern o bordo proprio.
- Rail: eyebrow «Patrimonio», titolo «Conti», totale dei soli attivi, **barra di distribuzione con
  una sezione per ogni conto attivo** (materiale del conto, proporzionale al saldo, **senza
  legenda**), righe dei conti (materiale, nome, saldo), **Nuovo conto**, **Archiviati (n)**.
- Scena: carta attiva davanti e **ventaglio ordinato di tutti i conti attivi**: i conti precedenti
  al selezionato stanno a sinistra, i successivi a destra; il selezionato resta al centro, si
  solleva ed è davanti. Alone del materiale e ombra di appoggio. Il ventaglio non deve nascondere
  rail né dettaglio (restano sopra).
- Dettaglio: tipo, nome, saldo, ultimo utilizzo relativo, stato, azioni Modifica/Archivia/Elimina,
  conteggi attivi/archiviati.
- Click su una carta visibile o su una riga del rail seleziona: il ventaglio si riordina attorno
  al selezionato (precedenti a sinistra, successivi a destra), rail e dettaglio si aggiornano. La
  **rotella/trackpad** sulla scena seleziona il conto precedente/successivo, anche più di uno con
  un gesto veloce (passi in base al delta, throttle breve): non aspetta la fine della transizione.
  La tastiera segue gli stessi elementi; il focus resta visibile.

### Web 761–900 px

- Stesso showroom in versione compatta: rail e scena restano affiancati; il dettaglio passa
  **sotto la scena** (larghezza massima 420 px, centrato) con la stessa gerarchia. È
  l'adattamento del breakpoint 900 già esistente, non un nuovo layout.
- Il ventaglio resta dentro la colonna della scena: gli scostamenti laterali sono ridotti per non
  finire sopra il rail o oltre il bordo. Le azioni restano raggiungibili senza scroll orizzontale.

### Web mobile (≤760 px) e Android

- **Mazzo verticale** con snap a una carta; la carta in cima è il conto attivo. Sopra restano
  totale, **barra per conto senza legenda** e **Tutti i conti**; sotto la carta attiva nome, saldo,
  ultimo utilizzo, azioni e puntini. Il FAB «Nuovo conto» è su Android; sul web mobile l'azione
  sta nella testata o nel foglio, senza coprire la carta.
- La carta viene **presa, sollevata, portata di lato e messa sotto**; le carte sotto salgono di un
  livello; nessuna carta attraversa le altre. Il dettaglio cambia quando la carta è uscita dal
  profilo ed è passata sotto.
- Il foglio **Tutti i conti** è sempre disponibile e resta la via accessibile al cambio carta:
  righe con materiale, nome, tipo, ultimo utilizzo, saldo e overflow; footer **Archiviati**.
- Bottom bar e safe area: il contenuto riserva lo spazio della barra; il mazzo non nasconde il
  foglio né i pulsanti. A 390 px nessuno scroll orizzontale.

### Regole comuni

- **Form**: modale web per creazione/modifica; dialog Android; archiviati in modale web e sezione
  del foglio su Android. Focus trap, `Esc`/back, ritorno del focus; conferme distruttive esistenti.
- **Dati**: totale dei soli attivi; `last_used_at` con `Oggi`/`Ieri`/data + ora, «Mai» se assente;
  archiviati fuori dal totale e dal mazzo.
- **Stati**: skeleton della forma della pagina, empty state con CTA, errore inline con «Riprova»,
  busy/errore nelle modali. Niente didascalie.
- **Movimento**: `--motion-scene`, `--motion-detail`, `--motion-aura`; controlli 150–200 ms;
  reduced motion salta allo stato finale.
- **Molti conti**: il ventaglio mostra **tutti** i conti attivi, ordinati; il rail e il foglio
  Tutti i conti restano completi. Il mazzo non introduce un limite ai conti attivi.
- **Skeleton Conti:** riproducono la forma reale: showroom a tre colonne con quattro carte nel
  ventaglio e dettaglio a destra; showroom compatto con dettaglio sotto; mazzo mobile con summary,
  barra segmentata, stack di carte, info/azioni e FAB.
- **Eccezione geometrica (viewport bassi)**: a ≤760 px di larghezza e ≤740 px di altezza
  `accounts.css` riduce spaziature e altezze del mazzo. È un adattamento di **geometria**, non un
  nuovo breakpoint di layout: la regola 760/900 resta invariata.

## Gruppi — «Bacheca» (web e Android beta, 2026-12-04)

- **Dove:** sul web è una voce della topbar (`/groups`); su Android è la voce **Gruppi (beta)**
  nel menu avatar, visibile solo in modalità server. È una sezione separata dal patrimonio
  personale.
- **Pagine:** `/groups` (elenco con inviti e notifiche), `/groups/new`, `/groups/:id` (bacheca),
  `/groups/:id/expenses/new`, `/groups/:id/settlements`, `/groups/:id/cash`,
  `/groups/:id/members`.
- **Struttura:** testata `.page-heading`, card di riepilogo con `.stat-grid`, poi `.two-columns`
  con bacheca/elenchi a sinistra e saldi/cassa/azioni a destra. La scheda del gruppo usa
  `.card.group-cover` con avatar dei membri e badge delle quote in attesa.
- **Sotto-navigazione:** `GroupTabs` con Bacheca, Pareggiamenti, Cassa, Membri; il pulsante
  «Nuova spesa» resta nella testata della bacheca.
- **Quote:** le azioni Accetta/Rifiuta compaiono sulla quota dell'utente; le contestazioni sono
  risolte dagli admin (accetta, riduci, annulla). I saldi considerano solo le quote accettate o
  risolte, quindi la UI spiega che le quote in attesa non sono ancora un debito effettivo.
- **Denaro:** gli importi usano `money`/`signedMoney` e `positive`/`negative`; i conti personali e
  i loro nomi restano privati, i conti di gruppo sono visibili ai membri.
- **Responsive:** sotto 760 px `.two-columns` va a una colonna e `.group-row`/`.group-side`
  impilano le azioni; nessun nuovo breakpoint. La topbar mobile passa a 7 voci nella bottom bar.
- **Stili:** `styles/groups.css`, solo token esistenti (materiali `--mat-*`, superfici, badge,
  motion standard).
- **Android (beta):** schermata unica con tab `FilterChip` **Bacheca / Saldi / Cassa / Membri**;
  card Material 3, avatar a iniziali, dialog per le azioni. La voce nel menu avatar è etichettata
  «Gruppi (beta)»; niente sesta tab nella bottom bar, che resta a cinque voci. La schermata è
  nascosta in archivio locale.
- **Limiti Android beta:** divisione equalitaria (non importo/percentuale), nessun trasferimento
  tra conti di gruppo, archiviazione dei conti senza modifica nome/tipo/colore, nessun cambio del
  conto personale nel gruppo, nessuno storico movimenti della cassa e nessun gruppo in archivio
  locale.

## Adattamenti Android (intenzionali)

- Bottom bar a 5 voci (Dashboard, Movimenti, Salvadanai, Investimenti, Altro); «Altro» apre il resto. Barra «Minimal» (DC-109): ancorata, 60 dp + inset, nessuna linea/indicatore, superficie piena con sfumatura di 16 dp in alto (niente blur); contenuti scrollabili e FAB riservano **72 dp + inset di navigazione di sistema**, così il «+» resta sopra la barra su ogni dispositivo (corretto nella 0.11.1). **0.8.4 (DC-114):** voci **Home, Movimenti, Salvadanai, Investimenti, Automazioni**; «Altro» rimosso e Conti dal portafoglio.
- FAB globale per aggiunta rapida; **top bar con avatar a destra e menu** (testata foto/nome/cognome/email; Profilo, Impostazioni, Import/Export, Cestino, Ricerca, Esci); swipe tra le tab; menu ⋮ per azioni.
- **Conti (DC-128, implementata e pubblicata nella 0.11.0):** il portafoglio in Home apre il **mazzo**; foglio **Tutti i conti** con Archiviati, foglio azioni Modifica/Archivia/Elimina, dialog del conto e FAB. La carta è disegnata su Canvas; il mazzo non attraversa le altre carte, è **circolare** (dopo l'ultima si riparte dalla prima) e rispetta reduced motion. Build/test/lint Android verdi; prova visiva sul device eseguita e approvata.
- Layout adattivo per smartphone/tablet/foldable e orizzontale; Material 3 è il contenitore.
- Dettagli e limiti in `platform-matrix.md`; non replicare pattern desktop sul telefono.

## Regole di modifica

1. Una nuova schermata usa la shell esistente (`Layout`) e le classi di pagina esistenti.
2. Nuovi layout a griglia preferiscono `.grid`, `.two-columns`, `.stack-page`; non introdurre
   griglie monouso se una classe esistente basta.
3. Ogni regola responsive nuova va motivata e verificata a 390 px e 1440 px (vedi
   [`verification.md`](./verification.md)).
4. Il focus da tastiera deve restare visibile e raggiungibile in ogni breakpoint; la bottom bar non
   copre controlli o toast.
5. Nessun contenuto essenziale solo in hover: il touch non ha hover.
