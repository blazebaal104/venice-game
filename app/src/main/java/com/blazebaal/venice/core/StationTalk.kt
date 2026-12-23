// What is said to you in a police station. tools/audio/police_voices.py can read the lines from here, like the control room's.
package com.blazebaal.venice.core

object StationTalk {
    val HELLO = listOf("Ciao! Sei dei nostri, oggi?", "Buongiorno. La motovedetta è pronta, se ti serve.", "Ecco chi si vede. Cominci il turno?")
    val HELLO_DUTY = listOf("Già di ritorno? Tutto bene là fuori?", "Dimmi tutto.", "Hai bisogno di qualcosa?")
    const val GO = "Buona guardia. E occhio alla marea."
    const val END = "Turno chiuso. Lascia le chiavi, ci penso io."
    val BELL = listOf("Arrivo, arrivo.", "Ti vedo, sono qui davanti.", "Non è un giocattolo, eh.")
    /** San Lorenzo's own radio operators; and what any of them says of the evening */
    val OPERATOR = listOf("Dimmi, ma parla piano: sono in ascolto.", "Qui da noi la radio è vecchia, ma funziona.", "Un attimo solo, chiudo questa chiamata.")
    const val CALM = "Niente. Una calma che mette quasi paura."
    const val COVERED = "Qualcosa si muove, ma le pattuglie ci sono già sopra."
    const val WAITING_CALLS = "Ho una chiamata in attesa. Guarda la mappa, è quella in rosso."
    val COLLEAGUE = listOf("Il caffè della macchinetta è peggiorato.", "Stanotte mare calmo, dicono.", "Hai visto i turni? Io a Natale lavoro.", "Qualcuno ha preso la mia penna.")
    val WAITING = listOf("Sono qui da mezz'ora.", "Lei sa se manca molto?", "Aspetto il mio numero.", "Mi hanno detto di tornare domani, ma domani è festa.")
    val NEW = listOf("Sei quello nuovo, vero? In bocca al lupo.", "Faccia nuova. Vediamo come te la cavi.")
    val FAMOUS = listOf("Qui parlano tutti di te. Bene, per una volta.", "Il comandante ha chiesto il tuo nome. È una cosa buona.", "Con te in acqua si dorme tranquilli.")
    val GOOD = listOf("Stai lavorando bene. Continua così.", "Nessuna lamentela su di te. Non è poco.")
    val POOR = listOf("Sono arrivate un po' di proteste su di te.", "Vacci piano con la gente, ti stanno guardando.")
    // ---- the cells, the commander, the armoury
    val HELD = listOf("Quanto devo stare qui dentro?", "Agente, posso fare una telefonata?", "Il letto è duro. Glielo dico per la prossima volta.", "Guardi che c'è stato un malinteso.")
    val HELD_TOLD = listOf("Quello che dovevo dire l'ho detto.", "Adesso che ho parlato, dormo meglio.")
    const val ASK = "Cominciamo. Tutto quello che dice viene registrato."
    const val TOLD_ALL = "Verbale firmato. Bel lavoro."
    val CHIEF = listOf("Avanti, si sieda. Ho cinque minuti.", "Entri pure. La porta è sempre aperta, quasi sempre.", "Ah, è lei. Stavo leggendo il suo ultimo rapporto.")
    val CHIEF_GOOD = listOf("La città parla bene di lei. Non si monti la testa.", "Numeri ottimi. Continui a parlare con la gente, funziona.")
    val CHIEF_FAIR = listOf("Lavoro onesto. Mi aspetto qualcosa in più.", "Va bene così, ma so che può fare meglio.")
    val CHIEF_POOR = listOf("Ho sulla scrivania tre lettere di protesta. Tutte sue.", "Così non va. Meno sirena e più testa.")
    val ADVICE = listOf("Quando uno scappa, non lo guardi: guardi dove il canale finisce.", "Misuri la velocità prima di accendere la sirena. Dopo rallentano tutti.", "Di notte il faro non serve a vedere, serve a farsi vedere.", "Un documento in regola non vuol dire una persona in regola. Faccia domande.", "Se la rete dell'Arsenale è chiusa, passi da fuori: ci mette meno.")
    const val NEWS = "Guardi la parete: c'è una cosa nuova con il suo nome."
    val KEEPER = listOf("Firma qui, poi parliamo.", "Dimmi. Ma da questo sportello non esce niente senza firma.", "Se cerchi il caffè, hai sbagliato porta.")
    const val BATTERY = "Batteria carica per il Telelaser. Riportamela intera."
    const val BATTERY_HAVE = "Ce l'hai già, la batteria. Una basta."
    const val SHELF_EMPTY = "Il deposito è vuoto. O sono tutti onesti, o tu sei in ferie."
    const val SHELF = "C'è un po' di roba tua, di là. La porta è aperta, guarda pure."
    const val RETURNED = "Chiamo il proprietario. Sarà contento."
    /** the red cat of the notices: he was here all along */
    val CAT = listOf("Mosè fa le fusa. Altro che smarrito.", "Apre un occhio, ti guarda, lo richiude.", "Si gira dall'altra parte. Udienza finita.")
}
