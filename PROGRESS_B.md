# Turno di notte, Claude B: stazioni, sala operativa, eventi

Branch: `jobs/night-stations` (il cammino sulle registrazioni aspetta su `jobs/walk-legs`). Se il lavoro si interrompe, si riparte da qui.

## Fatto e provato con i test
- **Telecamere**: niente filtro verde, esposizione automatica (giorno, sera, notte, nebbia, pioggia), girare, zoom, seguire un giocatore, "collegamento in corso" al posto del nero. Visto nell'emulatore.
- **Mappa grande**: solo cose vere (giocatori con icona per lavoro, pattuglie del turno, elicottero solo in volo, chiamate), tocco per i dettagli.
- **Il mio corpo** non resta in barca mentre sono in stazione.
- **Eventi**: 38 tipi, 7 colpi di scena, 4 storie in 3 capitoli; `core/SceneKinds`, `SceneEvent`, `SceneDirector`; 600 eventi generati nei test, ognuno con posto raggiungibile e un finale.
- **Sala operativa**: 5 posti (centralino, telecamere, elicottero, bodycam, indagini) con decisioni, tempo, punti, paga; `core/DeskWork`, `jobs/Duty`, `ui/DutyPage`.
- **Insieme in stazione**: `core/StationMates`, nomi, gesti, un posto per uno; `jobs/NetTie` usa il canale di A (`core/net/Wire`).

## Da fare
- Guardare gli eventi e la sala nell'emulatore, provare con 2 e 3 giocatori.
- Replay dell'inseguimento dalle telecamere, briefing e armadietto per chi entra insieme.
- Eventi armati attraverso `Incident` di A quando il suo codice e' in main.
- Passata finale di grafica e prestazioni solo su questo lavoro.
