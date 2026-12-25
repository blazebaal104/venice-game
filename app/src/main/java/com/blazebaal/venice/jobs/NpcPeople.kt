// Who is aboard the boats of the traffic: one person for each, the same from far and near, the same before, during and after the police
// stop him, and the same on every phone of the room (the boats' numbers are shared, everything else follows from them and the day).
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.*
import java.util.Calendar

object NpcPeople {
    private val c = Calendar.getInstance(); val year = c.get(Calendar.YEAR); val month = c.get(Calendar.MONTH) + 1; private val day = c.get(Calendar.DAY_OF_YEAR)
    private val OFFICERS by lazy { Presets.all.filter { it.canClothes }.map { it.id } }
    private val people = HashMap<Int, Citizen>(); private val looks = HashMap<Int, Array<String?>>(); private val paints = HashMap<Int, Array<IntArray?>>()
    fun of(id: Int, hp: Int, len: Float): Citizen = people.getOrPut(id) { if (people.size > 500) { people.clear(); looks.clear(); paints.clear() }; Citizens.of(id * 7919L xor (year * 400L + day) * 104729L, hp, len, year, month, com.blazebaal.venice.render.DayCycle.night > 0.5f) }
    /** the code of person [i] aboard (0 at the wheel): what core/Casting dresses him in */
    fun look(id: Int, c: Citizen, i: Int, police: Boolean = false): String { val l = looks.getOrPut(id) { arrayOfNulls(8) }; return l[i and 7] ?: Casting.look(c, i, year, month, com.blazebaal.venice.ui.Settings.simple).let { if (police) JobRules.uniforms["polizia"]?.on(if (Presets.byId(it.preset).canClothes) it else it.copy(preset = OFFICERS[Math.floorMod(id * 7 + i, OFFICERS.size)])) ?: it else it }.encode().also { l[i and 7] = it } }
    /** shirt, trousers, skin, hair of the simple figure far away: his own colours */
    fun paint(id: Int, c: Citizen, i: Int, police: Boolean = false): IntArray { val l = paints.getOrPut(id) { arrayOfNulls(8) }; return l[i and 7] ?: Look.decode(look(id, c, i, police)).let { k -> val P = LookPalette; fun cl(n: Int, d: Int) = P.cloth.getOrNull(n)?.and(0xffffff) ?: d
        val f = if (k.skin >= 0f) P.skinAt(k.skin) else null; intArrayOf(cl(k.top, 0x3B5B92), cl(k.bottom, 0x1F2A44), if (f == null) 0xC68F6E else ((f[0] * 255).toInt() shl 16) or ((f[1] * 255).toInt() shl 8) or (f[2] * 255).toInt(), P.hair.getOrNull(k.hair)?.and(0xffffff) ?: 0x2A1D16) }.also { l[i and 7] = it } }
}
