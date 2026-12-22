// What is said during a chase after armed people, step by step. "group" to lines: room the control room, patrol the boats that help, air
// you on the radio, loud you over the loudhailer, mate the colleague, falco the pilot, sky the helicopter's loudspeaker, them the
// suspects. tools/audio/police_voices.py reads them from here and has them spoken. Pure data.
package com.blazebaal.venice.core

object ChaseLines {
    enum class Step { ORDER, FLIGHT, ARMED, BACKUP, ENGINE, STOPPED, SURRENDER, OVER, HIT, RELOAD, WARN, LOST, FAIL }
    val ALL: Map<Step, Map<String, List<String>>> = mapOf(
        Step.ORDER to mapOf(
            "room" to listOf("Attenzione, il motoscafo davanti a voi corrisponde alla segnalazione. Fermatelo.", "Pattuglia uno, è lui. A bordo sono in due, forse in tre."),
            "loud" to listOf("Polizia! Spegnete i motori, subito!", "Polizia locale! Fermate la barca e mani in vista!"),
            "mate" to listOf("Eccolo. Piano, vediamo che fanno.", "È quello. Guarda come si voltano.")),
        Step.FLIGHT to mapOf(
            "them" to listOf("Vai, vai, vai!", "La polizia! Accelera!", "Non ci prendono, tieniti forte!"),
            "air" to listOf("Centrale, non si fermano! Siamo in inseguimento!", "Centrale, scappano a tutta velocità. Gli stiamo dietro!"),
            "room" to listOf("Ricevuto, inseguimento in corso. Tenete la distanza.", "Vi seguo sulla mappa. Fatemi sapere dove va."),
            "mate" to listOf("Scappano! Stagli dietro!", "Occhio alle onde, non perderli!")),
        Step.ARMED to mapOf(
            "mate" to listOf("Sparano! Giù la testa!", "Hanno una pistola! Sta' basso!"),
            "air" to listOf("Centrale, ci sparano! Ripeto, ci sparano addosso!"),
            "room" to listOf("Colpi d'arma da fuoco segnalati! A tutte le pattuglie, convergere subito!", "Avete l'autorizzazione. Mirate al motore, solo al motore."),
            "them" to listOf("State lontani o sparo!", "Spara, spara!"),
            "loud" to listOf("Ultimo avviso! Fermate la barca!")),
        Step.BACKUP to mapOf(
            "patrol" to listOf("Ricevuto, arriviamo a darvi una mano!", "Siamo dietro di voi, lo chiudiamo.", "Gli tagliamo la strada noi.", "Li vedo. Arrivo da destra."),
            "room" to listOf("Rinforzi in arrivo, tenete duro.", "Due pattuglie a un minuto da voi."),
            "falco" to listOf("Attenzione, vedo un'arma! Ripeto, sono armati!", "Falco uno, li ho sotto il faro. Le pattuglie arrivano."),
            "sky" to listOf("Vi stiamo seguendo dall'alto. Fermatevi.", "Non avete dove andare. Fermatevi subito!")),
        Step.HIT to mapOf(
            "mate" to listOf("Preso! Continua così!", "Bene, il motore! Ancora!", "Un altro, dai!", "Il motore fuma, un altro colpo!"),
            "them" to listOf("Il motore! Ci hanno preso il motore!", "Perde potenza! Fa' qualcosa!")),
        Step.RELOAD to mapOf("mate" to listOf("Ricarica, ti copro io!", "Cambia il caricatore, li tengo d'occhio!")),
        Step.WARN to mapOf("mate" to listOf("Attento, c'è gente là dietro!", "Non sparare, c'è una barca in mezzo!", "Mira al motore, non a loro!"),
            "room" to listOf("Pattuglia uno, attenti ai civili! Cessate il fuoco se non è libero.")),
        Step.ENGINE to mapOf(
            "mate" to listOf("È andato! Il motore è andato!", "Che botto! Sono fermi, sono fermi!"),
            "falco" to listOf("Il motore è esploso. Stanno rallentando.", "Fiamme a poppa. Vanno alla deriva."),
            "them" to listOf("È finita, è finita!")),
        Step.STOPPED to mapOf(
            "air" to listOf("Il motore è andato, sono fermi. Chiudeteli!"),
            "patrol" to listOf("Lo teniamo da questo lato.", "È fermo. È circondato.", "Dietro è chiuso, non passano."),
            "loud" to listOf("Siete circondati. È finita.", "Buttate le armi in acqua! Adesso!", "Mani bene in vista! Non muovetevi!"),
            "sky" to listOf("Gettate le armi in acqua!", "Restate fermi dove siete!")),
        Step.SURRENDER to mapOf(
            "them" to listOf("Va bene, va bene! Ci arrendiamo!", "Non sparate! Ci fermiamo!"),
            "mate" to listOf("Si fermano. È finita.", "Li vedo, le mani. Tutti e due.")),
        Step.OVER to mapOf(
            "air" to listOf("Si sono arresi. Armi in acqua, tutti fermi.", "Centrale, è finita. Stiamo tutti bene."),
            "patrol" to listOf("Tutto sotto controllo, bel lavoro.", "Li prendiamo in consegna noi. Andate pure."),
            "room" to listOf("Ricevuto, pattuglia uno. Un lavoro magnifico, tornate a casa.", "State tutti bene? Bravissimi. Ne parleranno i giornali."),
            "falco" to listOf("Falco uno rientra. Buon lavoro, ragazzi."),
            "mate" to listOf("Bel colpo. Davvero.", "Mi tremano ancora le mani. Andiamo a bere qualcosa.")),
        Step.LOST to mapOf(
            "falco" to listOf("Li ho persi tra le case, giro largo.", "Ripresi! Sono di nuovo sotto il faro."),
            "mate" to listOf("Dove sono finiti? Li vedi?")),
        Step.FAIL to mapOf(
            "room" to listOf("Li abbiamo persi. Rientrate, ci riproviamo.", "Pattuglia uno, basta così. Ritiratevi, siete stati colpiti."),
            "mate" to listOf("Niente da fare. Ci riproviamo.", "Siamo a pezzi, fermati. Li riprendiamo dopo.")))
    fun pick(s: Step, who: String, r: java.util.Random, last: String = ""): String? { val l = ALL[s]?.get(who) ?: return null; val f = l.filter { it != last }.ifEmpty { l }; return f[r.nextInt(f.size)] }
}
