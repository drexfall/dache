package dev.dache.app.sharing

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

internal actual fun deflate(bytes: ByteArray): ByteArray {
    val deflater = Deflater(Deflater.BEST_COMPRESSION)
    try {
        deflater.setInput(bytes)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
        return out.toByteArray()
    } finally {
        deflater.end()
    }
}

internal actual fun inflate(
    bytes: ByteArray,
    limit: Int,
): ByteArray {
    val inflater = Inflater()
    try {
        inflater.setInput(bytes)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (!inflater.finished()) {
            val count = inflater.inflate(buffer)
            // Nothing came out and it isn't done: it needs more input, which there isn't, or a preset dictionary,
            // which no setup uses. Either way another call returns nothing again, forever.
            if (count == 0 && !inflater.finished()) {
                require(!inflater.needsDictionary()) { "That setup is damaged." }
                throw IllegalArgumentException("That setup is cut short.")
            }
            out.write(buffer, 0, count)
            require(out.size() <= limit) { "That setup is too large." }
        }
        return out.toByteArray()
    } finally {
        inflater.end()
    }
}

private const val BUFFER = 8 * 1024
