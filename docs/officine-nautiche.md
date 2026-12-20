# Officine nautiche — prototipo

Tre approdi fittizi, ispirati a rive di servizio reali. I punti sono sul lato
acqua; non indicano imprese o garage realmente esistenti.

| Officina | Riferimento | Stile |
| --- | --- | --- |
| Tronchetto Ovest · Darsena Colombuola | [Darsena di lavoro](https://sezione-storica.insula.it/interventi/darsena-tronchetto-lotto-1/) | Lamiera verde, piazzale e travel lift giallo, banco da lavoro e griglia di protezione |
| Tronchetto Est · Mercato | [Mercato e banchine](https://www.gruppoveritas.it/sites/default/files/documenti/sportello-fai-da-te/regolamento_mercato_ittico.pdf#page=4) | Calcestruzzo e policarbonato, reparto verniciatura separato dal bacino |
| Ferrovia · Rio della Crea | [Vicinanza Ferrovia/San Giobbe](https://www.rfi.it/it/news-e-media/comunicati-stampa-e-news/2017/5/5/venezia-santa-lucia--ripristinato-il-ponte-con-il-sestiere-di-ca.html) | Squero in mattoni e coppi, soppalco, banco da falegnameria |

Tutte e tre le aperture e le vasche sono verificate sulla maschera delle rive
della mappa del gioco. Le strutture, i serramenti e le attrezzature sono varianti
procedurali originali, non copie di landmark esistenti. Riva degli Schiavoni è
stata scartata per non occupare la passeggiata e gli approdi.

## Prova manuale sulla build del ramo

1. In modalità locale con il motoscafo, aprire la mappa, toccare il simbolo **O**
   di una delle officine e navigare verso l'approccio. Nessuna prova del garage
   durante un incarico taxi o una sessione online in questo prototipo.
2. Allineare la prua all'apertura. La saracinesca sale quando la prua si trova
   entro 7 metri; non attraversarla prima che sia salita. Controllare da lato
   che la porta non si apra passando vicino di traverso.
3. Entrare piano: il giocatore mantiene il timone finché il centro dello scafo
   non passa la soglia verso l'interno. Il movimento assistito allinea e porta
   la barca al centro della vasca, mantenendo lo specchio d'acqua continuo.
4. La saracinesca scende a poppa libera. Il personale è sulle pedane rialzate,
   lontano dal bacino: il carroponte abbassa due fasce, poi alza lo scafo.
   Riferimento: [cantiere CCMV](https://www.ccmv.it/) e
   [sistemi di sollevamento per barche](https://www.marinetravelift.com/products/boat-hoists-25-100-ton/).
5. La camera si ferma sullo scafo. Ripara, Vernicia e Dettagli sono voci di
   anteprima, senza prezzo o acquisti. Esci abbassa la barca, riapre la porta e
   restituisce i comandi quando la barca è fuori.

I render offscreen usano i modelli 3D del ramo, non una sessione Android; i
concept illustrati sono riferimenti artistici separati. Test automatici:
`./gradlew :baker:logicTests`. Verificare su telefono illuminazione,
inquadrature, sagoma/contatto delle fasce, ingombri sul percorso e prestazioni
prima di pubblicare.
