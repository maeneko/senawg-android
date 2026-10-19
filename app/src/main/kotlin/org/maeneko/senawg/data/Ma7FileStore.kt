package org.maeneko.senawg.data

import java.io.File
import org.maeneko.senawg.core.ma7.Ma7Saved
import org.maeneko.senawg.core.ma7.Ma7Store

/** The profile cache and the payment requests in `ma7.json`. */
class Ma7FileStore(dir: File) : Ma7Store {
    private val file = JsonFile(File(dir, "ma7.json"), Ma7Saved.serializer()) { Ma7Saved() }
    override fun read(): Ma7Saved = file.read()
    override fun write(saved: Ma7Saved) = file.write(saved)
}
