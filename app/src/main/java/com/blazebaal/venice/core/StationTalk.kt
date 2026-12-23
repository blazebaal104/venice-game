// What is said to you in a police station. tools/audio/police_voices.py can read the lines from here, like the control room's.
package com.blazebaal.venice.core

object StationTalk {
    val HELLO = listOf("Ciao! Sei dei nostri, oggi?", "Buongiorno. La motovedetta è pronta, se ti serve.", "Ecco chi si vede. Cominci il turno?")
    val HELLO_DUTY = listOf("Già di ritorno? Tutto bene là fuori?", "Dimmi tutto.", "Hai bisogno di qualcosa?")
    const val GO = "Buona guardia. E occhio alla marea."
    const val END = "Turno chiuso. Lascia le chiavi, ci penso io."
    val BELL = listOf("Arrivo, arrivo.", "Ti vedo, sono qui davanti.", "Non è un giocattolo, eh.")
    val COLLEAGUE = listOf("Il caffè della macchinetta è peggiorato.", "Stanotte mare calmo, dicono.", "Hai visto i turni? Io a Natale lavoro.", "Qualcuno ha preso la mia penna.")
    val WAITING = listOf("Sono qui da mezz'ora.", "Lei sa se manca molto?", "Aspetto il mio numero.", "Mi hanno detto di tornare domani, ma domani è festa.")
    val NEW = listOf("Sei quello nuovo, vero? In bocca al lupo.", "Faccia nuova. Vediamo come te la cavi.")
    val FAMOUS = listOf("Qui parlano tutti di te. Bene, per una volta.", "Il comandante ha chiesto il tuo nome. È una cosa buona.", "Con te in acqua si dorme tranquilli.")
    val GOOD = listOf("Stai lavorando bene. Continua così.", "Nessuna lamentela su di te. Non è poco.")
    val POOR = listOf("Sono arrivate un po' di proteste su di te.", "Vacci piano con la gente, ti stanno guardando.")
}
