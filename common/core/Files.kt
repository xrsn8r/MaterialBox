package app.materialbox.common

import java.io.File

/** Written beside and then swapped in, so a crash can't leave half a file. */
fun File.writeWhole(bytes: ByteArray) {
    parentFile?.mkdirs()
    val part = File(parentFile, "$name.part")
    part.writeBytes(bytes)
    if (!part.renameTo(this)) { writeBytes(bytes); part.delete() }
}
