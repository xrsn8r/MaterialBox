package app.materialbox.data

import java.io.File
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Replaces the file in one step, so a crash halfway never leaves a broken one. */
fun File.writeAtomically(text: String) {
    val tmp = File(absoluteFile.parentFile, "$name.tmp")
    tmp.writeText(text)
    // On Windows this is refused while something else, such as an antivirus, has the file open.
    repeat(5) {
        try { Files.move(tmp.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING); return } catch (_: FileSystemException) { Thread.sleep(50) }
    }
    Files.move(tmp.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING)
}
