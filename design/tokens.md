# Token — fonte autorevole

## Fonte

| Livello | File | Ruolo |
| --- | --- | --- |
| Web (CSS) | [`apps/frontend/src/styles/tokens.css`](../apps/frontend/src/styles/tokens.css) | **fonte autorevole** di colori, raggi, ombre, movimento, font |
| Web (consumo) | `apps/frontend/src/styles.css` e `apps/frontend/src/styles/*.css` | usano solo `var(--…)`; nessun valore di colore grezzo |
| Android (proiezione) | `apps/android/app/src/main/java/com/loreexe/spendy/ui/theme/Color.kt`, `Theme.kt`, `Type.kt` | proiezione degli stessi token in Compose, con i nomi `Spendy*` |
| Android (movimento) | `apps/android/app/src/main/java/com/loreexe/spendy/ui/theme/Motion.kt` | durate della coreografia in `SpendyMotion` |

Non esiste `design/tokens/` perché lo stack ha già un tema centralizzato valido: creare una seconda
sede di token sarebbe un sistema parallelo. `DESIGN.md` §03 riporta i valori e i contrasti; questo
file descrive dove vivono, come si consumano e come si cambiano.

## Categorie, nomi e ruoli

I valori autorevoli stanno in `tokens.css` e nelle costanti Compose; `DESIGN.md` §03 li riporta
per la normativa. La tabella dei materiali qui sotto è un **mirror di revisione** dei token
appena approvati (DC-128), non una seconda fonte: se un valore cambia, cambia prima nel codice e
poi qui e in `DESIGN.md`.

- **Superfici**: `--bg0`, `--bg1`, `--bg2`, `--line`; sfondo composto `--page-background` (definito
  in `styles.css` a partire da `--glow1`, `--glow2`, `--bg0`).
- **Testo**: `--text`, `--muted`.
- **Accento**: `--accent`, `--accent-ink`, `--accent-hover`, `--accent-soft`.
- **Semantica**: `--danger`, `--danger-soft`, `--warn`, `--warn-soft`, `--info`, `--up`, `--down`.
- **Aloni**: `--glow1`, `--glow2`.
- **Forma**: `--radius` (18 px), `--radius-lg` (20 px), `--radius-pill` (999 px).
- **Ombre e superfici fisse**: `--shadow-soft`, `--overlay`, `--scroll-shadow`, `--accent-glow`,
  `--warn-line`, `--qr-surface`.
- **Movimento**: `--motion-fast` (150 ms), `--motion-base` (200 ms), `--motion-skeleton`
  (1600 ms, shimmer ambientale degli skeleton); eccezione DC-128 `--motion-scene`,
  `--motion-detail`, `--motion-aura` (solo pagina Conti).
- **Materiali decorativi** (DC-128, solo pagina Conti): `--mat-*`, `--wallet-*`, `--chip-*`,
  `--aura-*`; non semantici, identici nei due temi.
- **Tipografia**: famiglie e pesi in `@font-face` (`tokens.css`) e in `Type.kt`; la scala non è
  tokenizzata (vedi sotto).

## Tipografia e spaziature

- **Font**: Inter self-hosted, pesi 400/500/600/700 in `apps/frontend/public/fonts/` (web) e
  `res/font/inter_*.ttf` (Android). Nessun altro font o peso.
- **Scala**: definita in `styles.css` (display, h2, body, label, importo, secondario, didascalia) e
  in `Type.kt` per Compose; i valori normativi sono in `DESIGN.md` §04. Non è un insieme di custom
  property: è una **convenzione osservata**.
- **Cifre tabulari**: `font-variant-numeric: tabular-nums` globale su `body` (styles.css) + utility
  `.tnum` per gli importi in tabelle e liste.
- **Spaziatura**: ritmo base 4 px (8/12/16/24/32) documentato in `DESIGN.md` §03, applicato con
  valori `rem` letterali nei CSS. Non esistono token di spaziatura: introdurli è una proposta
  aperta in [`decisions.md`](./decisions.md), non una regola approvata.

## Valori che vivono fuori dal CSS (allineamento obbligatorio)

Alcuni valori servono prima del CSS o dentro JavaScript; sono **mirror documentati** dei token:

| Dove | Cosa | Perché |
| --- | --- | --- |
| `apps/frontend/index.html` | `theme-color`, script pre-paint con i due `bg0` | il tema va risolto prima del primo frame, senza flash |
| `apps/frontend/src/theme.ts` | `THEME_COLOR`, `QR_SURFACE`, `QR_INK` | `meta theme-color` e QR SVG generato in JS |
| `apps/frontend/public/manifest.webmanifest` | `background_color`, `theme_color` | installazione PWA |

Questi valori **devono restare identici** ai token; `design/checks/check_design.py` li verifica e
fallisce se compaiono colori che non esistono in `tokens.css`. Non aggiungerne altri senza
aggiornare il controllo.

## Valori numerici intenzionali (eccezioni motivate)

Non sono violazioni: geometria specifica che non ha senso tokenizzare.

- `.app-main` max 1080 px (larghezza di lettura), `.card.narrow` max 420 px (accesso/setup).
- Altezze e spaziature dei grafici in `components/Charts.tsx` (geometria SVG) e nelle regole
  `.chart-*`.
- QR 190 px, avatar 44/96 px, logo e icone: taglie del componente.
- `--page-background` usa due radial-gradient con dimensioni in px: geometria dell'alone.

## Materiali decorativi, inchiostro e motion «Mazzo vivo» (DC-128, approvati il 2026-12-02)

Approvati con la preview della pagina Conti. Sono **decorativi, non semantici**: non indicano
entrate, uscite, stati o priorità. Web e Android usano gli stessi valori; gli oggetti restano
scuri anche nel tema chiaro.

### Materiali

| Gruppo | Token | Valori | Ruolo |
| --- | --- | --- | --- |
| Carta verde | `--mat-green-1/2/3` | `#0a2a20` · `#116b50` · `#1db48b` | base scura · corpo · luce/bordo |
| Carta blu | `--mat-blue-1/2/3` | `#0b1721` · `#1e3d55` · `#5eb1ef` | base scura · corpo · luce/bordo |
| Argilla (contanti) | `--mat-clay-1/2/3` | `#28130e` · `#5a2b1d` · `#d08555` | tinta del gruppo contanti |
| Carta prugna | `--mat-plum-1/2/3` | `#241020` · `#4d2344` · `#c77bab` | base scura · corpo · luce/bordo |
| Portafoglio cognac | `--wallet-cognac-1/2/3` | `#4a2e1b` · `#2b190f` · `#160b06` | pelle chiara → scura |
| Portafoglio foresta | `--wallet-forest-1/2/3` | `#1f3e2e` · `#10261a` · `#08140d` | pelle chiara → scura |
| Chip oro | `--chip-1/2/3` | `#f3db9d` · `#bd9147` · `#7b571f` | luce · corpo · ombra |
| Aloni | `--aura-green/blue/clay/plum` | `#1db48b` · `#5eb1ef` · `#c58a4a` · `#c77bab` | tinta dell'alone dietro il mazzo |
| Inchiostro oggetti | `--object-ink` | `#f7fbf8` | testo su carte e oggetti scuri |
| Inchiostro caldo | `--object-ink-warm` | `#f8ecdc` | testo sul portafoglio in pelle |

- **Dove vivono**: nel blocco condiviso `:root, [data-theme="dark"]` di `tokens.css`, così valgono
  anche nel tema chiaro senza essere duplicati; `Color.kt` li proietta in `SpendyMat*`,
  `SpendyWallet*`, `SpendyChip*`, `SpendyAura*`, `SpendyObjectInk*`. Il blocco chiaro non li
  ridefinisce.
- **Aloni**: sono tinte autonome, non copie del terzo tono. `--aura-clay` è più caldo di
  `--mat-clay-3`; gli altri tre coincidono. Opacità e blur sono geometria del componente.
- **Inchiostro degli oggetti**: `--object-ink` `#f7fbf8` per carte e superfici,
  `--object-ink-warm` `#f8ecdc` per il portafoglio in pelle. Sono fissi nei due temi. A piena
  opacità, come riferimento, il contrasto è 6,20:1 (`--object-ink` su `--mat-green-2`) e
  10,09–16,62:1 per il caldo sul portafoglio. Il **testo informativo piccolo** (tipo conto) usa
  **alpha 0,90**: minimo effettivo **5,38:1** su `--mat-green-2` e ≥ **8,52:1** per il caldo sul
  portafoglio. Il **brand/watermark SPENDY** resta a **0,55** ed è **decorativo, non soggetto ad
  AA**. `--mat-*-3`, `--chip-*` e `--aura-*` **non sono fondi di testo**.
- **Nessun colore grezzo**: il testo degli oggetti usa i due token; riflessi e velature usano
  comunque valori derivati/token, non nuovi colori semantici.
- **Uso**: solo pagina Conti (portafogli, carte, chip, aloni). Non si usano per importi, stati,
  grafici o altre pagine; l'assegnazione del materiale è visiva e deterministica e il suo
  allineamento tra web e Android è tracciato in [`platform-matrix.md`](./platform-matrix.md).
  **Foresta è un token riservato**: il conto contanti singolo usa cognac su entrambi i client.

### Motion

| Token web | Costante Android | Valore | Uso |
| --- | --- | --- | --- |
| `--motion-fast` | durate standard | 150 ms | hover, focus, micro-stati |
| `--motion-base` | durate standard | 200 ms | modali, fogli, pannelli |
| `--motion-skeleton` | durate standard | **1600 ms** | shimmer ambientale degli skeleton |
| `--motion-scene` | `SpendyMotion.SceneMs` | **560 ms** | mazzo, selezione carta, ventaglio |
| `--motion-detail` | `SpendyMotion.DetailMs` | **320 ms** | cambio del dettaglio |
| `--motion-aura` | `SpendyMotion.AuraMs` | **520 ms** | cambio di colore dell'alone |

- **Eccezione approvata** alla regola 150–200 ms: vale solo per mazzo, dettaglio e alone della
  pagina Conti. Controlli, hover, fogli, pulsanti e ogni altra pagina restano 150–200 ms.
- Con `prefers-reduced-motion` o animazioni di sistema disattivate la coreografia e lo scroll
  morbido si annullano: il mazzo salta allo stato finale, il dettaglio si aggiorna subito e la
  lista resta accessibile.
- Web: usare `var(--motion-scene)` ecc.; Android: `SpendyMotion`. Il controllo statico rifiuta
  durate in ms scritte a mano nei CSS.
- La preview usa un micro-fade del pannello di 160/180 ms: rientra nei controlli 150–200 ms. Il
  cambio del **contenuto** del dettaglio usa `--motion-detail` 320 ms; non sono la stessa
  transizione.

### Verifiche collegate

`python3 design/checks/check_design.py` verifica che i **30** token condivisi esistano, non siano
ridefiniti nel tema chiaro, che materiali e inchiostro coincidano con `Color.kt` e che le durate
coincidano con `Motion.kt`. `python3 docs/design/build/check_contrast.py` verifica `--object-ink`
e `--object-ink-warm` sulle rispettive basi **al 90%**, il brand al 55% è escluso perché decorativo.
Nessuno dei due controlla la composizione visiva o la posizione del testo: la regola «niente testo
su `--mat-*-3`, `--chip-*`, `--aura-*`» resta una verifica manuale.

## Regole per modificare un token

1. Modifica `tokens.css` (tema scuro e chiaro); materiali e inchiostro DC-128 stanno nel blocco
   condiviso `:root` e non vanno duplicati nel blocco chiaro.
2. Aggiorna la proiezione Android **nello stesso commit** (`Color.kt`; per il motion `Motion.kt`);
   se la divergenza è intenzionale, documentala in [`platform-matrix.md`](./platform-matrix.md) e
   in [`decisions.md`](./decisions.md) (serve approvazione).
3. Esegui `python3 docs/design/build/check_contrast.py` e `python3 design/checks/check_design.py`.
   Per i materiali DC-128 il primo verifica l'inchiostro sulle basi; il secondo presenza, parità e
   durate. Se aggiungi token, aggiorna le liste del controllo senza allentarlo.
4. Aggiorna `DESIGN.md` §03 (tabella e contrasti) e, se cambia l'identità, proponi la decisione
   all'utente prima di procedere.
5. Rigenera la tavola in `docs/design/` quando il valore è mostrato nella tavola (`build_html.py` +
   cattura, vedi `docs/design/README.md`).
6. Aggiorna `components.md`/`layout-rules.md` solo se cambia l'uso, non per ogni ritocco.

## Token consolidati in questa modifica (2026-11-10)

Nessun cambio di identità: sono valori già presenti nel codice, spostati in token per avere una
fonte unica e un controllo automatico.

| Token | Sostituisce | Nota |
| --- | --- | --- |
| `--radius-pill` | `border-radius: 999px` (17 occorrenze) | pillole, badge, switch, avatar |
| `--qr-surface` | `background: #ffffff` del QR | resta chiaro in entrambi i temi: il QR deve essere scansionabile |
| `--overlay` | `rgb(0 0 0 / 0.55)` del backdrop modale | superficie fissa |
| `--scroll-shadow` | `rgba(16, 24, 20, 0.25)` | ombra di scroll |
| `--accent-glow` | `rgb(29 180 139 / 0.4)` | alone del logo nell'hero |
| `--warn-line` | `rgba(138, 90, 18, 0.2)` | bordo del riquadro «in attesa» |

Sono elencati come **esistenti consolidati**, non come decisioni nuove: i valori visivi non
cambiano.
