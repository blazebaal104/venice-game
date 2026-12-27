# Gare rifatte (27 dicembre, dalle 12:20), Claude B, ramo jobs/gare2

- [x] Arbitro: stanza propria per ogni gara, elenco delle aperte, sfilata, gas al massimo, spettatori, rivincita, quota ridata a chi esce prima del via (445 controlli)
- [x] 4 eventi con percorsi propri, tutti affiancati sulla linea in ogni percorso
- [x] Barche del computer su tutti i 35 percorsi, provate fino in fondo
- [x] Pubblico (Mixamo) su terra vera, elicotteri, fuochi, fasci di luce
- [x] Porte di luce, menu a schede, pagina del percorso, anteprima dall'alto, risultati a tutto schermo
- [ ] Visto in movimento nell'emulatore, foto delle schede, rifiniture
- [ ] Unione, pubblicazione, server

# Gare di barche (26 dicembre, dalle 12:00), Claude B

- [x] 31 percorsi sulla mappa vera (26 normali, 5 clandestini), 157 km, controllati: acqua libera, ponti, ognuno guidato fino al traguardo con la fisica del gioco
- [x] Arbitro nel server (tools/play/race.js): attesa, griglia, conto alla rovescia, porte, giri, ordine, penalita', premi, polizia, rientro dopo 30 s senza linea
- [x] Pagina GARE dentro Lavori, attesa con percorso sul satellite, inviti sopra tutto, podio, record, prova da solo senza server
- [x] Boe, torri, segni dove ci si iscrive, freccia sulla prossima porta, gente che guarda, barca vera di ognuno (9.000 triangoli, prima 62.503 a testa)
- [x] Soldi mossi una volta sola, quota ridata se la gara salta
- [x] Vecchio difetto corretto: con una linea lenta una barca veloce restava indietro e saltava di 25 m ogni 7-8 secondi (ora al massimo 0,31 m tra due fotogrammi, su 7.326)
- [ ] Il server va pubblicato: `cd tools/play && npx wrangler deploy`

## Non fatto o non provato
- Nessun telefono vero, nessuna misura di fotogrammi su un A16: solo emulatore e client finti con 60-240 ms di ritardo.
- Burano e Chioggia non sono sulla mappa del gioco: non ci sono percorsi li'.
- I colori e gli adesivi dell'officina non si vedono ancora sulle barche degli altri.

# Persone sulle barche, fuoribordo veri (25 dicembre, dalle 00:22), Claude B

Branch `jobs/boat-people`. Accordo con chi fa le barche (CLAUDE A): `assets/boats/layout.txt`, una riga per modello; lui porta scafi, `wheel_`, `lever_`, `tiller_`, `prop_` come pezzi separati.

- **Posti** (core/BoatLayout, assets/boats/layout.txt): 77 modelli. Scritti da baker/LayoutMake provando corpi veri, corretti a mano dove serviva. Capienza, posto di guida, volante o barra o remo, leva, clacson, perno del motore.
- **Chi e' a bordo** (core/AboardFolk, render/NearFolk): da 1 alla capienza, uno per posto, sempre qualcuno alla guida. Chi guida gira il volante, lavora sulla leva, tiene la barra o rema; si inclina con le onde. Tutto e' nel sistema della barca.
- **Come va la barca** (core/BoatRide): timone, gas, inclinazione in curva e nei colpi, ricavati dalla rotta: uguali su ogni telefono senza mandare altro.
- **Parti che si muovono** (render/BoatMovers, core/BoatCut): volante, motore, elica, barra, remo, tagliati dai modelli di oggi.
- **Dopo un controllo**: la barca restava senza padrone per qualche fotogramma (il traffico la riprendeva un passo dopo) e i taxi cambiavano legno e lunghezza. Adesso resta la stessa e riparte da dov'e'.
- **Fuoribordo** (core/Outboard, core/Boat): il trim oltre il 100 continua nel tilt; profondita' vera dell'elica; aria, giri che salgono, spinta e timone che spariscono, ritorno graduale; avviso con bip; suono dei pistoni.
- **Prove**: "layout:" (ogni barca, posto, corpo) e "propeller:" (assetto, onde, carico, tilt).

- **Filmati nell'emulatore**: 16 equipaggi da vicino, il motore alzato, due giocatori sul server vero (ognuno vede il motore dell'altro), due controlli con "lascia andare" (mai un fotogramma senza la barca).
- **Prestazioni**: stessa prova, main e questo ramo: canale 5,5 e 5,6 fotogrammi, mercato 5,9 e 6,8, bacino 7,4 e 7,7, rio 6,5 e 7,1, laguna 8,5 e 9,3, notte 5,6 e 4,4. Macchine diverse: vuol dire uguali entro il rumore. Il lavoro della CPU era salito di 1-3 ms: poi alleggerito, non rimisurato.

## Debole o non provato
- Nessun telefono vero.
- In un controllo la prova ha misurato un passo di 2,3 m della barca fermata: non so ancora in che momento (il filmato adesso lo dice).
- Scafi di oggi, in attesa di quelli nuovi: coscia nel sedile su polizia_rib, avambraccio del rematore sul sandolo, soffitto basso sul daycruiser_95, braccio dell'idroambulanza (elenco KNOWN in LayoutTests).
- Mani: controllate da vicino su 11 corpi (tools/actor/HandShots): pollici e polsi a posto; sul corpo piu' grosso le dita in riposo stanno un po' staccate dalla coscia.
- Le figure semplici lontane dei rematori non hanno il remo.
- Clacson del traffico e suono dei pistoni: non ascoltati su un telefono.

# Turno di notte, Claude B: stazioni, sala operativa, eventi

Branch: `jobs/night-stations` (il cammino sulle registrazioni aspetta su `jobs/walk-legs`). Se il lavoro si interrompe, si riparte da qui.

## Rilasciato con #161
- **Eventi**: 38 tipi, 7 colpi di scena, 4 storie in 3 capitoli, su circa 350 rive raggiungibili (mai sui pontili delle fermate: i vaporetti ci passano davanti). 600 eventi generati nei test, 500 giocati in cinque modi, finiscono tutti.
- **Sala operativa**: 5 posti con decisioni, tempo, punti, paga, guida; mappa solo vera; telecamere nitide di notte e con la nebbia; rapporto e replay dell'inseguimento.
- **Insieme**: 3 giocatori sul server vero (uno e' il gioco nell'emulatore, due sono finti): stesso evento, chi esce lascia l'evento agli altri, si vedono in caserma. Nessun problema.
- **Rapine di A**: sulla mappa della sala, nel replay, non si accavallano agli eventi, non si entra in caserma durante una rapina.
- **Prestazioni**: stessa prova nell'emulatore, main contro questo ramo: uguali entro il rumore (la differenza fra due giri di main e' piu' grande). Non misurate su un telefono.

## Da fare
- Secondo giro: turni interi, spogliatoio e briefing insieme, telefono con la barra di Android.

# Polizia: rifinire e correggere tutto (24 dicembre, dalle 15:06), Claude B

Branch `jobs/police-polish`. La lista del proprietario ha 9 punti; qui cosa si vedeva prima (turni registrati nell'emulatore), la causa, cosa c'e' adesso.

| # | Prima | Causa | Adesso | Provato |
|---|---|---|---|---|
| 1 Pistola | sospesa accanto alla mano aperta | la mano non era in posa da presa e il corpo mancava senza personaggio scelto | impugnatura nella mano chiusa, indice sul grilletto, mirini veri al centro | filmato (armati), test su tutti i corpi: canna al piu' 8 gradi, seconda mano 3,2 cm |
| 2 Arresti | salti a 32 m/s fra un gesto e l'altro, mani nel corpo, volo al sedile | cambio di barca senza cambiare sistema di riferimento; nessuna transizione | transizioni, mani sul corpo vero, prigioniero sempre la stessa persona, il collega attraversa a piedi | misurato fuori linea; filmato nelle scene |
| 3 Traino | scena ferma, poi tutto spariva | non esisteva un viaggio | viaggio dal tempo del server, uguale per tutti, attracco, consegna, via | test a due telefoni (0,000 m), filmato |
| 4 Persone impossibili | agenti sull'acqua, teste nei tetti dei taxi, ombra enorme | gente disegnata 20 s dopo la barca; posti a mano sbagliati su 43 scafi; ombra anche senza barca e con sole basso | corretti | test su ogni scafo (5268 persone) |
| 5 Chiamate | sopra al centro dello schermo | ogni parte disegnava per conto suo | un solo posto, a sinistra sotto la mappa, con coda | test dei riquadri, filmato |
| 6 Storie | si parlava dalla barca con la telecamera a mezz'aria | non si scendeva | ORMEGGIA: accosta, cime su bricola o anello, si scavalca, si cammina dalle persone; ruoli, obiettivo, scelte divise per scopo | test su un quinto delle rive, filmato |
| 7 Conseguenze | multa e arresto erano un tasto | - | verbale con motivo e importo, resta in archivio; fermato in barca o preso da un'altra pattuglia; la gente se ne va a piedi dietro un angolo | test, filmato |
| 8 Scene | non si potevano saltare | - | SALTA | in parte filmato |
| 9 Deboli | - | - | vedi sotto | |

## Punto 9
- **Briefing insieme** (core/Muster, jobs/Briefing): lo chiede uno, lo sentono tutti gli agenti in quella stazione nello stesso momento; a ciascuno la sua zona, dove gli interventi valgono il 10% in piu'. L'armadietto aperto da un collega e' aperto anche per te. Test; filmato con una persona vera e due finte.
- **Camminare a bordo** (core/DeckWalk): chi e' ospite di un collega si alza e cammina sulla pilotina in movimento. Tutto e' nel sistema della barca, quindi non trema. Test su 36 passeggiate; si torna al posto da soli se comincia una rapina.
- **Controlli**: chi e' dentro una cabina chiusa esce sul ponte, prima si parlava con una parete (test su tutti gli scafi del traffico).
- **Scarpe**: quelle disegnate erano girate al contrario e non si vedevano: tutti scalzi in modalita' semplice.
- **Storie**: il capitolo dopo ricorda le stelle di quello prima (chi e' colpevole sta in guardia, oppure la gente si fida). Test su due telefoni.

## Non fatto o non provato
- **Fotogrammi**: la prova del gioco nello stesso emulatore: main 7,1 al secondo sul Canal Grande, questo ramo 8,1 (mercato 8,5 e 9,7; notte 7,1 e 8,8). Macchine diverse: vuol dire non piu' lento, non piu' veloce.
- Nessun telefono vero: tutto e' visto nell'emulatore (3-5 fotogrammi al secondo) e fuori linea. Barra di Android e calore: il codice c'e', non provato su un telefono.
- Due giocatori veri insieme: provati con client finti sul server vero, non con due telefoni.
- L'anello di ferro sulla riva, dove non c'e' una bricola, non e' disegnato: si vede solo la cima.
- Una scena aperta da un altro giocatore di versione vecchia non mostra le novita'.
