/**
 * Which blocks belong to a tree. Nothing here knows about Bukkit: it asks a Grid what stands where, so it is tested with
 * the real tree shapes in the unit tests.
 */
package ginjer.treefeller

/** x, y, z in one number (26, 12 and 26 bits, like the game packs them) */
@JvmInline
public value class Pos(public val v: Long) {
    public constructor(x: Int, y: Int, z: Int) : this((x.toLong() and 0x3FFFFFF shl 38) or (z.toLong() and 0x3FFFFFF shl 12) or (y.toLong() and 0xFFF))
    public val x: Int get() = (v shr 38).toInt()
    public val y: Int get() = (v shl 52 shr 52).toInt()
    public val z: Int get() = (v shl 26 shr 38).toInt()
    override fun toString(): String = "($x, $y, $z)"
}

public enum class Leaf { NONE, NATURAL, PLACED }

public interface Grid {
    /** the kind of wood ("oak", "spruce" ...) of a log that grew here, or null. Logs a player placed are not wood */
    public fun wood(p: Pos): String?
    /** any log at all, also a placed one: it holds the leaves round it */
    public fun holds(p: Pos): Boolean
    /** leaves that grew or came with the map (NATURAL), or that somebody placed (PLACED): those are left alone */
    public fun leaf(p: Pos): Leaf
    /** soil or rock a trunk can stand on */
    public fun ground(p: Pos): Boolean
    /** a log the map itself was made with: a tree of a map may have wood of two kinds */
    public fun ofMap(p: Pos): Boolean = false
    /** something only a builder puts next to wood: planks, glass, a door ... */
    public fun built(p: Pos): Boolean
}

public class Limits(
    @JvmField public val maxWood: Int = 400,
    @JvmField public val maxLeaves: Int = 3000,
    @JvmField public val minLeaves: Int = 8,
    /** a cut this many blocks above the lowest wood still takes the whole tree; higher up only what is above it */
    @JvmField public val trunkHeight: Int = 4,
    @JvmField public val reach: Int = 20,
    @JvmField public val height: Int = 64
)

public enum class No { NOT_A_TREE, TOO_BIG, BUILDING }

/** `whole`: it was cut near the ground, nothing of the tree stays */
public class Cut(@JvmField public val wood: List<Pos>, @JvmField public val leaves: Set<Pos>, @JvmField public val whole: Boolean = false)
public class Found(@JvmField public val cut: Cut?, @JvmField public val no: No?)

public object Felling {
    private val SIX = arrayOf(intArrayOf(1, 0, 0), intArrayOf(-1, 0, 0), intArrayOf(0, 1, 0), intArrayOf(0, -1, 0), intArrayOf(0, 0, 1), intArrayOf(0, 0, -1))
    private val ROUND = (-1..1).flatMap { x -> (-1..1).flatMap { y -> (-1..1).map { z -> intArrayOf(x, y, z) } } }.filter { it.any { v -> v != 0 } }.toTypedArray()
    private fun Pos.to(d: IntArray) = Pos(x + d[0], y + d[1], z + d[2])
    private fun flat(a: Pos, b: Pos) = maxOf(Math.abs(a.x - b.x), Math.abs(a.z - b.z))

    private fun far(a: Pos, b: Pos) = (a.x - b.x) * (a.x - b.x) + (a.z - b.z) * (a.z - b.z)

    /** the tree a log belongs to, worked out from the blocks alone. `from` must still stand */
    public fun find(g: Grid, from: Pos, lim: Limits): Found {
        val kind = g.wood(from) ?: return Found(null, No.NOT_A_TREE)
        // all wood of this kind that hangs together; neighbours whose branches touch are in here too
        val map = g.ofMap(from)
        val all = LinkedHashSet<Pos>(); all.add(from)
        val q = ArrayDeque<Pos>(); q.add(from)
        while ( q.isNotEmpty() ) {
            val p = q.removeFirst()
            for ( d in ROUND ) {
                val n = p.to(d)
                if ( n in all || flat(n, from) > lim.reach || Math.abs(n.y - from.y) > lim.height || g.wood(n).let { it == null || it != kind && !(map && g.ofMap(n)) } ) continue
                if ( all.size >= lim.maxWood * 6 ) return Found(null, No.TOO_BIG)
                all.add(n); q.add(n)
            }
        }
        val own = mine(g, all, from)
        if ( own.size > lim.maxWood ) return Found(null, No.TOO_BIG)
        for ( p in own ) for ( d in SIX ) if ( g.built(p.to(d)) ) return Found(null, No.BUILDING)
        var steps = SIX; var leaves = leavesOf(g, own, lim)
        if ( leaves.size < lim.minLeaves ) { steps = ROUND; leaves = leavesOf(g, own, lim, steps) }          // palm fronds only touch at their corners
        if ( leaves.size < lim.minLeaves ) return Found(null, No.NOT_A_TREE)
        return Found(part(own, leaves, from, lim) { leavesOf(g, it, lim, steps) }, null)
    }

    /** the same for a tree somebody else knows block by block: what is left of it */
    public fun known(g: Grid, from: Pos, wood: Collection<Pos>, leaves: Collection<Pos>, lim: Limits): Found {
        val own = LinkedHashSet<Pos>(); own.add(from); own.addAll(wood)
        if ( own.size > lim.maxWood ) return Found(null, No.TOO_BIG)
        for ( p in own ) for ( d in SIX ) if ( g.built(p.to(d)) ) return Found(null, No.BUILDING)
        return Found(part(own, LinkedHashSet(leaves), from, lim) { w -> val near = leavesOf(g, w, lim); leaves.filterTo(LinkedHashSet()) { it in near } }, null)
    }

    /** of wood that hangs together, what belongs to the trunk of `from`: every trunk takes the wood nearest to it */
    private fun mine(g: Grid, all: Set<Pos>, from: Pos): Set<Pos> {
        val feet = all.filter { g.ground(Pos(it.x, it.y - 1, it.z)) }
        if ( feet.size < 2 ) return all
        // feet that meet close to the ground are roots of one trunk. The foot with the most wood standing over it is the middle of a tree: start there. A root that two trunks reach belongs to the nearer one,
        // and roots of another kind of wood only count close by (the cork oaks), else it is another tree
        val trunk = HashMap<Pos, Int>(); var trunks = 0; val middle = HashMap<Pos, Pos>()
        fun over(f: Pos): Int { var c = 0; for ( x in -1..1 ) for ( z in -1..1 ) for ( y in 3..7 ) if ( Pos(f.x + x, f.y + y, f.z + z) in all ) c++; return c }
        /** where the trunk over a foot stands: the foot itself may be the tip of a root */
        fun stem(f: Pos): Pos { var c = 0; var sx = 0; var sz = 0; for ( x in -2..2 ) for ( z in -2..2 ) for ( y in 2..4 ) if ( Pos(f.x + x, f.y + y, f.z + z) in all ) { c++; sx += x; sz += z }; return if ( c == 0 ) f else Pos(f.x + Math.round(sx / c.toFloat()), f.y, f.z + Math.round(sz / c.toFloat())) }
        for ( f in feet.sortedByDescending { over(it) } ) {
            if ( f in trunk ) continue
            val m = stem(f)
            val id = trunks++; val seen = hashSetOf(f); val q = ArrayDeque<Pos>(); q.add(f); trunk[f] = id; middle[f] = m
            while ( q.isNotEmpty() ) {
                val p = q.removeFirst()
                for ( d in ROUND ) {
                    val n = p.to(d)
                    if ( n !in all || n in seen || flat(n, m) > (if ( g.wood(n) == g.wood(f) ) 6 else 4) || n.y - f.y !in -3..2 ) continue
                    seen.add(n); q.add(n)
                }
            }
            for ( o in feet ) if ( o in seen && (o !in trunk || far(o, m) < far(o, middle.getValue(o))) ) { trunk[o] = id; middle[o] = m }
        }
        if ( trunks == 1 ) return all
        val owner = HashMap<Pos, Int>(trunk); val dist = HashMap<Pos, Int>(); trunk.keys.forEach { dist[it] = 0 }
        // step by step outwards; going over into another kind of wood counts as five steps, so branches stay with their own kind
        var ring = 0; val rings = HashMap<Int, ArrayList<Pos>>(); rings[0] = ArrayList(trunk.keys)
        while ( rings.isNotEmpty() ) {
            for ( p in rings.remove(ring) ?: emptyList<Pos>() ) if ( dist[p] == ring ) for ( d in ROUND ) {
                val n = p.to(d); if ( n !in all ) continue
                val c = ring + if ( g.wood(n) == g.wood(p) ) 1 else 5
                if ( c < (dist[n] ?: Int.MAX_VALUE) ) { dist[n] = c; owner[n] = owner.getValue(p); rings.getOrPut(c) { ArrayList() }.add(n) }
            }
            ring++
        }
        val id = owner.getValue(from)
        return all.filterTo(LinkedHashSet()) { owner[it] == id }
    }

    private inline fun part(own: Set<Pos>, leaves: Set<Pos>, from: Pos, lim: Limits, leavesOf: (Set<Pos>) -> Set<Pos>): Cut {
        val low = own.minOf { it.y }
        val order = compareBy<Pos>({ it.y }, { (it.x - from.x) * (it.x - from.x) + (it.z - from.z) * (it.z - from.z) })
        if ( from.y - low <= lim.trunkHeight ) return Cut(own.filter { it != from }.sortedWith(order), leaves, true)
        // a cut high up: what is still joined to it above the cut
        val top = LinkedHashSet<Pos>(); top.add(from); val q = ArrayDeque<Pos>(); q.add(from)
        while ( q.isNotEmpty() ) { val p = q.removeFirst(); for ( d in ROUND ) { val n = p.to(d); if ( n.y >= from.y && n in own && top.add(n) ) q.add(n) } }
        return Cut(top.filter { it != from }.sortedWith(order), leavesOf(top))
    }

    /** leaves within the six steps from wood at which the game keeps them */
    private fun leavesOf(g: Grid, wood: Set<Pos>, lim: Limits, steps: Array<IntArray> = SIX): Set<Pos> {
        val out = LinkedHashSet<Pos>(); var front: Collection<Pos> = wood
        repeat(6) {
            val next = ArrayList<Pos>()
            for ( p in front ) for ( d in steps ) { val n = p.to(d); if ( n !in out && out.size < lim.maxLeaves && g.leaf(n) == Leaf.NATURAL ) { out.add(n); next.add(n) } }
            front = next
        }
        return out
    }

    /** once the wood is down: those of `leaves` that no other log holds */
    public fun loose(g: Grid, leaves: Set<Pos>): List<Pos> {
        val there = leaves.filterTo(LinkedHashSet()) { g.leaf(it) != Leaf.NONE }
        val area = HashSet<Pos>(there); var front: Collection<Pos> = there
        repeat(6) { val next = ArrayList<Pos>(); for ( p in front ) for ( d in SIX ) { val n = p.to(d); if ( n !in area && g.leaf(n) != Leaf.NONE ) { area.add(n); next.add(n) } }; front = next }
        val held = HashSet<Pos>(); front = area.filter { p -> SIX.any { g.holds(p.to(it)) } }; held.addAll(front)
        repeat(5) { val next = ArrayList<Pos>(); for ( p in front ) for ( d in SIX ) { val n = p.to(d); if ( n in area && held.add(n) ) next.add(n) }; front = next }
        return there.filter { it !in held }
    }
}
