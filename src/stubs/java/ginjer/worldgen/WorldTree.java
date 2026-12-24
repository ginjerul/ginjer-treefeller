package ginjer.worldgen;

/** Signature only, see WorldTrees. */
public final class WorldTree {
    public final String species = none();
    public final int x = zero(), y = zero(), z = zero();
    private static int zero() { return 0; }
    public final java.util.List<TreeBlock> wood = none(), leaves = none();
    private static <T> T none() { return null; }
}
