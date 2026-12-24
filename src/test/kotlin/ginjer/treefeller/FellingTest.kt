package ginjer.treefeller

import java.io.DataInputStream
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** a small world out of a map: block names as the game writes them, `placed` holds the logs a player put down */
private class Toy(val blocks: HashMap<Pos, String> = HashMap(), val placed: HashSet<Pos> = HashSet(), val mapLeaves: Boolean = false) : Grid {
    fun put(x: Int, y: Int, z: Int, b: String) { blocks[Pos(x, y, z)] = b }
    private fun name(p: Pos) = blocks[p]?.substringBefore('[')?.removePrefix("minecraft:")
    private fun log(n: String?) = n != null && (n.endsWith("_wood") || n.endsWith("_log"))
    override fun wood(p: Pos) = name(p).let { if ( !log(it) || p in placed ) null else it!!.removePrefix("stripped_").removeSuffix("_log").removeSuffix("_wood") }
    override fun ofMap(p: Pos) = mapLeaves && holds(p) && p !in placed
    override fun holds(p: Pos) = log(name(p))
    override fun leaf(p: Pos): Leaf { val b = blocks[p] ?: return Leaf.NONE; return if ( "_leaves" !in b ) Leaf.NONE else if ( "persistent=true" in b && !mapLeaves ) Leaf.PLACED else Leaf.NATURAL }
    override fun ground(p: Pos) = name(p).let { it == "dirt" || it == "stone" }
    override fun built(p: Pos) = name(p).let { it != null && ("planks" in it || "stairs" in it || "glass" in it) }

    fun floor(r: Int = 40) { for ( x in -r..r ) for ( z in -r..r ) for ( y in -3..-1 ) putIfAbsent(x, y, z, "dirt") }
    fun putIfAbsent(x: Int, y: Int, z: Int, b: String) { blocks.putIfAbsent(Pos(x, y, z), b) }
    /** plant a shape the way the map does: wood over leaves, leaves only into the air */
    fun plant(s: Shape, x: Int, z: Int): HashSet<Pos> {
        val wood = HashSet<Pos>()
        for ( (p, b) in s.blocks ) {
            val at = Pos(p.x + x, p.y, p.z + z); val old = blocks[at]
            if ( "_leaves" in b ) { if ( old == null ) blocks[at] = b } else if ( !log(old?.substringBefore('[')) ) { blocks[at] = b; wood.add(at) }
        }
        return wood
    }
    fun fell(from: Pos, lim: Limits = LIM): Cut? {
        val c = Felling.find(this, from, lim).cut ?: return null
        blocks.remove(from); c.wood.forEach { blocks.remove(it) }; Felling.loose(this, c.leaves).forEach { blocks.remove(it) }
        return c
    }
}
private class Shape(val species: String, val blocks: List<Pair<Pos, String>>) {
    val wood get() = blocks.filter { "_leaves" !in it.second }
    val leaves get() = blocks.filter { "_leaves" in it.second }
    /** where a player would cut: the wood nearest to the middle, one block up */
    val cut get() = wood.map { it.first }.filter { it.y in 0..1 }.minBy { it.x * it.x + it.z * it.z - it.y }
    val kinds get() = wood.map { it.second.removePrefix("minecraft:").removePrefix("stripped_") }.toSet()
}
private val LIM = Limits()

class FellingTest {
    /** every shape of every custom tree: 23 of the AOD map, 23 of the Imperial Age map, 8 of the resource island and galleon sea (tools/flora.py, imperial_trees.py and voxels.py of ginjer-worldgen) */
    private val shapes: List<Shape> = DataInputStream(GZIPInputStream(FellingTest::class.java.getResourceAsStream("/trees.bin.gz")!!).buffered()).use { i ->
        val pal = Array(i.readUnsignedShort()) { i.readUTF() }; val out = ArrayList<Shape>()
        repeat(i.readUnsignedShort()) { val n = i.readUTF(); repeat(i.readUnsignedShort()) { out.add(Shape(n, List(i.readInt()) { val p = i.readInt(); Pos((p and 255) - 64, (p ushr 16) - 64, ((p shr 8) and 255) - 64) to pal[i.readUnsignedShort()] })) } }
        out
    }
    private fun map(s: Shape) = s.species.startsWith("island_") || s.species.startsWith("imperial_")

    @Test fun positionsPack() { for ( v in listOf(intArrayOf(0, 0, 0), intArrayOf(-1, -64, -1), intArrayOf(14399, 319, -30000000), intArrayOf(-29999999, 2000, 12591)) ) { val p = Pos(v[0], v[1], v[2]); assertEquals(v.toList(), listOf(p.x, p.y, p.z)) } }

    @Test fun everyTreeIsRememberedBlockByBlock() {
        var most = 0
        for ( s in shapes ) {
            val at = Pos(-7205, 71, 12030); val foot = Pos(-7204, 72, 12031)
            val was = s.blocks.map { (p, b) -> Pos(p.x + at.x, p.y + at.y, p.z + at.z) to b }
            val bytes = Memory.write(foot, was); most = maxOf(most, bytes.size)
            assertEquals(was, Memory.read(foot, bytes), s.species)
        }
        assertTrue(most < 4096, "a remembered tree takes $most bytes")
        assertNull(Memory.read(Pos(0, 0, 0), byteArrayOf(1, 2, 3)))
    }

    @Test fun onlyAWholeTreeIsReplanted() {
        val s = shapes.first { it.species == "oak" }; val t = Toy(); t.plant(s, 0, 0); t.floor()
        assertTrue(Felling.known(t, s.cut, s.wood.map { it.first }, s.leaves.map { it.first }, LIM).cut!!.whole)
        val high = s.wood.map { it.first }.maxBy { it.y }
        assertTrue(!Felling.known(t, high, s.wood.map { it.first }, s.leaves.map { it.first }, LIM).cut!!.whole)
    }

    @Test fun everyKnownTreeComesDownWhole() {
        assertTrue(shapes.map { it.species }.toSet().size >= 54)
        for ( s in shapes ) {
            val t = Toy(mapLeaves = map(s)); t.plant(s, 0, 0); t.floor()
            val c = assertNotNull(Felling.known(t, s.cut, s.wood.map { it.first }, s.leaves.map { it.first }, LIM).cut, s.species)
            assertEquals(s.wood.size - 1, c.wood.size, s.species)
            t.blocks.remove(s.cut); c.wood.forEach { t.blocks.remove(it) }
            assertEquals(s.leaves.map { it.first }.toSet(), Felling.loose(t, c.leaves).toSet(), "${s.species}: leaves left hanging")
        }
    }

    /** without a plugin that knows them. Trees of two woods (the red-topped Scots pine), bare ones and palms whose fronds the game counts as placed need that plugin */
    @Test fun treesAreFoundFromTheirBlocks() {
        for ( s in shapes ) {
            val t = Toy(mapLeaves = map(s)); val wood = t.plant(s, 0, 0); t.floor()
            val c = Felling.find(t, s.cut, LIM).cut
            if ( s.leaves.isEmpty() || !map(s) && s.leaves.count { "persistent=false" in it.second } < 20 && c == null ) { assertNull(c, s.species); continue }
            if ( s.kinds.size > 1 && !map(s) ) continue
            assertNotNull(c, s.species)
            assertEquals(wood - s.cut, c.wood.toSet(), "${s.species}: wood left standing")
            assertTrue(c.wood.all { it in wood })
            val left = s.leaves.count { it.first !in c.leaves }
            if ( !map(s) ) assertEquals(s.leaves.count { "persistent=true" in it.second }, left, "${s.species}: leaves missed")
        }
    }

    @Test fun aNeighbourWithTouchingBranchesStays() {
        for ( name in listOf("oak", "beech", "cedar", "great_oak", "birch", "spruce", "umbrella_pine", "thorn", "imperial_old_oak", "imperial_cedar", "imperial_fir", "island_oak") ) for ( gap in listOf(7, 9, 11) ) {
            val (a, b) = shapes.filter { it.species == name }.take(2)
            val t = Toy(mapLeaves = map(a)); val mine = t.plant(a, 0, 0); val other = t.plant(b, gap, 0); t.floor()
            t.fell(a.cut)
            val gone = other.count { it !in t.blocks }
            assertTrue(gone <= other.size / 5, "$name at $gap: $gone of ${other.size} blocks of the neighbour fell")
            assertTrue(mine.count { it in t.blocks } <= mine.size / 5, "$name at $gap: ${mine.count { it in t.blocks }} of ${mine.size} stayed up")
            // the neighbour keeps every leaf that its own wood holds
            assertTrue(t.blocks.keys.filter { t.leaf(it) != Leaf.NONE }.size > b.leaves.size / 2, "$name at $gap: the neighbour lost its crown")
        }
    }

    /** on a map, where wood of two kinds may be one tree */
    @Test fun aNeighbourOfAnotherKindStays() {
        var both = 0; var close = 0
        for ( (x, y) in listOf("oak" to "beech", "beech" to "oak", "scots_pine" to "oak", "cork_oak" to "holm_oak", "olive" to "cork_oak", "birch" to "fir", "cork_oak" to "cork_oak") ) for ( gap in listOf(5, 6, 8, 10) ) for ( k in 0..5 ) {
            val a = shapes.filter { it.species == "imperial_$x" }[k]; val b = shapes.filter { it.species == "imperial_$y" }[(k + 1) % 6]
            val t = Toy(mapLeaves = true); val mine = t.plant(a, 0, 0); val other = t.plant(b, gap, 0) ; mine.removeAll(other); t.floor()
            t.fell(a.cut)
            val gone = other.count { it !in t.blocks }; val up = mine.count { it in t.blocks }
            // trunks 5 blocks apart with roots grown into each other: now and then both come down (README, limits)
            if ( gap == 5 ) { close++; if ( gone > other.size / 4 ) { both++; continue } }
            assertTrue(gone <= other.size / 4, "$x beside $y at $gap: $gone of ${other.size} blocks of the neighbour fell")
            assertTrue(up <= mine.size / 4, "$x beside $y at $gap: $up of ${mine.size} stayed up")
        }
        assertTrue(both <= close / 20, "$both of $close pairs at 5 blocks fell together")
    }

    @Test fun aHighCutTakesOnlyWhatIsAboveIt() {
        val s = shapes.first { it.species == "beech" }; val t = Toy(); t.plant(s, 0, 0); t.floor()
        val from = s.wood.map { it.first }.filter { it.y == 7 }.minBy { it.x * it.x + it.z * it.z }
        val c = assertNotNull(Felling.find(t, from, LIM).cut)
        assertTrue(c.wood.isNotEmpty() && c.wood.all { it.y >= 7 })
    }

    private fun trunk(t: Toy, h: Int, kind: String = "oak_log") { for ( y in 0 until h ) t.put(0, y, 0, kind); for ( x in -2..2 ) for ( z in -2..2 ) for ( y in h - 2..h + 1 ) t.putIfAbsent(x, y, z, "oak_leaves[distance=2,persistent=false]"); t.floor() }

    @Test fun aHouseIsNoTree() {
        val cabin = Toy(); for ( x in 0..6 ) for ( z in 0..6 ) for ( y in 0..4 ) if ( x == 0 || z == 0 || x == 6 || z == 6 ) cabin.put(x, y, z, "oak_log"); cabin.floor()
        assertEquals(No.NOT_A_TREE, Felling.find(cabin, Pos(0, 0, 0), LIM).no)                        // no leaves
        val hedge = Toy(); for ( y in 0..4 ) hedge.put(0, y, 0, "oak_log"); for ( x in 1..5 ) for ( y in 0..4 ) hedge.put(x, y, 0, "oak_leaves[persistent=true]"); hedge.floor()
        assertEquals(No.NOT_A_TREE, Felling.find(hedge, Pos(0, 0, 0), LIM).no)                        // only leaves that were placed
        val hut = Toy(); trunk(hut, 7); hut.put(1, 2, 0, "oak_planks")
        assertEquals(No.BUILDING, Felling.find(hut, Pos(0, 0, 0), LIM).no)                            // something is built onto the tree
    }

    @Test fun placedLogsStayAndDoNotStartATree() {
        val t = Toy(); trunk(t, 7); for ( x in 1..4 ) { t.put(x, 0, 0, "oak_log"); t.placed.add(Pos(x, 0, 0)) }
        assertEquals(No.NOT_A_TREE, Felling.find(t, Pos(1, 0, 0), LIM).no)
        t.fell(Pos(0, 0, 0)); for ( x in 1..4 ) assertTrue(Pos(x, 0, 0) in t.blocks)
        assertTrue(Pos(0, 6, 0) !in t.blocks)
    }

    @Test fun aLogForestHasAnEnd() {
        val t = Toy(); for ( x in -30..30 ) for ( z in -30..30 ) for ( y in 0..3 ) t.put(x, y, z, "oak_log"); t.floor()
        assertEquals(No.TOO_BIG, Felling.find(t, Pos(0, 0, 0), LIM).no)
        val tall = Toy(); trunk(tall, 30); assertEquals(No.TOO_BIG, Felling.find(tall, Pos(0, 0, 0), Limits(maxWood = 20)).no)
    }

    @Test fun placedLeavesAreLeftAlone() {
        val t = Toy(); trunk(t, 7); t.put(3, 6, 0, "oak_leaves[persistent=true]")
        t.fell(Pos(0, 1, 0)); assertTrue(Pos(3, 6, 0) in t.blocks); assertEquals(1, t.blocks.keys.count { t.leaf(it) != Leaf.NONE })
    }
}
