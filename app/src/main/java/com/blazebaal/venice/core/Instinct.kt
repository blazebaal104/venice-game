// The officer's gut feeling during a stop. It speaks inside the conversation, in its own voice, and says what it would do: a hand
// that shakes, a look at the tarpaulin once too often, an engine that sounds too big. It goes by what can be seen and heard, so it is
// sometimes wrong - somebody frightened of uniforms looks just like somebody with something to hide - and it says so afterwards.
// It only reads core/PatrolCheck and adds its lines to the talk; you follow it or let it go. Pure.
package com.blazebaal.venice.core

import java.util.Random

class Instinct(private val k: PatrolCheck, seed: Long) {
    /** [act]: what it would do, null: only a thought; [sure] 1..3 */
    class Thought(val text: String, val act: PatrolCheck.Act?, val sure: Int, val about: Citizen.Trouble?, val index: Int) { /** 0 waiting for you, 1 followed, 2 let go */ @Volatile var state = 0; var told = false }
    private val r = Random(seed * 31L + 7L); private val had = HashSet<String>(); private var wait = 2.4f
    /** all of them, newest last */
    val thoughts = java.util.concurrent.CopyOnWriteArrayList<Thought>()
    /** the one that waits for an answer */
    val now: Thought? get() = thoughts.lastOrNull()?.takeIf { it.state == 0 && it.act != null }

    private fun say(key: String, act: PatrolCheck.Act?, sure: Int, about: Citizen.Trouble?, vararg t: String): Boolean {
        if (key in had || act != null && (act in k.done || !k.can(act))) return false; had.add(key)
        val left = t.filter { q -> thoughts.none { it.text == q } }; if (left.isEmpty()) return false; val x = left[r.nextInt(left.size)]; k.log.add(PatrolCheck.Said(WHO, x)); thoughts.add(Thought(x, act, sure, about, k.log.size - 1)); wait = 5.5f + 3f * r.nextFloat(); return true
    }
    fun follow(): PatrolCheck.Act? { val t = now ?: return null; if (!k.can(t.act!!)) return null; t.state = 1; return t.act }
    fun drop() { now?.state = 2 }

    /** one frame of the talk */
    fun update(dt: Float) {
        for (t in thoughts) if (t.state == 0 && t.act != null && t.act in k.done) t.state = 1
        if (k.doing != null || k.ask != null) { wait = maxOf(wait, 1.1f); return }
        wait -= dt; if (wait > 0f || thoughts.size >= 9) return
        val c = k.c; val A = PatrolCheck.Act.values().associateBy { it.name }
        fun a(n: String) = A.getValue(n)
        fun did(n: String) = a(n) in k.done
        fun has(n: String) = c.troubles.any { it.name == n }
        fun tr(n: String) = c.troubles.firstOrNull { it.name == n }
        val shaky = c.mood == Citizen.Mood.NERVOUS || c.character == Citizen.Character.ANXIOUS; val hides = has("CONTRABAND") || has("ARMED")
        // it was right, or it wasn't
        for (t in thoughts) if (!t.told && t.state == 1 && t.act != null && t.act in k.done) { t.told = true
            if (t.about != null && k.findings.any { it.trouble == t.about && it.proof }) { say("right${t.index}", null, 3, null, "Lo sapevo. Le mani parlano prima della bocca.", "Eccolo. Il naso non sbaglia.", "Ci avevo visto giusto."); return }
            if (t.about == null && t.sure == 1) { say("wrong${t.index}", null, 1, null, "Mi sbagliavo: è solo paura della divisa.", "Niente. C'è chi trema anche quando è pulito.", "Falso allarme. Meglio così."); return } }
        // what is in front of you, the strongest first
        if (c.overLimit && (k.log.size > 2 || did("WHERE") || did("REASON")) && say("drunk", a("BREATH"), if (c.alcohol > 1.1f) 3 else 2, tr("DRUNK") ?: tr("TIPSY"), "Strascica le parole e si tiene al volante. Fallo soffiare.", "Quest'odore non è salsedine. Etilometro.", "Occhi lucidi e sorriso di troppo. Ha bevuto.")) return
        if (hides && k.done.isNotEmpty() && say("tarp", a("SEARCH"), 3, tr("ARMED") ?: tr("CONTRABAND"), "Ogni volta che ti sposti guarda verso poppa. Cosa c'è là dietro?", "Si è messo tra te e il telone. Non è un caso.", "Risponde a te, ma con gli occhi controlla la roba a bordo.")) return
        if ((did("WHOSE") && c.owner == Citizen.Owner.NOBODY || did("DOCUMENTS") && has("STOLEN")) && say("whose", a("PLATE"), 3, tr("STOLEN"), "Ha cercato il nome del proprietario come si cerca una scusa. Guarda la targa.", "Chi conosce la sua barca non ci pensa così tanto. Controlla il telaio.")) return
        if (did("DOCUMENTS") && has("FALSE_PAPERS") && say("paper", a("PERSON"), 2, tr("FALSE_PAPERS"), "Questa carta è troppo nuova per la faccia che ci sta sopra. Chiama la centrale.", "I caratteri ballano. Fai verificare il nome.")) return
        if (has("WANTED") && did("DOCUMENTS") && say("face", a("PERSON"), 2, tr("WANTED"), "Quella faccia l'hai già vista, in bacheca. Passa il nome alla centrale.", "Ti ha dato i documenti senza guardarti. Fai controllare chi è.")) return
        if ((did("MOTOR") || k.overBy > 0f && k.done.isNotEmpty()) && c.motor == Citizen.Motor.UNCAPPED && say("motor", a("ENGINE"), 2, tr("UNCAPPED"), "${c.declaredHp} cavalli non spingono così. Fai aprire la calandra.", "Quel motore canta troppo bene per quello che c'è scritto.")) return
        if (c.aboard > 1 && c.worst >= 3 && did("WHERE") && say("mate", a("PASSENGER"), 2, null, "Il passeggero si morde la lingua. Chiedi a lui.", "Si sono guardati prima di rispondere. Sentili uno alla volta.")) return
        if (c.jackets < c.aboard && k.done.size >= 1 && say("vest", a("JACKETS"), 2, tr("JACKETS"), "Li conti a occhio: di giubbotti non se ne vedono abbastanza.", "Dove sono i giubbotti? Io non li vedo.")) return
        if (k.night && !c.lights && say("dark", a("LIGHTS"), 2, tr("LIGHTS"), "È arrivato dal buio. Fagli provare le luci.", "Non l'avevi visto finché non era vicino. Le luci.")) return
        if (shaky && k.done.isEmpty() && say("hands", a("WHERE"), 1, null, "Non sa dove mettere le mani. Fallo parlare: da dove viene?", "Respira corto, deglutisce. Comincia con una domanda facile.")) return
        // frightened of uniforms looks the same as having something to hide
        if (shaky && !hides && k.done.size >= 2 && r.nextFloat() < 0.6f && say("sweat", a("SEARCH"), 1, null, "Suda, e non fa caldo. Forse c'è qualcosa a bordo.", "Troppo agitato per un controllo qualunque. Dai un'occhiata alla barca?")) return
        if (k.patience < 0.35f && say("short", null, 2, null, "Sta perdendo la pazienza. Decidi, o ti risponderà solo per dispetto.", "Ancora una domanda e smette di collaborare. Stringi.")) return
        if (c.troubles.isEmpty() && k.done.size >= 4 && say("clean", null, 2, null, "Qui non c'è niente. Una giornata lunga e una barca in ordine: lascialo andare.", "Tutto torna. A volte una barca è solo una barca.")) return
        if (!shaky && k.done.isEmpty() && say("calm", null, 1, null, "Tranquillo, mani in vista. Per ora niente da dire.", "Ti guarda negli occhi. Buon segno, o buon attore.")) return
        wait = 1.5f
    }
    companion object { const val WHO = "Istinto" }
}
