/** GinjerTreefeller: an axe through the trunk brings the whole tree down. What a tree is: Felling.kt; who knows it better: TreeSource.kt */
package ginjer.treefeller

import java.util.UUID
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Tag
import org.bukkit.block.Block
import org.bukkit.block.data.Waterlogged
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockBurnEvent
import org.bukkit.event.block.BlockDropItemEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.LeavesDecayEvent
import org.bukkit.event.world.StructureGrowEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.java.JavaPlugin

public class TreefellerPlugin : JavaPlugin(), Listener {
    /** a tree on its way down */
    private inner class Job(val player: Player, val foot: Block, val cut: Cut, val kind: String, val custom: Boolean, val was: List<Pair<Pos, String>>) {
        val drops = ArrayList<ItemStack>()
        var next = 0; var refused = 0; var wait = 0; var leaves: List<Pos>? = null; var leaf = 0
        fun drop(i: ItemStack) { var left = i; for ( d in drops ) if ( d.isSimilar(left) && d.amount < d.maxStackSize ) { val n = minOf(left.amount, d.maxStackSize - d.amount); d.amount += n; left = left.asQuantity(left.amount - n); if ( left.amount <= 0 ) return }; drops.add(left.clone()) }
        fun spill() { val at = foot.location.add(0.5, 0.3, 0.5); for ( d in drops ) foot.world.dropItem(at, d); drops.clear() }
    }

    private lateinit var placed: PlacedLogs
    private lateinit var offKey: NamespacedKey
    private lateinit var replanting: Replanting
    private val jobs = ArrayList<Job>()
    private var breaking: Job? = null            // the tree whose block is being broken right now
    private val told = HashMap<UUID, Long>()
    private var worldgen: TreeSource? = null

    private var lim = Limits(); private var disabled = setOf<String>(); private var sneak = true; private var creative = false; private var woodTick = 6; private var leafTick = 30; private var total = 150
    private var doLeaves = true; private var collect = true; private var saveAxe = true; private var messages = true; private var replant = true

    override fun onEnable() {
        placed = PlacedLogs(NamespacedKey(this, "placed_logs")); offKey = NamespacedKey(this, "off"); replanting = Replanting(this, placed)
        saveDefaultConfig(); addNewSettings(); read()
        val wg = server.pluginManager.getPlugin("GinjerWorldgen")
        if ( wg != null ) {
            // an older GinjerWorldgen has no WorldTrees; then its trees are worked out from their blocks
            val api = try { Class.forName("ginjer.worldgen.WorldTrees", false, wg.javaClass.classLoader); true } catch ( e: ClassNotFoundException ) { false }
            if ( api ) worldgen = WorldgenTrees()
            logger.info(if ( api ) "using the trees of GinjerWorldgen" else "this GinjerWorldgen has no tree list yet, trees are worked out from their blocks")
        }
        server.pluginManager.registerEvents(this, this)
        server.pluginManager.registerEvents(replanting, this)
        server.scheduler.runTaskTimer(this, Runnable { tick() }, 1L, 1L)
    }

    override fun onDisable() { for ( j in jobs ) j.spill(); jobs.clear() }

    /** settings that came with an update go to the end of the config that is there already */
    private fun addNewSettings() {
        val f = java.io.File(dataFolder, "config.yml"); val now = f.readText()
        if ( !Regex("(?m)^replant:").containsMatchIn(now) ) f.writeText(now.trimEnd() + "\n" + REPLANT)
    }

    private fun read() {
        reloadConfig(); val c = config; c.options().copyDefaults(true)
        lim = Limits(maxWood = c.getInt("max-wood").coerceIn(1, 2000), minLeaves = c.getInt("min-leaves").coerceAtLeast(1), trunkHeight = c.getInt("whole-tree-below").coerceAtLeast(0))
        disabled = c.getStringList("disabled-worlds").toSet(); sneak = c.getBoolean("sneak-cuts-one-block"); creative = c.getBoolean("creative")
        woodTick = c.getInt("wood-per-tick").coerceIn(1, 100); leafTick = c.getInt("leaves-per-tick").coerceIn(1, 500); total = c.getInt("total-per-tick").coerceIn(1, 2000)
        doLeaves = c.getBoolean("leaves"); collect = c.getBoolean("collect-drops"); saveAxe = c.getBoolean("save-axe"); messages = c.getBoolean("messages"); replant = c.getBoolean("replant")
    }

    private fun sources(): List<TreeSource> = server.servicesManager.getRegistrations(TreeSource::class.java).map { it.provider } + listOfNotNull(worldgen)
    private fun axe(p: Player) = Tag.ITEMS_AXES.isTagged(p.inventory.itemInMainHand.type)
    private fun worn(p: Player): Boolean {
        val i = p.inventory.itemInMainHand; val m = i.itemMeta as? Damageable ?: return false
        if ( m.isUnbreakable ) return false
        val max = if ( m.hasMaxDamage() ) m.maxDamage else i.type.maxDurability.toInt()
        return max > 0 && max - m.damage <= 1
    }
    private fun tell(p: Player, text: String) {
        val now = System.currentTimeMillis()
        if ( !messages || now - (told[p.uniqueId] ?: 0) < 1500 ) return
        told[p.uniqueId] = now; p.sendActionBar(Component.text(text, NamedTextColor.GRAY))
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public fun onBreak(e: BlockBreakEvent) {
        val b = e.block
        if ( breaking != null || !Tag.LOGS.isTagged(b.type) ) return
        if ( placed.has(b) ) { placed.set(b, false); return }
        val p = e.player
        if ( p.gameMode != GameMode.SURVIVAL && p.gameMode != GameMode.ADVENTURE && !(creative && p.gameMode == GameMode.CREATIVE) ) return
        if ( !axe(p) || sneak && p.isSneaking || b.world.name in disabled || !p.hasPermission("treefeller.use") || p.persistentDataContainer.has(offKey) ) return
        if ( jobs.any { it.player == p && it.cut.wood.size > 1 && it.foot.world == b.world && Pos(b.x, b.y, b.z) in it.cut.wood } ) return     // it is falling already
        val src = sources(); val g = WorldGrid(b.world, placed, src); val from = Pos(b.x, b.y, b.z)
        val known = src.firstNotNullOfOrNull { it.treeAt(b.world, b.x, b.y, b.z) }
        val f = if ( known != null ) Felling.known(g, from, known.wood.filter { g.wood(it) != null }, known.leaves, lim) else Felling.find(g, from, lim)
        val cut = f.cut
        if ( cut == null ) { when ( f.no ) { No.TOO_BIG -> tell(p, "This tree is too big to fall at once"); No.BUILDING -> tell(p, "Something is built onto this tree, so it stays up"); else -> {} }; return }
        if ( cut.wood.isEmpty() && cut.leaves.isEmpty() ) return
        val was = if ( !replant || !cut.whole ) emptyList() else (listOf(from) + cut.wood + cut.leaves).map { it to b.world.getBlockAt(it.x, it.y, it.z).blockData.asString }
        jobs.add(Job(p, b, cut, WorldGrid.kindOf(b.type) ?: "oak", known != null || g.ofMap(from), was).also { it.wait = 1 })
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public fun onDrops(e: BlockDropItemEvent) {
        val j = breaking ?: return
        if ( !collect ) return
        for ( i in e.items ) j.drop(i.itemStack)
        e.items.clear()
    }

    private fun tick() {
        if ( jobs.isEmpty() ) return
        var left = total; val it = jobs.iterator()
        while ( it.hasNext() ) {
            val j = it.next()
            val go = try { val n = step(j, left); left -= maxOf(n, 0); n >= 0 } catch ( e: Exception ) { logger.log(java.util.logging.Level.WARNING, "a tree at ${j.foot.location.toVector()} stopped falling", e); false }
            if ( !go ) { j.spill(); it.remove() }
            if ( left <= 0 ) break
        }
        if ( jobs.size > 1 ) java.util.Collections.rotate(jobs, -1)            // everybody gets a turn at the budget
    }

    /** the next blocks of one tree: how many were changed, or -1 when it is done */
    private fun step(j: Job, budget: Int): Int {
        val p = j.player; val w = j.foot.world; var n = 0
        if ( j.wait > 0 ) { j.wait--; return 0 }
        val all = j.leaves
        if ( all == null ) {
            if ( !p.isOnline || p.isDead || p.world != w || j.foot.location.distanceSquared(p.location) > 64.0 * 64 ) return -1
            val g = WorldGrid(w, placed, emptyList())
            while ( j.next < j.cut.wood.size && n < minOf(woodTick, budget) ) {
                if ( !axe(p) ) return -1
                if ( saveAxe && worn(p) ) { tell(p, "Your axe is about to break"); return -1 }
                val at = j.cut.wood[j.next++]
                if ( g.wood(at) == null ) continue                  // gone meanwhile, or somebody put a log there
                val b = w.getBlockAt(at.x, at.y, at.z); val hole = at.y < j.foot.y && buried(b)        // a root in the ground: earth closes over it
                breaking = j
                val ok = try { p.breakBlock(b) } finally { breaking = null }      // the player breaks it: protection, tool wear, statistics and other plugins as always
                n++
                if ( !ok ) { if ( ++j.refused >= 3 ) return -1 } else if ( hole && b.type.isAir ) b.type = if ( b.getRelative(0, 1, 0).type.isAir && SIDES.any { (x, z) -> b.getRelative(x, 0, z).type == Material.GRASS_BLOCK } ) Material.GRASS_BLOCK else Material.DIRT
            }
            if ( j.next < j.cut.wood.size ) return n
            if ( j.refused > 0 ) return -1
            if ( !doLeaves ) { replant(j); return -1 }
            j.leaves = Felling.loose(WorldGrid(w, placed, emptyList()), j.cut.leaves).sortedBy { it.y }; j.wait = 2
            return n
        }
        while ( j.leaf < all.size && n < minOf(leafTick, budget) ) {
            val at = all[j.leaf++]
            if ( !w.isChunkLoaded(at.x shr 4, at.z shr 4) ) continue
            val b = w.getBlockAt(at.x, at.y, at.z)
            if ( !Tag.LEAVES.isTagged(b.type) && !Tag.WART_BLOCKS.isTagged(b.type) && b.type != Material.SHROOMLIGHT ) continue
            if ( !LeavesDecayEvent(b).callEvent() ) continue
            val got = b.drops; val wet = (b.blockData as? Waterlogged)?.isWaterlogged == true
            if ( n % 6 == 0 ) w.playEffect(b.location, org.bukkit.Effect.STEP_SOUND, b.type)
            b.type = if ( wet ) Material.WATER else Material.AIR; n++
            if ( collect ) got.forEach(j::drop) else got.forEach { w.dropItemNaturally(b.location, it) }
        }
        if ( j.leaf < all.size ) return n
        replant(j); return -1
    }

    private fun replant(j: Job) { if ( j.was.isNotEmpty() && j.player.isOnline ) replanting.plant(j.player, j.foot, j.kind, j.was, j.custom) }

    private fun buried(b: Block) = SIDES.count { (x, z) -> b.getRelative(x, 0, z).type.isSolid } >= 3

    // ---- the logs players put down
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public fun onPlace(e: BlockPlaceEvent) { if ( Tag.LOGS.isTagged(e.blockPlaced.type) && !Tag.LOGS.isTagged(e.blockReplacedState.type) ) placed.set(e.blockPlaced, true) }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public fun onBurn(e: BlockBurnEvent) { if ( Tag.LOGS.isTagged(e.block.type) ) placed.set(e.block, false) }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public fun onGrow(e: StructureGrowEvent) { for ( s in e.blocks ) if ( Tag.LOGS.isTagged(s.type) ) placed.set(s.block, false) }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public fun onPush(e: BlockPistonExtendEvent) { moved(e.blocks, e.direction) }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public fun onPull(e: BlockPistonRetractEvent) { moved(e.blocks, e.direction) }
    private fun moved(blocks: List<Block>, d: org.bukkit.block.BlockFace) {       // a log a piston moved is no tree any more
        val logs = blocks.filter { Tag.LOGS.isTagged(it.type) }
        for ( b in logs ) placed.set(b, false)
        for ( b in logs ) placed.set(b.getRelative(d), true)
    }
    @EventHandler
    public fun onQuit(e: org.bukkit.event.player.PlayerQuitEvent) { told.remove(e.player.uniqueId) }

    // ---- /treefeller
    private fun say(s: CommandSender, text: String) { s.sendMessage(Component.text("[Treefeller] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.WHITE))) }

    override fun onCommand(s: CommandSender, c: Command, label: String, a: Array<out String>): Boolean {
        val w = a.getOrNull(0)?.lowercase()
        if ( w == "reload" ) {
            if ( !s.hasPermission("treefeller.admin") ) say(s, "You may not do that.") else { read(); say(s, "Config read again.") }
            return true
        }
        if ( s !is Player ) { say(s, "Use /treefeller reload, or run this as a player."); return true }
        if ( !s.hasPermission("treefeller.use") ) { say(s, "You may not fell trees."); return true }
        val on = when ( w ) { null -> s.persistentDataContainer.has(offKey); "on" -> true; "off" -> false; else -> { say(s, "/treefeller turns it on or off for you, /treefeller on, /treefeller off"); return true } }
        if ( on ) s.persistentDataContainer.remove(offKey) else s.persistentDataContainer.set(offKey, PersistentDataType.BYTE, 1)
        say(s, if ( on ) "On: an axe through the trunk brings the whole tree down." + (if ( sneak ) " Sneak to cut one block." else "") else "Off: you cut trees block by block.")
        return true
    }

    override fun onTabComplete(s: CommandSender, c: Command, label: String, a: Array<out String>): List<String> =
        if ( a.size != 1 ) emptyList() else (listOf("on", "off") + if ( s.hasPermission("treefeller.admin") ) listOf("reload") else emptyList()).filter { it.startsWith(a[0], true) }

    private companion object {
        const val REPLANT = "# plant a sapling where the tree stood. The trees of a map grow back exactly as they were\nreplant: true\n"
        val SIDES = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    }
}
