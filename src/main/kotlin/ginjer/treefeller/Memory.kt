/** A felled tree in a few hundred bytes: its blocks round the sapling. Nothing here knows about Bukkit */
package ginjer.treefeller

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

public object Memory {
    /** blocks further than this from the sapling do not fit and are left out */
    public const val REACH: Int = 100

    /** positions are relative to `foot` once written */
    public fun write(foot: Pos, blocks: List<Pair<Pos, String>>): ByteArray {
        val fit = blocks.filter { (p, _) -> Math.abs(p.x - foot.x) <= REACH && Math.abs(p.y - foot.y) <= REACH && Math.abs(p.z - foot.z) <= REACH }
        val names = fit.map { it.second }.distinct().take(255).withIndex().associate { it.value to it.index }
        val out = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(out)).use { o ->
            o.writeByte(1); o.writeByte(names.size); names.keys.forEach { o.writeUTF(it) }
            val list = fit.filter { it.second in names }; o.writeInt(list.size)
            // one kind of number after the other: that packs much smaller than block by block
            for ( (p, _) in list ) o.writeByte(p.x - foot.x)
            for ( (p, _) in list ) o.writeByte(p.y - foot.y)
            for ( (p, _) in list ) o.writeByte(p.z - foot.z)
            for ( (_, b) in list ) o.writeByte(names.getValue(b))
        }
        return out.toByteArray()
    }

    /** the blocks again, round another or the same foot; null when the bytes are no tree */
    public fun read(foot: Pos, bytes: ByteArray): List<Pair<Pos, String>>? = try {
        DataInputStream(GZIPInputStream(ByteArrayInputStream(bytes))).use { i ->
            if ( i.readByte().toInt() != 1 ) return null
            val names = Array(i.readUnsignedByte()) { i.readUTF() }; val n = i.readInt()
            if ( n !in 0..20000 ) return null
            val x = ByteArray(n).also(i::readFully); val y = ByteArray(n).also(i::readFully); val z = ByteArray(n).also(i::readFully); val k = ByteArray(n).also(i::readFully)
            List(n) { Pos(foot.x + x[it], foot.y + y[it], foot.z + z[it]) to names[k[it].toInt() and 255] }
        }
    } catch ( _: java.io.IOException ) { null } catch ( _: IndexOutOfBoundsException ) { null }
}
