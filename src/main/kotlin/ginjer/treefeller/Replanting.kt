/**
 * A sapling where the tree stood. A vanilla tree gets its own kind and grows the vanilla way. A tree of a map (GinjerWorldgen or
 * any TreeSource) is remembered in the chunk, and when its sapling grows the very same tree comes back instead of a vanilla one.
 */
package ginjer.treefeller

import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Tag
import org.bukkit.block.Block
import org.bukkit.block.BlockState
import org.bukkit.block.data.BlockData
import org.bukkit.block.data.Waterlogged
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.world.StructureGrowEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.java.JavaPlugin

internal class Replanting(private val plugin: JavaPlugin, private val placed: PlacedLogs) : Listener {
    private fun key(b: Block) = NamespacedKey(plugin, "tree_${b.x and 15}_${b.y}_${b.z and 15}")
    private fun pos(b: Block) = Pos(b.x, b.y, b.z)
    private fun forget(b: Block) { val pdc = b.chunk.persistentDataContainer; val k = key(b); if ( pdc.has(k) ) pdc.remove(k) }

    /** plant what grows back. `was` = every block of the tree before it fell; `custom` = a tree of the map */
    fun plant(p: Player, cut: Block, kind: String, was: List<Pair<Pos, String>>, custom: Boolean) {
        val w = cut.world
        val soil = { b: Block -> Tag.DIRT.isTagged(b.type) || custom && b.type.isSolid && WorldGrid.isNature(b.type) && !Tag.LOGS.isTagged(b.type) && !Tag.LEAVES.isTagged(b.type) }
        val logs = was.filter { isLog(it.second) }.map { it.first }
        val low = logs.filter { it.y in cut.y..cut.y + 1 && Math.abs(it.x - cut.x) <= 3 && Math.abs(it.z - cut.z) <= 3 }
        if ( low.isEmpty() ) return
        val mx = low.sumOf { it.x }.toDouble() / low.size; val mz = low.sumOf { it.z }.toDouble() / low.size
        val spots = logs.filter { it.y in cut.y - 5..cut.y && w.isChunkLoaded(it.x shr 4, it.z shr 4) }.map { w.getBlockAt(it.x, it.y, it.z) }
            .filter { it.type.isAir && soil(it.getRelative(0, -1, 0)) }.sortedBy { (it.x - mx) * (it.x - mx) + (it.z - mz) * (it.z - mz) + (cut.y - it.y) * 0.01 }
        val foot = spots.firstOrNull() ?: return
        if ( custom ) {
            val type = saplingOf(kind)?.takeIf { kind != "dark_oak" && kind != "pale_oak" } ?: Material.OAK_SAPLING          // one that grows alone
            val under = foot.getRelative(0, -1, 0); val old = under.blockData
            if ( !Tag.DIRT.isTagged(under.type) ) under.setBlockData(Material.ROOTED_DIRT.createBlockData(), false)
            if ( !put(p, foot, type) ) { under.setBlockData(old, false); return }
            val pdc = foot.chunk.persistentDataContainer
            val mine = pdc.keys.filter { it.namespace == key(foot).namespace && it.key.startsWith("tree_") }
            if ( mine.size >= MOST ) for ( k in mine.take(mine.size - MOST + 1) ) pdc.remove(k)          // saplings that vanished some other way
            val all = if ( was.any { it.first == pos(under) } ) was else was + (pos(under) to old.asString)
            pdc.set(key(foot), PersistentDataType.BYTE_ARRAY, Memory.write(pos(foot), all))
            return
        }
        val type = saplingOf(kind) ?: return
        // a trunk of 2 x 2 needs four of them
        val at = spots.filter { it.y == foot.y }.mapTo(HashSet()) { it.x to it.z }
        val four = arrayOf(0 to 0, -1 to 0, 0 to -1, -1 to -1).map { (x, z) -> listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1).map { foot.x + x + it.first to foot.z + z + it.second } }.firstOrNull { sq -> sq.all { it in at } }
        if ( four != null && kind in BIG ) { for ( (x, z) in four ) if ( !put(p, w.getBlockAt(x, foot.y, z), type) ) return }
        else if ( kind != "dark_oak" && kind != "pale_oak" ) put(p, foot, type)
    }

    /** the player plants it, so whoever protects the land has a say */
    private fun put(p: Player, b: Block, type: Material): Boolean {
        val old = b.state; b.setBlockData(type.createBlockData(), false); forget(b)
        val e = BlockPlaceEvent(b, old, b.getRelative(0, -1, 0), ItemStack(type), p, true, EquipmentSlot.HAND)
        if ( e.callEvent() && e.canBuild() ) return true
        old.update(true, false); return false
    }

    // ---- growing back
    private var growing: StructureGrowEvent? = null

    /** first of all: swap the vanilla tree for ours, so other plugins judge the blocks that will really be there */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    fun onGrow(e: StructureGrowEvent) {
        growing = null
        val b = e.location.block; val bytes = b.chunk.persistentDataContainer.get(key(b), PersistentDataType.BYTE_ARRAY) ?: return
        val tree = Memory.read(pos(b), bytes)
        if ( tree == null ) { forget(b); return }
        val states = states(b, tree)
        if ( states == null ) { e.isCancelled = true; return }                 // something was built in its way: it stays a sapling
        e.blocks.clear(); e.blocks.addAll(states); growing = e
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun afterAll(e: StructureGrowEvent) {
        if ( growing !== e ) return
        growing = null; e.isCancelled = true                                   // the server would only know how to place its own
        val b = e.location.block; val list = ArrayList(e.blocks)
        Bukkit.getScheduler().runTask(plugin, Runnable {
            if ( !Tag.SAPLINGS.isTagged(b.type) ) return@Runnable
            forget(b); b.setType(Material.AIR, false)
            for ( s in list ) {
                val at = s.block
                if ( !at.world.isChunkLoaded(at.x shr 4, at.z shr 4) || !free(at, s.blockData, b.y) ) continue
                at.setBlockData(s.blockData, false)
                if ( Tag.LOGS.isTagged(s.type) ) placed.set(at, false)
            }
            b.world.playSound(b.location, org.bukkit.Sound.BLOCK_AZALEA_LEAVES_PLACE, 1f, 0.8f)
        })
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBreak(e: BlockBreakEvent) { if ( Tag.SAPLINGS.isTagged(e.block.type) ) forget(e.block) }

    private fun states(foot: Block, tree: List<Pair<Pos, String>>): List<BlockState>? {
        val out = ArrayList<BlockState>(tree.size); val data = HashMap<String, BlockData?>()
        for ( (p, name) in tree ) {
            if ( p.y < foot.world.minHeight || p.y >= foot.world.maxHeight ) continue
            if ( !foot.world.isChunkLoaded(p.x shr 4, p.z shr 4) ) return null
            val d = data.getOrPut(name) { try { Bukkit.createBlockData(name).also { if ( it is Waterlogged ) it.isWaterlogged = false } } catch ( _: IllegalArgumentException ) { null } } ?: continue
            val b = foot.world.getBlockAt(p.x, p.y, p.z)
            if ( free(b, d, foot.y) ) out.add(b.state.also { it.blockData = d })
            else if ( p.y >= foot.y && Tag.LOGS.isTagged(d.material) && b.type.isSolid && !WorldGrid.isNature(b.type) && !Tag.LOGS.isTagged(b.type) && !Tag.LEAVES.isTagged(b.type) ) return null
        }
        return out
    }

    /** may this block of the tree go here: leaves into the air, wood also through leaves, roots also into the ground */
    private fun free(b: Block, d: BlockData, footY: Int): Boolean {
        val t = b.type
        if ( t.isAir || Tag.SAPLINGS.isTagged(t) ) return true
        if ( Tag.REPLACEABLE.isTagged(t) ) return !b.isLiquid
        val log = Tag.LOGS.isTagged(d.material)
        if ( log && Tag.LEAVES.isTagged(t) ) return true
        if ( log && b.y in footY..footY + 1 && Tag.DIRT.isTagged(t) ) return true              // a root whose hole was closed with earth (a tree cut higher up)
        if ( b.y >= footY || Tag.LOGS.isTagged(t) || Tag.LEAVES.isTagged(t) ) return false
        return if ( log ) t.isSolid && WorldGrid.isNature(t) else t == Material.ROOTED_DIRT                                // the soil we put down for the sapling
    }

    companion object {
        private const val MOST = 24
        private val BIG = setOf("dark_oak", "pale_oak", "spruce", "jungle")
        fun isLog(data: String) = data.substringBefore('[').let { it.endsWith("_log") || it.endsWith("_wood") || it.endsWith("_stem") || it.endsWith("_hyphae") }
        fun saplingOf(kind: String): Material? = if ( kind == "mangrove" ) Material.MANGROVE_PROPAGULE else Material.getMaterial("${kind.uppercase()}_SAPLING")
    }
}
