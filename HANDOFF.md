# Passaggio di consegne: taxi + UI (15 dicembre 2026)

Leggi tutto questo file prima di toccare il codice. Viene da un'altra sessione di Claude che ha finito l'utilizzo.
Questo branch (`wip/taxi-ui-handoff`) è **non rilasciato**: finisci i punti sotto, poi fai il merge e il rilascio.

## Regole del proprietario (obbligatorie)
- Non chiedere mai l'approvazione per il rilascio e non fermarti a metà: lavora fino a quando la build è
  pubblicata e l'updater nel gioco la propone.
- Pensa al livello del proprietario, non eseguire alla lettera. Se un problema è collegato a quello richiesto
  (es. un elemento HUD che copre lo schermo), sistemalo da solo, anche con scelte drastiche (togliere, spostare,
  ridisegnare), purché il risultato resti bello e curato.
- Le icone "fatte a mano" in codice di solito vengono brutte: per icone dettagliate usa l'emoji di sistema
  (Noto Color Emoji su Android, disegnata con Paint) o un set open source con licenza libera.

## Come compilare e rilasciare
- Nessun Android SDK in locale: la CI GitHub è l'unico compilatore. Workflow "Build APK" (tests, build, selftest, publish).
- Errori: `gh run view <id> --log-failed | grep "e: "`. GraphQL è bloccato: usa la REST (`gh api repos/blazebaal104/venice-game/...`).
- PR: `gh api repos/blazebaal104/venice-game/pulls -f title=... -f head=<branch> -f base=main`.
- Rilascio: squash merge con il messaggio che contiene `Novità: ...` (lo mostra il popup in gioco):
  `gh api -X PUT repos/blazebaal104/venice-game/pulls/N/merge -f merge_method=squash -f commit_title=... -f commit_message='Novità: ...'`
  poi `gh workflow run "Build APK" --ref main -f skip_selftest=true` e annulla il run "Build APK" duplicato partito dal push.
- `core/` è Kotlin puro (niente import android). Il modulo `editor` compila core+render: i file di render che usano
  i personaggi o Jobs vanno esclusi in `editor/build.gradle.kts` (`kotlin.exclude`).

## Già fatto in questo branch (da verificare in CI: non ancora compilato)
1. Le battute dei passeggeri non stanno più nel riquadro in mezzo allo schermo: sono pop-up bianchi come "SCIA CALMA"
   / "URTO", con l'emoji 💬 di sistema davanti (`GameRenderer` Ev.Say → `Events.post(..., life = 3600)`;
   `Events.E` ora ha un campo `life` per testo).
2. ORMEGGIA: pillola 96×36 dp (circa 2 volte l'area del tasto pausa), non più un tasto gigante (`HudView.moorRect`).
3. Area del beacon e raggio di ORMEGGIA dimezzati: 26 → 13 m (`Beacon.RADIUS`, `TaxiShift.REACH`).
4. I passeggeri si lamentano solo per un urto serio: impatto > 4 m/s (prima 1.2). `TaxiShift` fase RIDE.
5. Teletrasporto disabilitato durante il turno taxi (menu pausa, `ScreenView`).

## Già pubblicato su main (PR #18, release del 15/12 ~19:16)
Nuovo stile dei menu (pannelli in gradiente, monete `Ink.coin`, badge, `Gui.navItem`), scroll delle impostazioni solo
nel pannello destro (`Gui.consumeScrollIn`), pagina Lavori con anteprima 3D del taxi e il pilota (`Controls.menuTaxi`,
`GameRenderer.drawTaxiPreview`, `Driver.taxi`, `TaxiRig.wheel/wheelModel`), HUD: pillola luogo+meteo senza ora, chip taxi
compatto e animato sotto la pillola. Mai visti su un dispositivo vero: controllali con gli screenshot del proprietario.

## Da fare (lamentele del proprietario, in ordine)
1. **Navigatore** (`core/Navigator.kt`): fa giri enormi. Esempio: vicino a San Zaccaria, con la destinazione dietro
   la barca, lo manda in giro per mezza Venezia invece di girarsi. Probabile: il costo penalizza troppo l'inversione
   o il percorso parte nella direzione della prua; oppure il grafo dei canali non collega il Bacino di San Marco
   lungo la Riva. Verifica in JVM con il bake (vedi sotto) e correggi il grafo o il costo.
2. **Ormeggio dentro l'imbarcadero**: premendo ORMEGGIA la barca entra nel pontile (camera dentro la struttura, NPC
   invisibili). In `TaxiShift` fase MOOR_IN la posa automatica va calcolata fuori dal bordo: usa la normale del punto
   (`CallPoint.nx/ny`), la mezza larghezza `HALF_BEAM=1.28` + un margine, e per i punti `kind` imbarcadero ACTV aggiungi
   la profondità del pontone. Anche il beacon deve stare fuori dal pontile, non dentro (`CallPoint.cx/cy` = punto +
   n×8: per gli imbarcaderi non basta). La barca scivola troppo a lungo: con REACH a 13 m va meglio, ma accorcia
   anche la durata della manovra automatica.
3. **Camera**: (a) dietro al taxi è troppo vicina: il taxi è lungo ~10,2 m contro il runabout, quindi distanza e altezza
   della camera in terza persona vanno scalate in modalità taxi; (b) bug vecchio: ruotando la camera sopra/davanti
   impazzisce (probabile gimbal / pitch oltre ±90° o yaw che salta di 2π: limita il pitch e interpola l'angolo con
   il wrap).
4. **Animazioni di salita dei passeggeri** (`render/Passengers.kt`, `TaxiShift` fase BOARD): ora entrano da dietro e
   passano dal tetto uno alla volta, "fluttuano" (solo le gambe). Devono salire dalla porta del posto di guida
   (`DOOR_X`), abbassarsi piano ed entrare nella cabina; aggiungi movimento di testa e braccia nel cammino, un
   accovacciamento graduale (curva easing sulla pelvi), e niente compenetrazione del tetto (percorso sotto il tetto).
5. **HUD da completare**: lo stato del taxi deve seguire lo stesso linguaggio dei pop-up (niente riquadri grandi in
   mezzo); il riquadro "CORSA COMPLETATA" va reso più piccolo e animato o trasformato in pop-up; la freccia del
   navigatore non deve finire sotto nessun pannello. Il proprietario vuole un HUD meno pieno: decidi tu cosa togliere.
6. Rifinire gli altri menu (pausa, online, mappa, personaggio) nello stesso stile della pagina Lavori e degli screenshot di
   riferimento (lista categorie a sinistra con badge colorati, pannello a destra con banner e chip).

## Mappa del codice taxi
- Logica pura: `core/TaxiShift.kt` (fasi OFF, TO_PICKUP, MOOR_IN, BOARD, RIDE, MOOR_OUT, ALIGHT, RESULT), `core/TaxiTalk.kt`.
- Punti di chiamata: `app/src/main/assets/taxi_points.txt` (500), generatore `tools/taxi/GenPoints.kt`.
- Render: `render/Beacon.kt`, `render/Props.kt` (`TaxiRig`), `render/Passengers.kt`, `render/Driver.kt`, `MooredBoats.drawPlayer`.
- HUD/menu: `ui/HudView.kt` (`drawTaxiHud`, `drawEvents`), `ui/ScreenView.kt` (`drawJobs`), `ui/Theme.kt`, `ui/Gui.kt`, `ui/Events.kt`.
- Soldi e migliorie: `jobs/Jobs.kt`.
