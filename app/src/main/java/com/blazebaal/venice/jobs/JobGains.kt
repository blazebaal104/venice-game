// What an upgrade changes, measured: the figures behind the before / after bars on the upgrades page, for every job.
// Each number here is read from the same formula the job runs on; an upgrade that would change nothing has no bar to show.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.JobRules
import com.blazebaal.venice.ui.Settings
import java.util.Locale
import kotlin.math.*

/** [at] a level: the text, and how full the bar is 0..1 */
class Gain(val label: String, val text: (Int) -> String, val bar: (Int) -> Float)

object JobGains {
    private fun km(v: Float) = "${Settings.speed(v).roundToInt()} ${Settings.speedLabel().lowercase()}"
    private fun pct(v: Float) = "${v.roundToInt()}%"
    private fun one(v: Float) = String.format(Locale.ITALY, "%.1f", v)

    fun of(job: String, track: Int): List<Gain> {
        val rule = JobRules.boats[job]
        val hull = Gain("Urti assorbiti", { l -> pct(9f * l) }, { l -> 0.09f * l + 0.05f })
        val motor = if (rule == null) emptyList() else listOf(
            Gain("Velocità massima", { l -> km(rule.topKmh(l)) }, { l -> rule.topKmh(l) / 150f }),
            Gain("Spinta", { l -> pct(100f * rule.thrustK(l) / rule.thrustK(0)) }, { l -> rule.thrustK(l) / 1.7f }))
        return when (job) {
            "taxi" -> when (track) {
                0 -> listOf(Gain("Velocità massima", { l -> km(Jobs.TAXI[0].items[l].value) }, { l -> Jobs.TAXI[0].items[l].value / 150f }))
                1 -> listOf(Gain("Mancia piena", { l -> pct(Jobs.TAXI[1].items[l].value) }, { l -> Jobs.TAXI[1].items[l].value / 45f }))
                else -> listOf(Gain("Urti assorbiti", { l -> pct(Jobs.TAXI[2].items[l].value) }, { l -> Jobs.TAXI[2].items[l].value / 100f + 0.05f }))
            }
            "polizia" -> when (track) {
                0 -> motor
                1 -> listOf(Gain("Pressione sul sospettato", { l -> pct(100f + 7f * l) }, { l -> (1f + 0.07f * l) / 1.45f }),
                    Gain("Distanza prima di perderlo", { l -> "${260 + 45 * l} m" }, { l -> (260f + 45f * l) / 520f }),
                    Gain("Portata del telelaser", { l -> "${130 + 18 * l} m" }, { l -> (130f + 18f * l) / 230f }))
                else -> listOf(hull)
            }
            "ambulanza" -> when (track) {
                0 -> motor
                1 -> listOf(Gain("Tenuta del paziente", { l -> pct(100f / (1f - 0.12f * l)) }, { l -> 1f / (1f - 0.12f * l) / 2.6f }))
                else -> listOf(Gain("Urti sul paziente", { l -> pct(100f - 10f * l) }, { l -> 1f - 0.1f * l }), hull)
            }
            "merci" -> when (track) {
                0 -> motor
                1 -> listOf(Gain("Portata", { l -> "${com.blazebaal.venice.core.Cargo.capacity(l).toInt()} kg" }, { l -> com.blazebaal.venice.core.Cargo.capacity(l) / 4600f }), Gain("Danni alla merce", { l -> pct(100f - 12f * l) }, { l -> 1f - 0.12f * l }))
                else -> listOf(hull)
            }
            "traghetto" -> when (track) {
                0 -> if (rule == null) emptyList() else listOf(Gain("Velocità a remi", { l -> "${one(rule.topKmh(l))} km/h" }, { l -> rule.topKmh(l) / 11f }),
                    Gain("Ritmo della vogata", { l -> "${one(60f / (2.05f - 0.06f * l))} al minuto" }, { l -> 1f / (2.05f - 0.06f * l) * 1.6f }),
                    Gain("Margine sul tempo", { l -> "${one(0.26f + 0.022f * l)} s" }, { l -> (0.26f + 0.022f * l) / 0.42f }))
                1 -> listOf(Gain("Scosse sopportate", { l -> pct(35f + 4f * l) }, { l -> (0.35f + 0.04f * l) / 0.6f }))
                else -> listOf(Gain("Urti assorbiti", { l -> pct(12f * l) }, { l -> 0.12f * l + 0.05f }))
            }
            "pesca" -> if (!FishData.loaded) emptyList() else when (track) {
                0 -> listOf(Gain("Attesa dell'abboccata", { l -> pct(100f - 8f * l) }, { l -> 1f - 0.08f * l }))
                1 -> listOf(Gain("Lancio", { l -> "${FishData.lv(FishData.cast, l).roundToInt()} m" }, { l -> FishData.lv(FishData.cast, l) / FishData.cast.last() * 0.95f }),
                    Gain("Tenuta della lenza", { l -> pct(100f * FishData.lv(FishData.line, l) / FishData.line[0]) }, { l -> FishData.lv(FishData.line, l) / FishData.line.last() * 0.95f }),
                    Gain("Recupero", { l -> "${one(FishData.lv(FishData.reel, l))} m/s" }, { l -> FishData.lv(FishData.reel, l) / FishData.reel.last() * 0.95f }),
                    Gain("Tempo per ferrare", { l -> "${one(FishData.lv(FishData.bite, l))} s" }, { l -> FishData.lv(FishData.bite, l) / FishData.bite.last() * 0.95f }))
                3 -> listOf(Gain("Attesa col segnale", { l -> pct(100f * FishData.lv(FishData.finder, l)) }, { l -> FishData.lv(FishData.finder, l) }),
                    Gain("Pesci sullo schermo", { l -> if (l == 0) "nessuno" else "${(60f / (3.4f - 0.42f * l)).roundToInt()} al minuto" }, { l -> if (l == 0) 0.02f else 1.25f / (3.4f - 0.42f * l) }))
                else -> listOf(Gain("Stiva", { l -> "${FishData.lv(FishData.hold, l).roundToInt()} kg" }, { l -> FishData.lv(FishData.hold, l) / FishData.hold.last() * 0.95f }),
                    Gain("Ghiaccio", { l -> "${one(FishData.lv(FishData.ice, l))} ore" }, { l -> FishData.lv(FishData.ice, l) / FishData.ice.last() * 0.95f }))
            }
            else -> emptyList()
        } + Gain("Paga", { l -> if (job == "pesca") "+${one(100f * com.blazebaal.venice.core.Fishing.BONUS * l)}%" else "+${3 * l}%" }, { l -> 0.05f + 0.03f * l * 5f })
    }
}
