package ginjer.worldgen;

/** Signatures of the tree API of GinjerWorldgen (its Trees.kt), to compile against. Never packed into the jar. */
public final class WorldTrees {
    public static boolean isMapWorld(org.bukkit.World w) { throw new UnsupportedOperationException(); }
    public static WorldTree treeAt(org.bukkit.World w, int x, int y, int z) { throw new UnsupportedOperationException(); }
    public static org.bukkit.block.data.BlockData placedBlock(org.bukkit.World w, int x, int y, int z) { throw new UnsupportedOperationException(); }
}
