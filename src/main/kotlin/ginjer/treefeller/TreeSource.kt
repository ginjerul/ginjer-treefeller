package ginjer.treefeller

import org.bukkit.World

/** a tree that a plugin knows block by block */
public class KnownTree(@JvmField public val species: String, @JvmField public val wood: Collection<Pos>, @JvmField public val leaves: Collection<Pos>)

/**
 * Where the exact shape of a tree comes from. A plugin with trees of its own registers one with Bukkit:
 *   server.servicesManager.register(TreeSource::class.java, MyTrees(), plugin, ServicePriority.Normal)
 * GinjerWorldgen's maps are asked without that (WorldgenTrees). When no source knows a log, the tree is worked out from its blocks.
 */
public interface TreeSource {
    /** the tree this log was planted with, or null. Only positions that still hold its own wood or leaves may be listed */
    public fun treeAt(world: World, x: Int, y: Int, z: Int): KnownTree?
    /** true when the map itself put the block that stands here (leaves the game counts as placed, or a log), and nobody changed it since */
    public fun grewHere(world: World, x: Int, y: Int, z: Int): Boolean = false
}

/** the trees of GinjerWorldgen, through its public WorldTrees */
internal class WorldgenTrees : TreeSource {
    override fun treeAt(world: World, x: Int, y: Int, z: Int): KnownTree? {
        val t = ginjer.worldgen.WorldTrees.treeAt(world, x, y, z) ?: return null
        fun left(l: List<ginjer.worldgen.TreeBlock>) = l.filter { world.isChunkLoaded(it.x shr 4, it.z shr 4) && world.getBlockAt(it.x, it.y, it.z).type == it.data.material }.map { Pos(it.x, it.y, it.z) }
        return KnownTree(t.species, left(t.wood), left(t.leaves))
    }

    override fun grewHere(world: World, x: Int, y: Int, z: Int): Boolean {
        if ( !ginjer.worldgen.WorldTrees.isMapWorld(world) ) return false
        return ginjer.worldgen.WorldTrees.placedBlock(world, x, y, z)?.material == world.getBlockAt(x, y, z).type
    }
}
