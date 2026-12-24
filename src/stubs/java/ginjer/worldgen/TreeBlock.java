package ginjer.worldgen;

/** Signature only, see WorldTrees. */
public final class TreeBlock {
    public final int x = zero(), y = zero(), z = zero();
    private static int zero() { return 0; }
    public final org.bukkit.block.data.BlockData data = none();
    private static <T> T none() { return null; }
}
