package com.aloyshf.retrodroid.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.DateFormat
import java.util.Date
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Automatic slot plus five manual slots, kept per game. */
enum class SaveSlot(val fileKey: String, val number: Int?) {
    AUTO("auto", null),
    SLOT1("1", 1),
    SLOT2("2", 2),
    SLOT3("3", 3),
    SLOT4("4", 4),
    SLOT5("5", 5),
    ;

    companion object {
        val manual: List<SaveSlot> = entries.filter { it.number != null }
    }
}

data class SaveSlotInfo(val exists: Boolean, val updatedAt: Long)

class SaveStateStore(
    private val context: Context,
    private val core: String,
    private val gameName: String,
    private val gameUri: Uri,
) {
    private val dir = SessionFiles.gameStatesDir(context, core, gameName, gameUri)

    init {
        migrateLegacyState()
    }

    fun stateFile(slot: SaveSlot): File = File(dir, "${slot.fileKey}.state")

    fun previewFile(slot: SaveSlot): File = File(dir, "${slot.fileKey}.png")

    fun exists(slot: SaveSlot): Boolean = stateFile(slot).isFile

    fun snapshot(): Map<SaveSlot, SaveSlotInfo> = SaveSlot.entries.associateWith { slot ->
        val file = stateFile(slot)
        SaveSlotInfo(exists = file.isFile, updatedAt = file.lastModified())
    }

    fun read(slot: SaveSlot): ByteArray? = runCatching {
        stateFile(slot).takeIf { it.isFile }?.let(::readState)
    }.getOrNull()

    fun write(slot: SaveSlot, state: ByteArray, preview: Bitmap?): Boolean = runCatching {
        replace(stateFile(slot), state)
        val image = previewFile(slot)
        if (preview != null) {
            val temp = File(image.parentFile, "${image.name}.tmp")
            FileOutputStream(temp).use { preview.compress(Bitmap.CompressFormat.PNG, 100, it) }
            check(temp.renameTo(image)) { "could not replace ${image.name}" }
        } else {
            image.delete()
        }
        Unit
    }.isSuccess

    fun delete(slot: SaveSlot): Boolean = runCatching {
        stateFile(slot).delete()
        previewFile(slot).delete()
        Unit
    }.isSuccess

    // Cores serialize into fixed-size buffers (up to 128 MiB) that are mostly
    // zeroes, so states are stored gzip-compressed. Files written by older
    // versions are still read uncompressed.
    private fun readState(file: File): ByteArray {
        val data = file.readBytes()
        if (!isGzip(data)) {
            // Shrink states written by older versions the first time they load.
            val modified = file.lastModified()
            runCatching { replace(file, data, modified) }
            return data
        }
        return GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }
    }

    private fun isGzip(data: ByteArray): Boolean =
        data.size >= 2 &&
            (data[0].toInt() and 0xff) == 0x1f &&
            (data[1].toInt() and 0xff) == 0x8b

    private fun replace(target: File, data: ByteArray, modified: Long? = null) {
        val temp = File(target.parentFile, "${target.name}.tmp")
        StateGzipOutputStream(FileOutputStream(temp)).use { it.write(data) }
        if (modified != null) temp.setLastModified(modified)
        check(temp.renameTo(target)) { "could not replace ${target.name}" }
    }

    // Levels are about big zero-padded buffers, where fast deflate already
    // shrinks the state dramatically without delaying exit.
    private class StateGzipOutputStream(out: OutputStream) : GZIPOutputStream(out) {
        init {
            def.setLevel(Deflater.BEST_SPEED)
        }
    }

    private fun migrateLegacyState() {
        val legacy = SessionFiles.legacyStateFile(context, core, gameName, gameUri)
        if (!legacy.isFile) return
        val auto = stateFile(SaveSlot.AUTO)
        if (auto.isFile) {
            legacy.delete()
            return
        }
        legacy.renameTo(auto)
    }
}

fun formatSlotTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
