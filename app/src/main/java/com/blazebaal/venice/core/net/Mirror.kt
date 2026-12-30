// A thing of the game as it is now, whole, for a friend's phone: its fields one after the other, whatever they are (numbers, words, lists, other things of the game), and back into
// the same thing over there. Both phones have the same build, so the fields are the same; a mark of the classes at the head refuses any other. Only the game's own classes are ever made
// (what comes from the air can't ask for others). Not sent: the map, ways being planned, functions, long ways ([SKIP], [EMPTY]); what is made anew gets [given] for them. Used by jobs/CrewLink.
package com.blazebaal.venice.core.net

import java.io.*
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import java.util.zip.Deflater
import java.util.zip.Inflater

class Mirror(private val given: List<Any> = emptyList()) {
    companion object {
    /** only their numbers: what they keep about the walls round them is each phone's own */ private val LEAN = setOf("Boat", "Pilot"); private const val PKG = "com.blazebaal.venice."; private val SKIP = setOf("WorldMap", "RoutePlanner", "MapData", "BoatCatalog"); /** lists every phone has for itself */ private val EMPTY = setOf("points", "places"); private const val MOST = 60_000
        private const val NULL = 0; private const val AGAIN = 1; private const val OBJ = 2; private const val STR = 3; private const val ENUM = 4; private const val LIST = 5; private const val MAP = 6; private const val SET = 7; private const val FLOATS = 8; private const val INTS = 9; private const val BOOLS = 10
        private const val INT = 11; private const val FLOAT = 12; private const val BOOL = 13; private const val LONG = 14; private const val DOUBLE = 15; private const val PAIR = 16; private const val TRIPLE = 17; private const val OBJS = 18; private const val LONGS = 19; private const val DICE = 20
        private val known = java.util.concurrent.ConcurrentHashMap<Class<*>, Array<Field>>()
        private fun may(c: Class<*>) = c.name.startsWith(PKG + "core.")
        fun fields(c: Class<*>): Array<Field> = known.getOrPut(c) { val l = ArrayList<Field>(); var k: Class<*>? = c; while (k != null && k != Any::class.java) { l.addAll(k.declaredFields.filter { !Modifier.isStatic(it.modifiers) && !Modifier.isTransient(it.modifiers) && !skipped(it) && (it.type.isPrimitive || k!!.simpleName !in LEAN) }.sortedBy { it.name }); k = k.superclass }; l.forEach { it.isAccessible = true }; l.toTypedArray() }
        private fun skipped(f: Field): Boolean { val t = f.type; return t.simpleName in SKIP || t.name.startsWith("kotlin.jvm.functions") || t.name.startsWith("java.util.concurrent") || Thread::class.java.isAssignableFrom(t) || t.name.startsWith("android.") }
        private val unsafe: Any? by lazy { try { val u = Class.forName("sun.misc.Unsafe"); u.getDeclaredField("theUnsafe").also { it.isAccessible = true }.get(null) } catch (e: Throwable) { null } }
        private val make by lazy { unsafe?.javaClass?.getMethod("allocateInstance", Class::class.java) }
        fun pack(b: ByteArray): ByteArray { val d = Deflater(Deflater.BEST_SPEED); d.setInput(b); d.finish(); val o = ByteArrayOutputStream(b.size / 2 + 16); val t = ByteArray(2048); while (!d.finished()) o.write(t, 0, d.deflate(t)); d.end(); return o.toByteArray() }
        fun unpack(b: ByteArray): ByteArray { val i = Inflater(); i.setInput(b); val o = ByteArrayOutputStream(b.size * 3); val t = ByteArray(4096); while (!i.finished()) { val n = i.inflate(t); if (n == 0 && (i.needsInput() || i.needsDictionary())) throw IOException("cut"); o.write(t, 0, n); if (o.size() > MOST) throw IOException("too much") }; i.end(); return o.toByteArray() }
    }
    // ---- out
    fun write(v: Any?): ByteArray { val b = ByteArrayOutputStream(2048); val o = DataOutputStream(b); put(o, v, IdentityHashMap(), HashMap()); return b.toByteArray() }
    private fun put(o: DataOutputStream, v: Any?, seen: IdentityHashMap<Any, Int>, names: HashMap<Class<*>, Int>) {
        fun cls(c: Class<*>) { val n = names[c]; if (n != null) o.writeShort(n) else { names[c] = names.size; o.writeShort(names.size - 1); o.writeUTF(c.name.removePrefix(PKG)); if (!c.isEnum) o.writeShort(fields(c).fold(7) { h, f -> h * 31 + f.name.hashCode() } and 0xffff) } }
        when (v) {
            null -> o.writeByte(NULL); is Int -> { o.writeByte(INT); o.writeInt(v) }; is Float -> { o.writeByte(FLOAT); o.writeFloat(v) }; is Boolean -> { o.writeByte(BOOL); o.writeBoolean(v) }; is Long -> { o.writeByte(LONG); o.writeLong(v) }; is Double -> { o.writeByte(DOUBLE); o.writeDouble(v) }
            is String -> { o.writeByte(STR); o.writeUTF(v.take(2000)) }; is Enum<*> -> { o.writeByte(ENUM); cls(v.declaringJavaClass); o.writeByte(v.ordinal) }
            is FloatArray -> if (v.size > 160) o.writeByte(NULL) else { o.writeByte(FLOATS); o.writeShort(v.size); for (x in v) o.writeFloat(x) }
            is IntArray -> { o.writeByte(INTS); o.writeShort(min(v.size, 200)); for (i in 0 until min(v.size, 200)) o.writeInt(v[i]) }; is BooleanArray -> { o.writeByte(BOOLS); o.writeShort(v.size); for (x in v) o.writeBoolean(x) }; is LongArray -> { o.writeByte(LONGS); o.writeShort(min(v.size, 100)); for (i in 0 until min(v.size, 100)) o.writeLong(v[i]) }
            is java.util.Random -> o.writeByte(DICE); is Pair<*, *> -> { o.writeByte(PAIR); put(o, v.first, seen, names); put(o, v.second, seen, names) }; is Triple<*, *, *> -> { o.writeByte(TRIPLE); put(o, v.first, seen, names); put(o, v.second, seen, names); put(o, v.third, seen, names) }
            is List<*> -> { o.writeByte(LIST); val l = v.toList().let { if (it.size > 160) it.takeLast(160) else it }; o.writeShort(l.size); for (x in l) put(o, x, seen, names) }; is Set<*> -> { o.writeByte(SET); val l = v.toList().take(160); o.writeShort(l.size); for (x in l) put(o, x, seen, names) }
            is Map<*, *> -> { o.writeByte(MAP); val l = v.entries.toList().take(160); o.writeShort(l.size); for (x in l) { put(o, x.key, seen, names); put(o, x.value, seen, names) } }; is Array<*> -> { o.writeByte(OBJS); o.writeUTF(v.javaClass.componentType!!.name); o.writeShort(v.size); for (x in v) put(o, x, seen, names) }
            else -> { val c = v.javaClass; val at = seen[v]; if (at != null) { o.writeByte(AGAIN); o.writeShort(at) } else if (!may(c) || c.simpleName in SKIP) o.writeByte(NULL) else { seen[v] = seen.size; o.writeByte(OBJ); cls(c)
                for (f in fields(c)) when (f.type) { java.lang.Float.TYPE -> o.writeFloat(f.getFloat(v)); Integer.TYPE -> o.writeInt(f.getInt(v)); java.lang.Boolean.TYPE -> o.writeBoolean(f.getBoolean(v)); java.lang.Long.TYPE -> o.writeLong(f.getLong(v)); java.lang.Double.TYPE -> o.writeDouble(f.getDouble(v)); else -> put(o, if (f.name in EMPTY) null else f.get(v), seen, names) } } }
        }
    }
    // ---- in
    /** into [old] when it is the same kind of thing (whoever holds it goes on holding the same), else anew */
    fun read(b: ByteArray, old: Any? = null): Any? = get(DataInputStream(ByteArrayInputStream(b)), old, ArrayList(), ArrayList())
    private fun get(d: DataInputStream, old: Any?, seen: ArrayList<Any>, names: ArrayList<Class<*>>): Any? {
        fun cls(enum: Boolean): Class<*> { val n = d.readUnsignedShort(); if (n < names.size) return names[n]; val c = Class.forName(PKG + d.readUTF(), false, Mirror::class.java.classLoader); if (!may(c) || enum != c.isEnum) throw IOException("not ours: ${c.name}"); names.add(c); if (!enum && d.readUnsignedShort() != fields(c).fold(7) { h, f -> h * 31 + f.name.hashCode() } and 0xffff) throw IOException("another build: ${c.name}"); return c }
        return when (val t = d.readUnsignedByte()) {
            NULL -> null; INT -> d.readInt(); FLOAT -> d.readFloat(); BOOL -> d.readBoolean(); LONG -> d.readLong(); DOUBLE -> d.readDouble(); STR -> d.readUTF(); ENUM -> { val c = cls(true); c.enumConstants!!.getOrNull(d.readUnsignedByte()) ?: throw IOException("enum") }
            FLOATS -> { val n = d.readUnsignedShort(); val a = (old as? FloatArray)?.takeIf { it.size == n } ?: FloatArray(n); for (i in 0 until n) a[i] = d.readFloat(); a }
            INTS -> IntArray(d.readUnsignedShort()) { d.readInt() }; BOOLS -> BooleanArray(d.readUnsignedShort()) { d.readBoolean() }; LONGS -> LongArray(d.readUnsignedShort()) { d.readLong() }; DICE -> old as? java.util.Random ?: java.util.Random(1)
            PAIR -> Pair(get(d, null, seen, names), get(d, null, seen, names)); TRIPLE -> Triple(get(d, null, seen, names), get(d, null, seen, names), get(d, null, seen, names))
            LIST -> { val n = d.readUnsignedShort(); val was = old as? List<*>; val l = ArrayList<Any?>(n); for (i in 0 until n) l.add(get(d, was?.getOrNull(i)?.takeIf { it !is FloatArray }, seen, names)); l }; SET -> { val n = d.readUnsignedShort(); val l = LinkedHashSet<Any?>(); repeat(n) { l.add(get(d, null, seen, names)) }; l }
            MAP -> { val n = d.readUnsignedShort(); val l = LinkedHashMap<Any?, Any?>(); repeat(n) { val k = get(d, null, seen, names); l[k] = get(d, null, seen, names) }; l }; OBJS -> { val name = d.readUTF(); val n = d.readUnsignedShort(); if (n > 512 || !(name == "java.lang.String" || name == "java.util.List" || name == "[F" || name == "[I" || name.startsWith(PKG + "core."))) throw IOException("array $name")
                @Suppress("UNCHECKED_CAST") val a = ((old as? Array<Any?>)?.takeIf { it.size == n } ?: java.lang.reflect.Array.newInstance(Class.forName(name, false, Mirror::class.java.classLoader), n)) as Array<Any?>; for (i in 0 until n) a[i] = get(d, a[i], seen, names); a }
            AGAIN -> seen[d.readUnsignedShort()]
            OBJ -> { val c = cls(false); val o = if (old != null && old.javaClass == c) old else made(c) ?: make!!.invoke(unsafe, c)!!; seen.add(o); val fresh = o !== old
                for (f in fields(c)) when (f.type) { java.lang.Float.TYPE -> f.setFloat(o, d.readFloat()); Integer.TYPE -> f.setInt(o, d.readInt()); java.lang.Boolean.TYPE -> f.setBoolean(o, d.readBoolean()); java.lang.Long.TYPE -> f.setLong(o, d.readLong()); java.lang.Double.TYPE -> f.setDouble(o, d.readDouble())
                    else -> { val was = f.get(o); val v = get(d, was, seen, names); if (f.name in EMPTY) { if (was == null) f.set(o, emptyList<Any>()) } else if (v !== was) f.set(o, if (v is ArrayList<*> && !f.type.isInstance(v)) kotlin.collections.ArrayDeque(v) else v) } }
                if (fresh) { var k: Class<*>? = c; while (k != null && k != Any::class.java) { for (f in k.declaredFields) if (!Modifier.isStatic(f.modifiers) && !f.type.isPrimitive && (skipped(f) || Modifier.isTransient(f.modifiers))) { f.isAccessible = true; given.firstOrNull { f.type.isInstance(it) }?.let { g -> f.set(o, g) } }; k = k.superclass } }
                o }
            else -> throw IOException("kind $t") }
    }
    private fun made(c: Class<*>): Any? = when (c) { com.blazebaal.venice.core.Boat::class.java -> com.blazebaal.venice.core.Boat(0f, 0f, 0f); com.blazebaal.venice.core.Pilot::class.java -> given.firstOrNull { it is com.blazebaal.venice.core.WorldMap }?.let { com.blazebaal.venice.core.Pilot(it as com.blazebaal.venice.core.WorldMap) }; else -> null }
    private fun min(a: Int, b: Int) = if (a < b) a else b
}
