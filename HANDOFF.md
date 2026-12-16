# AGGIORNAMENTO (15/12 sera): fatto e rilasciato in questa sessione
- Navigatore: `RoutePlanner.route()` per il giocatore (area di ricerca allargata se il percorso è lungo o manca: la
  curva del Canal Grande usciva dal riquadro; estremi sempre nella stessa acqua; rii meno penalizzati). Test in `LogicTests`.
- Ormeggio: gli 84 imbarcaderi di `taxi_points.txt` avevano normale (0,0) → `CallPoint.onStops` li mette sul bordo lato
  acqua del pontone; `hullClear` sposta la posa finché lo scafo è in acqua libera; beacon a 10 m dal bordo, anello 8 m.
- Camera: ruota per angolo attorno alla barca (`camSYaw`), più lontana/alta col taxi.
- Passeggeri: salgono dalle porte di poppa abbassandosi (`Wp.crouch`, `Member.crouch/sitT`), passo che scende, braccia/testa.
- UI: design system blu notte (`Ink.panel/banner/chip/ringBadge/coinPill/milestones`, `Gui.topBar/donePill/navItem`),
  Pausa/Impostazioni/Online/Crediti/Personaggio/Mappa rifatte; Lavori = carte a tutta larghezza + pagina migliorie.
- Migliorie: `Jobs.TAXI` a scaletta (6 motori, 6 comfort, 6 scafo) con foto Blender (`tools/blender/upgrades`,
  workflow "Blender upgrades" → log base64 → `assets/upgrades/`). Effetti visibili: `MooredBoats.playerPaint` (6 slot sul
  proprio scafo), parabordi, sedili bianchi, vetri a specchio. Mai visto su un telefono.

# PASSAGGIO DI CONSEGNE: redesign completo della UI + taxi (aggiornato il 15 dicembre 2026, sera)

> **Scusa, nella prima versione di questo file avevo capito male.** Il proprietario NON vuole solo qualche ritocco al
> taxi: vuole il **redesign completo di tutta la UI del gioco**, in ogni schermata, più la correzione di tutti i
> problemi del taxi elencati sotto. Quello che era già in gioco (build 190) è solo una piccola parte. Leggi questo file
> per intero, poi lavora fino al rilascio. Il proprietario ha parlato con rabbia perché ha dovuto ripetere le cose:
> non farglielo ripetere. Se qualcosa non è chiaro, decidi tu con buon senso, non chiedere.

---

## 0. Regole del proprietario (valgono sempre, sono obbligatorie)

1. **Non chiedere mai l'approvazione per il rilascio e non fermarti a metà.** Lavora fino a quando la build è pubblicata e
   l'updater nel gioco la propone. Non scrivere "ho fatto questa parte, aspetto" né "ho finito, aspetto l'ok per rilasciare".
   Eccezione di questo passaggio: questa PR (#19) NON era ancora da rilasciare quando l'account precedente ha finito l'uso.
   **Tu invece, finito il lavoro, la rilasci** (vedi sezione 9).
2. **Pensa al livello del proprietario, non eseguire alla lettera.** Se vedi un problema collegato a quello che ti ha chiesto
   (per esempio un pannello che copre lo schermo, un testo che si sovrappone, un tasto troppo grande), lo riconosci tu e lo
   sistemi, anche con scelte drastiche: togliere un elemento, spostarlo, ridisegnare l'intera schermata. **Ha dato il permesso
   esplicito.** Esempio dato da lui: il riquadro del taxi occupava lo schermo, quindi l'ora si può togliere e il meteo diventa un
   piccolo indicatore da un'altra parte. Vuole che arrivi a queste decisioni da solo, per risparmiare tempo.
3. **Il risultato deve essere accattivante e bello da vedere**, "polished", curato: icone, animazioni, cose che cambiano,
   cose che ti tengono incollato allo schermo. Non una UI "fatta tanto per farla".
4. **Icone dettagliate: non disegnarle a mano in codice.** Il proprietario dice che quelle fatte da Claude "fanno schifo". Per
   l'emoji del messaggio e simili usa l'emoji di sistema Android (Noto Color Emoji, disegnata con `Paint`/`StaticLayout`) oppure
   un set open source con licenza libera (es. Material Symbols, Phosphor, Tabler), convertito in `Path` o in asset vettoriale
   dentro l'app. Per forme semplici (monete, badge tondi) il disegno in codice va bene, ma curato (gradiente, bordo, luce).
5. Lingua dell'interfaccia: italiano. Il proprietario scrive in italiano; la sua dettatura vocale a volte trasforma "yo" in "io".
6. Sii onesto sul fatto che non puoi vedere il gioco su un telefono: la CI compila ma non mostra la grafica. Il proprietario
   controlla con gli screenshot dal telefono (alcuni sono in `docs/handoff/`). Non dire che una cosa "è a posto" se non l'hai
   verificata nel codice o in un test.

---

## 1. Come compilare, testare e rilasciare

- **Nessun Android SDK in locale.** L'unico compilatore Android è la CI GitHub: workflow **"Build APK"** (job: tests, build,
  selftest, publish). Compilazione + test ≈ 2–3 minuti; il selftest nell'emulatore ≈ 25–30 minuti (si può saltare, vedi sotto).
- Errori di compilazione: `gh run list --branch <branch> --workflow "Build APK" --limit 1 --json databaseId`, poi
  `gh run view <id> --log-failed | grep "e: "` (togli il prefisso del percorso con `sed 's#.*/venice/##'`).
- **GraphQL è bloccato**: `gh pr view`, `gh release list` falliscono. Usa la REST: `gh api repos/blazebaal104/venice-game/...`.
  Download di artefatti bloccato: usa i log.
- Aprire una PR: `gh api repos/blazebaal104/venice-game/pulls -f title=... -f head=<branch> -f base=main -f body=...`.
- **Rilascio** (vedi sezione 9 per la sequenza completa): squash merge con messaggio che contiene `Novità: ...`; poi
  `gh workflow run "Build APK" --ref main -f skip_selftest=true`; poi annulla il run "Build APK" duplicato partito dal push.
  La release "latest" diventa "GTACTV – build N" e contiene `Venezia.apk`.
- **L'updater in gioco** (`Updater.kt`) controlla **solo all'avvio dell'app**: legge `releases/latest`, estrae il numero da
  "build N" e lo confronta con il `versionCode` installato (= numero di run della CI). Il testo dopo "Novità:" nel corpo della
  release viene mostrato nel popup. Quindi per vedere l'aggiornamento il proprietario deve chiudere del tutto l'app e riaprirla.
- `core/` è **Kotlin puro** (niente `import android.*`), compilato anche dalla JVM (`baker`) e dal modulo `editor`. Il modulo
  `editor` compila core+render+live ed esclude alcuni file (`editor/build.gradle.kts`, `kotlin.exclude`): se aggiungi file di
  render che usano personaggi o `Jobs`, aggiungili all'esclusione, altrimenti la CI dell'editor fallisce.
- UI: viste a canvas custom `HudView` (HUD di gioco) e `ScreenView` (tutte le pagine/menu), con `Gui` (pulsanti, tile, scroll) e
  `Ink`/`Theme` (pannelli di vetro, testi, icone). Layout in **dp** (`dp`/`s`). `Controls.screen` è l'enum
  `Screen {MENU, NONE, PAUSE, SETTINGS, MAP, CREDITS, ONLINE, CHARACTER, JOBS}`.

---

## 2. Stato del lavoro: tre categorie

### 2.1 GIÀ IN GIOCO (build 190, pubblicata alle 19:17 ora italiana)
Solo questa parte è già rilasciata, e **non è mai stata vista su un dispositivo**:
- `ui/Theme.kt`: `Ink.glass()` ora con gradiente verticale, bordo più chiaro e linea di luce in alto; nuove `Ink.coin(cx,cy,r)`
  (moneta dorata con "€"), `Ink.badge(cx,cy,r,color,icon)` (badge tondo colorato con icona); nuove icone `sound, cloud, box,
  engine, seat, shield`.
- `ui/Gui.kt`: `consumeScrollIn(area)` (lo scroll lavora solo se il dito è partito dentro l'area), `button()` ridisegnato,
  `navItem(r,label,icon,color,selected)` per le liste di categorie.
- `ui/ScreenView.kt`: pagina **Impostazioni** con categorie a icone colorate e scroll corretto (il bug "scorro a sinistra e si muove
  anche la destra" dovrebbe essere risolto, **da verificare**); pagina **Lavori** riscritta (`drawJobs`): anteprima 3D del taxi con il
  pilota (il personaggio del giocatore) al posto di guida, tre numeri, tasto INIZIA/FINISCI TURNO, tre carte di miglioria con badge,
  segmenti di livello e prezzo con moneta; `fitLabel()` per testi che non escono dai bordi.
- 3D della pagina Lavori: `Controls.menuTaxi`, `GameRenderer.drawTaxiPreview`, `Driver.taxi` (sedile/volante/piedi del taxi),
  `TaxiRig.wheel()/wheelModel()` e il sedile di guida; la pagina JOBS ora passa dal ramo "menu" di `GameRenderer.frameBody`.
- `ui/HudView.kt`: pillola luogo+meteo sottile **senza l'ora**; chip taxi compatto e animato sotto la pillola.
- Durante il turno il pilota è ora disegnato anche in modalità taxi.

### 2.2 NELLA PULL REQUEST #19 (questo branch, `wip/taxi-ui-handoff`, compilato ma NON rilasciato)
1. Le battute dei passeggeri non stanno più nel riquadro in mezzo allo schermo: sono **pop-up bianchi** come "SCIA CALMA"/"URTO",
   con l'emoji 💬 del sistema davanti (`GameRenderer`: `Ev.Say` → `Events.post(..., life = 3600)`; `Events.E` ha il campo `life`).
   **Da rifinire**: il proprietario le vuole "in bianco, con un simbolino di messaggio accanto (non attorno), dettagliato,
   non fatto a mano"; ora è solo il carattere emoji nel testo. Verifica come appare sul font Typeface usato da `Theme.black`
   (potrebbe non avere il glifo: in tal caso disegna l'emoji a parte con un `Paint` senza typeface custom).
2. **ORMEGGIA** ridotto a pillola 96×36 dp (≈ 2× l'area del tasto pausa che è un cerchio da 44 dp).
3. Area del beacon e portata di ORMEGGIA **dimezzate**: `Beacon.RADIUS` e `TaxiShift.REACH` da 26 a 13 m.
4. I passeggeri si lamentano **solo per un urto serio** (`impact > 4`, prima 1.2) e le "mezze stelle" tolte scalano di conseguenza.
5. **Teletrasporto bloccato** durante il turno taxi (menu pausa: compare un pop-up "NIENTE TELETRASPORTO IN TURNO").

### 2.3 DA FARE DA ZERO (nessun codice scritto)
Tutto il resto delle sezioni 3, 4 e 5. In particolare: restyle di pausa, online, mappa, personaggio e menu principale; rifacimento
dell'HUD di gioco; navigatore; camera; ormeggio dentro il pontile; animazioni dei passeggeri.

---

## 3. IL REDESIGN COMPLETO DELLA UI (la richiesta principale)

### 3.1 Il problema, con le parole del proprietario
Il proprietario ha mandato screenshot di un altro gioco di barche per mostrare lo stile che vuole (le schermate "Missioni" e
"Negozio") e uno screenshot della UI attuale della pagina Lavori. Ha detto, in sostanza:
- La UI attuale è "tutta schiacciata, non si capisce niente ed è orribile". Troppe informazioni, troppo piccole, sovrapposte.
- Deve essere **più semplice da interagire**, **più accattivante**, **più curata**. "Dobbiamo farti divertire": la UI deve far venire
  voglia di restare nello schermo (icone, animazioni, elementi che cambiano, ricompense visibili).
- Vuole **uno stile come quello della foto di riferimento** (vedi 3.2) **per tutti i menu**, non solo i Lavori: "pausa, impostazioni, ecc.".
- I pulsanti, i pannelli, i soldi, i modelli devono essere "più polished", fatti con cura. I soldi con un'icona (monete/gemme).
- "Dobbiamo cambiare un po' tutto." Ha dato **libertà di fare scelte drastiche** (sezione 0, regola 2).

> Gli screenshot di riferimento del gioco concorrente (Missioni/Negozio) **non sono nel repository**: erano allegati a un messaggio. Il
> proprietario può incollarli nella chat. Descrizione: schermata a due colonne; **a sinistra** una lista verticale di categorie, ogni riga
> con un'**icona tonda colorata** (un colore per categoria) e il nome; la riga selezionata è evidenziata (bordo/riempimento diverso);
> **a destra** una grande **carta-banner colorata** in alto (titolo, immagine/illustrazione, **chip** con le statistiche principali), sotto
> **righe con barre di avanzamento** e pulsanti di acquisto; in alto a destra una **pillola con moneta d'oro e saldo**; un pulsante
> **"Fine"** per uscire. Colori vivi, angoli molto arrotondati, ombre morbide, gerarchia chiara (un solo elemento dominante per volta).

### 3.2 Linguaggio visivo da applicare ovunque (design system)
Crea/estendi un piccolo design system in `ui/Theme.kt` e `ui/Gui.kt` e usalo in **tutte** le schermate:
- **Pannelli**: `Ink.glass()` con gradiente (già fatto). Raggio 18–22 dp per i pannelli grandi, 14–18 per i piccoli. Padding minimo 14 dp.
- **Categorie** (colonna sinistra): `Gui.navItem` con badge tondo colorato + icona + etichetta; riga selezionata evidenziata. Ogni
  categoria ha un colore proprio **sempre lo stesso** in tutta l'app (es. Camera = azzurro, Barca = arancio, Audio = viola, Mappa = verde...).
- **Banner di intestazione** del pannello destro: grande carta colorata in gradiente col titolo della sezione e 2–3 **chip** di stato.
- **Valuta**: sempre con la moneta (`Ink.coin`): saldo in alto a destra nei menu, prezzi con moneta nei tasti. Se vuoi una seconda
  valuta (gemme) per le ricompense future, disegna un'icona di gemma coerente (`Ink.gem`), ma solo se serve davvero.
- **Pulsanti**: primario = giallo con gradiente, ombra e luce; secondario = vetro. Stati: normale, premuto (scala 0.96), disabilitato
  (spento). Testi sempre **dentro** il pulsante (usa `fitLabel` o riduci la dimensione, mai testo che esce o si sovrappone).
- **Barre e segmenti** di avanzamento con angoli arrotondati; animazione di riempimento quando cambia il valore (ease-out, 250–400 ms).
- **Animazioni** obbligatorie e leggere: pop-in dei pannelli (scala 0.96→1 + alpha, 180 ms), pulsazione del badge "attivo", sheen che
  scorre sui tasti primari, contatore dei soldi che scorre verso il nuovo valore, scintilla/ricompensa quando compri una miglioria.
  Restano fluide a 60 fps: niente allocazioni per frame nel `onDraw` (riusa `Paint`, `RectF`, `Path`).
- **Regola anti-sovrapposizione**: nessun testo può uscire dal suo contenitore. Ogni etichetta variabile passa da un helper che
  riduce la dimensione fino a un minimo e poi tronca con "…" (`ScreenView.fitLabel`). Controlla tutte le schermate con testi lunghi.
- **Scroll**: sempre solo nell'area su cui è partito il dito (`Gui.consumeScrollIn`): colonna categorie **non scrolla** il contenuto
  a destra. Applicalo a tutte le liste (pausa, online, personaggio, mappa se ha liste).
- **Icone**: set coerente per spessore e stile; per quelle complesse usa asset/emoji non disegnati a mano (regola 4).
- **Accessibilità tattile**: aree toccabili ≥ 44 dp.

### 3.3 Schermata per schermata (cosa fare, decidi i dettagli)
**A. Pagina Lavori (`drawJobs`)** — già riscritta (2.1) ma da rifinire guardando gli screenshot del proprietario:
 - Il modello 3D del taxi deve essere **esattamente il taxi del giocatore** (verniciatura scura, striscia gialla, allestimento
   attuale, volante) con **il personaggio del giocatore al posto di guida e non in un altro posto**. Verifica nel codice che il pilota
   sia seduto al timone (costanti `Driver.TAXI_SEAT`, `TAXI_WHEEL`) e che non compenetri sedile e tetto.
 - Carte di miglioria: badge colorato, nome, una riga di descrizione, "ora → prossimo", segmenti, prezzo con moneta.
 - Eventuale banner in alto con chip (velocità, paga, voto) come nel riferimento; meglio più aria che più informazioni.
**B. Menu pausa (`drawPause`)**: stessa struttura a due colonne: azioni a sinistra con badge colorati (Riprendi, Mappa, Impostazioni,
   Riporta in acqua, Teletrasporto, Online, Crediti, Esci), a destra la scheda del viaggio con banner e chip (distanza, tempo, velocità
   max). Il teletrasporto è disabilitato durante il turno taxi.
**C. Impostazioni**: già con `navItem`; aggiungi il banner in alto del pannello destro con titolo della categoria, e righe con tipi
   di controllo coerenti (interruttore, selettore segmentato, slider) tutti dello stesso stile.
**D. Mappa (`Screen.MAP`)**: nello screenshot 2 i pannelli in alto ("MAPPA DI VENEZIA", "54 VAPORETTI") e in basso ("DESTINAZIONE ...
   RIMUOVI") si sovrappongono al testo, il testo della destinazione passa sotto il tasto RIMUOVI e i nomi dei sestieri sono coperti.
   Ridisegna: barra in alto compatta (indietro + titolo + chip vaporetti), pannello destinazione in basso con testo fittato e tasto
   RIMUOVI a destra senza sovrapposizione, controlli zoom/centra con lo stesso stile dei tasti.
**E. Online**: stessa struttura (stanze a sinistra, dettaglio a destra), chip con numero giocatori e stato.
**F. Personaggio (`CHARACTER`)**: categorie a sinistra con badge (Corpo, Capelli, Vestiti...), anteprima 3D, stile coerente.
**G. Menu principale (`MENU`)**: finestra 3D della barca già presente; pulsanti nuovi (Gioca grande e giallo, altri in vetro), saldo
   e livello in alto, eventuale carta "Lavori".
**H. Crediti, dialoghi, popup di aggiornamento**: stessi pannelli.
**I. HUD di gioco (`HudView`)** — vedi 3.4, è la parte che il proprietario ha criticato di più.

### 3.4 L'HUD di gioco: ridisegnalo con coraggio
Screenshot 1–8 in `docs/handoff/` mostrano l'HUD attuale (screenshot 1,3,4,5,6,7,8) e la mappa (2). Problemi concreti:
- Il pannello "TAXI – IN ARRIVO DAL CLIENTE" **copriva il centro dello schermo** e la freccia del navigatore. (Già ridotto a un chip
  compatto, ma ricontrolla che non si sovrapponga a nulla.)
- **Nessun pannello grande in mezzo allo schermo, mai.** Tutto ciò che è un messaggio temporaneo (urto, scia, battuta di un cliente,
  "corsa completata", "ormeggio") deve usare **lo stesso meccanismo dei pop-up** di `ui/Events.kt`: testo che sale dal basso verso
  l'alto, resta ~2–3 s e sparisce; **in bianco** per i dialoghi, con colori semantici per gli eventi di barca (giallo buono, azzurro
  acqua, arancio avviso, rosso male).
- L'**ora** si può togliere (già tolta); il **meteo** è un piccolo indicatore nella pillola luogo (già fatto).
- Il riquadro "CORSA COMPLETATA" (stelle, tariffa, mancia, metodo di pagamento) ora è ancora un riquadro grande: ridisegnalo come
  **carta piccola animata** in un angolo (stelle che si accendono una per una, monete che volano verso il saldo) oppure come serie di
  pop-up. Deve essere gratificante ma non coprire lo schermo.
- **Elementi da valutare di tagliare o fondere** (hai il permesso): la riga "FPS · % · chunk" (solo se `Settings.showFps`), la
  scritta DISTANZA (potrebbe diventare una chip), la scritta "MANETTA", il riquadro danni. Tieni solo ciò che serve a guidare.
- **Tasto ORMEGGIA**: pillola ≈ 2× l'area del tasto pausa (già fatto, 96×36 dp), in basso al centro, con animazione di pulsazione.
- **Beacon**: l'effetto visivo è piaciuto ("molto figa l'animazione") ma era gigantesco: ora ridotto a 13 m di raggio; **deve stare
  fuori dall'imbarcadero**, non dentro (vedi 4.2).
- **Pop-up di dialogo**: bianco, con un simbolo di messaggio **accanto** al testo (non un fumetto attorno). L'emoji di sistema 💬
  è un primo passo; il proprietario preferirebbe un'icona più dettagliata ma **non disegnata a mano**: usa un asset vettoriale open
  source di una nuvoletta di chat (SVG → `Path`) o l'emoji Noto Color disegnata col suo font.
- Mantieni: tachimetro, minimappa, joystick/timone, manetta, trim, pulsanti in alto a destra (Lavori, Foto, Pausa).

---

## 4. TAXI: LAMENTELE DA CORREGGERE (tutte espresse dal proprietario guardando gli screenshot)

### 4.1 Navigatore storto (`core/Navigator.kt`)
Screenshot 2: la barca è a San Zaccaria, la destinazione (cliente San Zaccaria – Danieli) è praticamente dietro di lui, ma il
percorso giallo fa un **giro stupidamente largo** attraverso mezza Venezia invece di far girare la barca e passare "dietro di me".
Indagare: costo troppo alto dell'inversione di marcia; il percorso parte nella direzione della prua; grafo dei canali non collegato
lungo la Riva/il Bacino; il nodo di partenza viene scelto "davanti" invece del più vicino. Verifica con la JVM (sezione 8) usando i
dati reali; correggi il grafo o i costi; aggiungi un test (partenza vicino alla destinazione → percorso breve).

### 4.2 Ormeggio dentro l'imbarcadero (`TaxiShift`, `render/Beacon.kt`, `render/GameRenderer.kt`)
- Premendo ORMEGGIA la barca viene portata **dentro il pontile**: la camera finisce dentro la struttura, gli NPC non si vedono ("la
  camera esplode"). Deve **attraccare normalmente, fuori dal bordo**: la posa automatica (fase MOOR_IN) va calcolata a distanza
  dal bordo usando la normale del punto (`CallPoint.nx/ny`), la mezza larghezza `HALF_BEAM = 1.28` più un margine, e per i punti
  di tipo imbarcadero ACTV anche la **profondità del pontone**. Assicurati che non entri nemmeno nel marciapiede.
- Il **beacon** va sul punto esterno (`CallPoint.cx/cy` = punto + n×8): per gli imbarcaderi 8 m non bastano (screenshot 7: il beacon
  taglia il pontile). Calcolalo fuori dal bordo del pontile o usa i bounding box dei pontoni (`Places`).
- Anche da lontano (10 m) premendo ORMEGGIA la barca **scivola per troppo tempo**: con la portata a 13 m migliora, ma accorcia anche la
  durata della manovra automatica (`auto` pose) e falla più naturale (rallenta, si allinea, tocca).

### 4.3 Camera
- In terza persona dietro il taxi è **troppo vicina**: il taxi è più grande del runabout (≈10,2 m), quindi distanza e altezza vanno scalate
  in modalità taxi.
- **Bug vecchio**: quando si ruota la camera (specie guardando sopra o davanti) "impazzisce completamente". Probabile gimbal/pitch oltre
  ±90° o salto di yaw a 2π: limita il pitch (es. ±85°) e interpola l'angolo con wrap `((d+π) mod 2π) − π`. Controlla anche la camera
  in prima persona e la collisione con la struttura dei pontili (non attraversare muri).

### 4.4 Animazioni dei passeggeri (`render/Passengers.kt`, `core/TaxiShift.kt` fase BOARD, `Poser` in `Driver.kt`)
- Ora i passeggeri **entrano dalla parte sbagliata**: da dietro/dall'alto, **attraverso il tetto**, uno alla volta, e "fluttuano"
  (solo le gambe si muovono, niente testa né braccia).
- Devono salire **dalla porta del posto di guida** (`DOOR_X`), **accucciarsi lentamente** e entrare nel vano passeggeri, con movimento
  naturale: oscillazione di spalle/braccia nel cammino, testa che segue, **abbassamento graduale della pelvi con easing**, passo
  sull'imbarco, sedersi con un piccolo rimbalzo. Percorso **sotto** il tetto, mai attraverso. In discesa il contrario.
- Solo **chi sta sul taxi** deve essere visibile dentro; verifica che i passeggeri seduti non compenetrino i sedili.

### 4.5 Reazioni dei clienti
Si lamentano ora solo per urti forti (soglia `impact > 4`, già in PR). Rivedi i valori contro il modello danni (`Boat.kt`, soglia 1.8 per
un "hit"): gli urti gravi nel modello danni sono quelli che il giocatore vede con i danni accesi. Se i danni sono disattivati le
penalità per gli urti dovrebbero comunque essere minime. Resta da decidere con buon senso.

### 4.6 Teletrasporto
Disattivato durante il turno taxi (già in PR). Controlla anche "Riporta in acqua": deve funzionare ma non teletrasportare lontano.

---

## 5. ORDINE CONSIGLIATO DI LAVORO
1. Apri la PR #19, controlla che compili; non perdere quello che c'è.
2. Navigatore (4.1): è un bug di gameplay, piccolo e verificabile in JVM.
3. Ormeggio e beacon (4.2) + camera (4.3): rendono il taxi giocabile.
4. Animazioni passeggeri (4.4).
5. Redesign HUD (3.4) e pop-up dei dialoghi/risultati (3.4).
6. Redesign dei menu (3.3 A–H), uno per volta, riusando `navItem`, `fitLabel`, `coin`, `badge`.
7. Pass finale: cerca sovrapposizioni, testi che escono dai contenitori, scroll, performance (niente allocazioni per frame).
8. Rilascio (sezione 9).

Suggerimento: dividi in più commit piccoli sullo stesso branch e controlla la CI a ogni passo. Se un pezzo è grosso (es. camera),
fai una prova di compilazione prima di proseguire.

---

## 6. Mappa del codice taxi e UI
- Logica pura: `core/TaxiShift.kt` (fasi OFF, TO_PICKUP, MOOR_IN, BOARD, RIDE, MOOR_OUT, ALIGHT, RESULT; pose `auto`; corda
  `ropeOn/ropeX/...`; costanti `REACH`, `SEATS`, `SEAT_Z=0.71`, `STERN_X=-4.2`, `DOOR_X=-3.3`, `HALF_BEAM=1.28`),
  `core/TaxiTalk.kt` (10 archetipi di clienti con battute), `core/Navigator.kt`.
- Punti di chiamata: `app/src/main/assets/taxi_points.txt` (500 punti), generatore `tools/taxi/GenPoints.kt`.
- Render: `render/Beacon.kt` (colonna, disco, anelli, toro), `render/Props.kt` (`TaxiRig`, `Boxes`), `render/Passengers.kt`,
  `render/Driver.kt` (pilota, `Poser`), `render/MooredBoats.kt` (`drawPlayer`, `playerModel`, `mineVariant`), `render/GameRenderer.kt`
  (`taxiTick`, `drawTaxiMine`, `drawTaxiBeacon`, `drawRope`, `drawTaxiPreview`, `drawMenu`).
- HUD/menu: `ui/HudView.kt` (`drawTaxiHud`, `drawEvents`, `drawTopCentre`, `moorRect`), `ui/ScreenView.kt` (`drawJobs`, `drawSettings`,
  `fitLabel`), `ui/Theme.kt` (`Ink`), `ui/Gui.kt` (`button`, `navItem`, `consumeScrollIn`), `ui/Events.kt` (pop-up con `life`).
- Soldi e migliorie: `jobs/Jobs.kt` (saldo in centesimi, `TAXI` con prezzo base 120/150/100, crescita ×1.25, livello max 12).

## 7. Cosa sapere sul gioco
GTACTV (ex "Venezia"): gioco di barche su Venezia in Kotlin per Android, OpenGL ES 3.0, senza motore; repository
`blazebaal104/venice-game`; il proprietario è di Venezia e conosce i luoghi. Notte, meteo e vaporetti dal vivo.

## 8. Test locale in JVM (senza Android)
`core/` si compila in JVM: nella sessione precedente c'era `/home/claude/kt/build.sh <dir core> <out>` con un `Probe.kt` di prova (non
nel repo). Se non esiste, crea un piccolo `main` Kotlin che carica `venice.map` e `taxi_points.txt` e simula il navigatore/`TaxiShift`;
compila con `kotlinc` e gira con `java -cp ... ProbeKt`.

## 9. Sequenza di rilascio (quando hai finito)
1. Tutto committato su un branch (puoi continuare su `wip/taxi-ui-handoff`) e la CI "Build APK" ha `build` e `tests` verdi.
2. `gh api -X PUT repos/blazebaal104/venice-game/pulls/19/merge -f merge_method=squash -f commit_title='...' -f commit_message='Novità: ...'`
   (testo breve e chiaro in italiano per il popup dell'aggiornamento).
3. `gh workflow run "Build APK" --ref main -f skip_selftest=true`, poi annulla con `gh run cancel` il run "Build APK" dello stesso push.
4. Controlla che `publish` sia verde e che `gh api repos/blazebaal104/venice-game/releases/latest --jq .name` mostri il nuovo "build N".
5. Dì al proprietario di **chiudere del tutto l'app e riaprirla**: l'updater controlla solo all'avvio.
6. Chiudi la risposta dicendo onestamente cosa non hai potuto verificare su un telefono.

## 10. Screenshot allegati (cartella `docs/handoff/`)
1. HUD con il banner "TAXI – IN ARRIVO DAL CLIENTE" in mezzo allo schermo, ora e meteo in grande.
2. Mappa: percorso del navigatore enorme e pannelli sovrapposti ai testi.
3. HUD con la battuta "SIGNORA IN RITARDO" in un riquadro enorme in mezzo.
4. Come sopra con ORMEGGIA gigante e battuta.
5. Passeggeri/camera dentro la barca (la camera finisce dentro la cabina durante "scendono").
6. "CORSA COMPLETATA" in un riquadro grande al centro.
7. Beacon enorme che attraversa l'imbarcadero; passeggero sul molo.
8. Come 7, un attimo dopo.
