package io.github.matguitarist.kamiro.server

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Asks a Windows or Samba server for its shares. smbj can't, so this speaks the little of Microsoft's remote calls it
 * takes: one "bind" to the server service, one NetrShareEnum (MS-SRVS 3.1.4.8), and its answer.
 */
internal object ShareList {
    private const val BIND = 11
    private const val BIND_OK = 12
    private const val REQUEST = 0
    private const val RESPONSE = 2
    private const val LAST = 2
    private const val HEADER = 16
    private const val PIECE: Short = 4280
    private const val SHARE_ENUM: Short = 15
    /** A share's kind: 0 is a folder; the top bit marks those made for administrators. */
    private const val KIND = 0xFF
    private const val SPECIAL = 1 shl 31

    // As they go on the wire: the first three groups are little-endian.
    private val SERVICE = bytes("c84f324b7016d30112785a47bf6ee188")
    private val NDR = bytes("045d888aeb1cc9119fe808002b104860")

    fun bind(): ByteArray = packet(BIND) {
        putShort(PIECE).putShort(PIECE).putInt(0)
        putInt(1) // one way of talking
        putShort(0).putShort(1)
        put(SERVICE).putShort(3).putShort(0)
        put(NDR).putInt(2)
    }

    fun request(server: String): ByteArray = packet(REQUEST) {
        val name = "\\\\" + server + 0.toChar()
        putInt(0) // a hint of the size, which may be left out
        putShort(0).putShort(SHARE_ENUM)
        putInt(0x20000)
        putInt(name.length).putInt(0).putInt(name.length).put(name.toByteArray(Charsets.UTF_16LE))
        while ((position() - HEADER - 8) % 4 != 0) put(0)
        putInt(1).putInt(1).putInt(0x20004) // names and kinds
        putInt(0).putInt(0)
        putInt(-1) // all of them at once
        putInt(0)
    }

    fun checkBound(answer: ByteArray) {
        if (answer.size < HEADER || answer[2].toInt() != BIND_OK) throw IOException("The server doesn't list its shares")
    }

    /** What's left after the packet's header, and whether another one follows. */
    fun piece(answer: ByteArray): Pair<ByteArray, Boolean> {
        if (answer.size < HEADER + 8 || answer[2].toInt() != RESPONSE) throw IOException("The server refused to list its shares")
        val length = reading(answer).getShort(8).toInt() and 0xFFFF
        if (length !in HEADER + 8..answer.size) throw IOException("The list of shares was cut short")
        return answer.copyOfRange(HEADER + 8, length) to (answer[3].toInt() and LAST == 0)
    }

    /** The shares that hold files, without those made for administrators. */
    fun names(body: ByteArray): List<String> = try {
        val from = reading(body)
        from.getInt(); from.getInt(); from.getInt()
        val count = from.getInt()
        if (from.getInt() == 0 || count == 0) emptyList()
        else {
            from.getInt()
            if (count < 0 || count > from.remaining() / 12) throw IOException("The list of shares can't be read")
            val shares = List(count) { Triple(from.getInt(), from.getInt(), from.getInt()) }
            shares.mapNotNull { (name, kind, remark) ->
                val text = if (name == 0) "" else text(from)
                if (remark != 0) text(from)
                text.takeIf { it.isNotEmpty() && kind and KIND == 0 && kind and SPECIAL == 0 && !it.endsWith("$") }
            }
        }
    } catch (error: RuntimeException) {
        throw IOException("The list of shares can't be read", error)
    }

    private fun text(from: ByteBuffer): String {
        from.getInt(); from.getInt()
        val letters = from.getInt()
        if (letters < 0 || letters > from.remaining() / 2) throw IOException("The list of shares can't be read")
        val bytes = ByteArray(letters * 2)
        from.get(bytes)
        while (from.position() % 4 != 0 && from.hasRemaining()) from.get()
        return String(bytes, Charsets.UTF_16LE).trimEnd(0.toChar())
    }

    private fun packet(type: Int, body: ByteBuffer.() -> Unit): ByteArray {
        val to = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        to.put(5).put(0).put(type.toByte()).put(3)
        to.putInt(0x10) // numbers are little-endian, letters ASCII
        to.putShort(0).putShort(0).putInt(1)
        to.body()
        to.putShort(8, to.position().toShort())
        return to.array().copyOf(to.position())
    }

    private fun reading(bytes: ByteArray) = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
