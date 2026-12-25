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
