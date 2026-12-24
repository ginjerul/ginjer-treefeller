package ginjer.treefeller

import org.bukkit.Chunk
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Tag
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.data.type.Leaves
import org.bukkit.persistence.PersistentDataType

/** the logs players put down, kept in the chunk itself, so a log cabin never counts as a tree */
internal class PlacedLogs(private val key: NamespacedKey) {
    private fun pack(b: Block) = (b.y + 2048 shl 8) or (b.x and 15 shl 4) or (b.z and 15)
    fun of(c: Chunk): Set<Int> = c.persistentDataContainer.get(key, PersistentDataType.INTEGER_ARRAY)?.toHashSet() ?: emptySet()
    fun has(b: Block): Boolean = c(b, of(b.chunk))
    fun c(b: Block, s: Set<Int>): Boolean = s.isNotEmpty() && pack(b) in s

    fun set(b: Block, placed: Boolean) {
        val pdc = b.chunk.persistentDataContainer; val old = pdc.get(key, PersistentDataType.INTEGER_ARRAY); val p = pack(b)
        if ( placed ) { if ( old == null || p !in old ) pdc.set(key, PersistentDataType.INTEGER_ARRAY, (old ?: IntArray(0)) + p) }
        else if ( old != null && p in old ) { val n = old.filter { it != p }; if ( n.isEmpty() ) pdc.remove(key) else pdc.set(key, PersistentDataType.INTEGER_ARRAY, n.toIntArray()) }
    }
}

/** a world as Felling sees it. Made anew for every question: it remembers the placed logs of the chunks it looked at */
internal class WorldGrid(private val w: World, private val placed: PlacedLogs, private val sources: List<TreeSource>) : Grid {
    private val marks = HashMap<Long, Set<Int>?>()
    private fun at(p: Pos): Block? {
        if ( p.y < w.minHeight || p.y >= w.maxHeight ) return null
        val k = (p.x shr 4).toLong() shl 32 or ((p.z shr 4).toLong() and 0xFFFFFFFFL)
        if ( k !in marks ) marks[k] = if ( w.isChunkLoaded(p.x shr 4, p.z shr 4) ) placed.of(w.getChunkAt(p.x shr 4, p.z shr 4)) else null
        return if ( marks[k] == null ) null else w.getBlockAt(p.x, p.y, p.z)
    }
    private fun mark(p: Pos, b: Block) = placed.c(b, marks[(p.x shr 4).toLong() shl 32 or ((p.z shr 4).toLong() and 0xFFFFFFFFL)] ?: emptySet())

    override fun wood(p: Pos): String? { val b = at(p) ?: return null; val k = kindOf(b.type) ?: return null; return if ( mark(p, b) ) null else k }
    override fun ofMap(p: Pos): Boolean = at(p) != null && sources.any { it.grewHere(w, p.x, p.y, p.z) }
    override fun holds(p: Pos): Boolean = at(p)?.type?.let { Tag.LOGS.isTagged(it) } ?: false
    override fun leaf(p: Pos): Leaf {
        val b = at(p) ?: return Leaf.NONE; val t = b.type
        if ( t in FUNGUS ) return Leaf.NATURAL
        if ( !Tag.LEAVES.isTagged(t) ) return Leaf.NONE
        val d = b.blockData as? Leaves ?: return Leaf.NATURAL
        return if ( !d.isPersistent || sources.any { it.grewHere(w, p.x, p.y, p.z) } ) Leaf.NATURAL else Leaf.PLACED
    }
    override fun ground(p: Pos): Boolean { val t = at(p)?.type ?: return false; return t.isSolid && isNature(t) && !Tag.LOGS.isTagged(t) && !Tag.LEAVES.isTagged(t) && t !in FUNGUS }
    override fun built(p: Pos): Boolean { val t = at(p)?.type ?: return false; return t.isSolid && !isNature(t) }

    companion object {
        private val FUNGUS = setOf(Material.NETHER_WART_BLOCK, Material.WARPED_WART_BLOCK, Material.SHROOMLIGHT)
        // solid blocks that stand next to trees without anybody having built there
        private val NATURE = setOf(Material.GRAVEL, Material.CLAY, Material.SNOW_BLOCK, Material.POWDER_SNOW, Material.ICE, Material.PACKED_ICE, Material.BLUE_ICE, Material.SANDSTONE, Material.RED_SANDSTONE, Material.COBBLESTONE, Material.MOSSY_COBBLESTONE,
            Material.CALCITE, Material.DRIPSTONE_BLOCK, Material.MAGMA_BLOCK, Material.OBSIDIAN, Material.BEDROCK, Material.SOUL_SAND, Material.SOUL_SOIL, Material.CRIMSON_NYLIUM, Material.WARPED_NYLIUM, Material.BLACKSTONE, Material.BASALT, Material.END_STONE,
            Material.CACTUS, Material.BAMBOO, Material.PUMPKIN, Material.MELON, Material.BEE_NEST, Material.COCOA, Material.BROWN_MUSHROOM_BLOCK, Material.RED_MUSHROOM_BLOCK, Material.MUSHROOM_STEM, Material.MANGROVE_ROOTS, Material.MUDDY_MANGROVE_ROOTS,
            Material.SHROOMLIGHT, Material.CREAKING_HEART, Material.RESIN_BLOCK, Material.MOSS_BLOCK, Material.PALE_MOSS_BLOCK, Material.DIRT_PATH, Material.FARMLAND, Material.POINTED_DRIPSTONE, Material.SMOOTH_SANDSTONE)
        private val TAGS = listOf(Tag.LOGS, Tag.LEAVES, Tag.SAND, Tag.BASE_STONE_OVERWORLD, Tag.BASE_STONE_NETHER, Tag.TERRACOTTA, Tag.WART_BLOCKS, Tag.ICE, Tag.SNOW, Tag.CORAL_BLOCKS)
        // since 26.1 the game's dirt tag is plain dirt only: grass, podzol, mud and moss are named here
        private val SOIL = setOf(Material.GRASS_BLOCK, Material.PODZOL, Material.MYCELIUM, Material.MUD, Material.MUDDY_MANGROVE_ROOTS, Material.MOSS_BLOCK, Material.PALE_MOSS_BLOCK)
        /** ground a sapling grows on */
        fun isSoil(t: Material): Boolean = t in SOIL || Tag.DIRT.isTagged(t)
        private val known = HashMap<Material, Boolean>()
        fun isNature(t: Material): Boolean = known.getOrPut(t) { t in NATURE || isSoil(t) || TAGS.any { it.isTagged(t) } || t.name.endsWith("_ORE") }

        /** the kind of a log or wood block, stripped or not: "oak", "pale_oak" ... */
        fun kindOf(t: Material): String? = if ( !Tag.LOGS.isTagged(t) ) null else t.key.key.removePrefix("stripped_").removeSuffix("_log").removeSuffix("_wood").removeSuffix("_stem").removeSuffix("_hyphae")
    }
}
