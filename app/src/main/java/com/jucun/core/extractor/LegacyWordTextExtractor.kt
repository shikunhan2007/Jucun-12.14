package com.jucun.core.extractor

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset

/** Read-only main-story text from Word 97–2003 (MS-DOC inside an MS-CFB container). */
internal object LegacyWordTextExtractor {
    private const val MAX_FILE_BYTES = 16 * 1024 * 1024
    private const val MAX_TEXT_CHARS = 2 * 1024 * 1024
    private const val NO_STREAM = -1
    private const val END_OF_CHAIN = -2
    private const val FAT_SECTOR = -3
    private const val MINI_SECTOR_BYTES = 64
    private const val MINI_STREAM_CUTOFF = 4096
    private const val DIRECTORY_ENTRY_BYTES = 128
    private const val CLX_INDEX = 33

    private val signature = byteArrayOf(
        0xd0.toByte(), 0xcf.toByte(), 0x11, 0xe0.toByte(),
        0xa1.toByte(), 0xb1.toByte(), 0x1a, 0xe1.toByte()
    )
    private val compressedChars by lazy {
        val windows1252 = Charset.forName("windows-1252")
        CharArray(256) { code ->
            // MS-DOC defines an explicit subset of the Windows-1252 punctuation mapping.
            if (code in 0x82..0x8c || code in 0x91..0x9c || code == 0x9f) {
                byteArrayOf(code.toByte()).toString(windows1252)[0]
            } else {
                code.toChar()
            }
        }
    }

    data class Result(val text: String? = null, val issue: String? = null)

    fun recognizes(header: ByteArray): Boolean =
        header.size >= signature.size && signature.indices.all { header[it] == signature[it] }

    fun extract(input: InputStream): Result = try {
        val compound = CompoundFile(readFile(input))
        if (compound.hasStream("EncryptedPackage")) {
            Result(issue = "Word 文档已加密，需要先解锁才能提取正文")
        } else {
            val word = compound.readStream("WordDocument")
            if (word == null) {
                Result(issue = "文件是 OLE 复合格式，但没有 Word 正文数据")
            } else {
                val text = readWordText(compound, word)
                if (text.isBlank()) Result(issue = "旧版 Word 正文没有可读取的文字")
                else Result(text = text)
            }
        }
    } catch (e: FormatException) {
        Result(issue = e.message ?: "旧版 Word 文件结构无法读取")
    } catch (_: IOException) {
        Result(issue = "无法从手机读取旧版 Word 文件")
    }

    private fun readFile(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count <= 0) break
            if (output.size() + count > MAX_FILE_BYTES) {
                throw FormatException("旧版 Word 文件超过当前 16 MB 读取上限")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun readWordText(compound: CompoundFile, word: ByteArray): String {
        if (word.u16(0) != 0xa5ec || word.u16(2) < 0x00c1) {
            throw FormatException("此 Word 文件版本早于 Word 97 或内部版本无法识别")
        }
        val flags = word.u16(10)
        if (flags and 0x0100 != 0) {
            throw FormatException("旧版 Word 文档已加密，需要先解锁才能提取正文")
        }

        // FIB 的数组带长度前缀。ccpText 只包含主文档，不包含页眉、页脚和脚注。
        val longCountOffset = 34 + word.u16(32) * 2
        val longCount = word.u16(longCountOffset)
        if (longCount < 4) malformedWord()
        val mainTextChars = word.i32(longCountOffset + 2 + 3 * 4)
        if (mainTextChars < 0) malformedWord()
        if (mainTextChars == 0) return ""
        if (mainTextChars > MAX_TEXT_CHARS) {
            throw FormatException("旧版 Word 正文超过当前提取上限")
        }
        val offsetsCount = longCountOffset + 2 + longCount * 4
        if (word.u16(offsetsCount) <= CLX_INDEX) malformedWord()
        val clxEntry = offsetsCount + 2 + CLX_INDEX * 8
        val tableName = if (flags and 0x0200 == 0) "0Table" else "1Table"
        val table = compound.readStream(tableName) ?: malformedWord()
        return readPieces(word, table, word.i32(clxEntry), word.i32(clxEntry + 4), mainTextChars)
    }

    private fun readPieces(
        word: ByteArray,
        table: ByteArray,
        clxStart: Int,
        clxLength: Int,
        mainChars: Int
    ): String {
        table.checkRange(clxStart, clxLength)
        val clxEnd = clxStart + clxLength
        var position = clxStart
        // Skip optional formatting records before the text piece table.
        while (position + 3 <= clxEnd && table[position] == 1.toByte()) {
            position += 3 + table.u16(position + 1)
        }
        if (position + 5 > clxEnd || table[position] != 2.toByte()) malformedWord()
        val pieceTableLength = table.i32(position + 1)
        if (pieceTableLength !in 16..(clxEnd - position - 5) ||
            (pieceTableLength - 4) % 12 != 0
        ) malformedWord()
        val pieceCount = (pieceTableLength - 4) / 12
        val positions = position + 5
        val pieces = positions + (pieceCount + 1) * 4
        if (table.i32(positions) != 0) malformedWord()

        val text = StringBuilder(mainChars)
        for (i in 0 until pieceCount) {
            val start = table.i32(positions + i * 4)
            val end = table.i32(positions + (i + 1) * 4)
            if (start < 0 || end <= start) malformedWord()
            if (start >= mainChars) break
            val chars = minOf(end, mainChars) - start
            val stored = table.i32(pieces + i * 8 + 2)
            val compressed = stored and 0x4000_0000 != 0
            val offset = stored and 0x3fff_ffff
            if (compressed) {
                if (offset % 2 != 0) malformedWord()
                val byteOffset = offset / 2
                word.checkRange(byteOffset, chars)
                val mapping = compressedChars
                for (j in byteOffset until byteOffset + chars) {
                    text.append(mapping[word[j].toInt() and 0xff])
                }
            } else {
                word.checkRange(offset, chars * 2)
                for (j in 0 until chars) text.append(word.u16(offset + j * 2).toChar())
            }
        }
        if (text.length != mainChars) malformedWord()
        return visibleText(text)
    }

    private fun visibleText(text: CharSequence): String = buildString {
        val fields = ArrayDeque<Boolean>()
        var hidden = 0
        for (character in text) {
            when (character) {
                '\u0013' -> { fields.addLast(true); hidden++ }
                '\u0014' -> if (fields.lastOrNull() == true) {
                    fields.removeLast()
                    fields.addLast(false)
                    hidden--
                }
                '\u0015' -> if (fields.removeLastOrNull() == true) hidden--
                else -> if (hidden == 0) {
                    when (character) {
                        '\r', '\n', '\u000b', '\u000c' -> append('\n')
                        '\t', '\u0007' -> append('\t')
                        '\u001e' -> append('\u2011')
                        '\u001f' -> Unit // Optional hyphen used by Word's layout engine.
                        else -> if (!character.isISOControl()) append(character)
                    }
                }
            }
        }
    }.trim()

    /** Resolves only root streams; embedded documents and macros are never opened. */
    private class CompoundFile(private val file: ByteArray) {
        private val major = file.u16(26)
        private val sectorBytes = when {
            major == 3 && file.u16(30) == 9 -> 512
            major == 4 && file.u16(30) == 12 -> 4096
            else -> malformedContainer()
        }
        private val sectorCount = (file.size - 1) / sectorBytes
        private val fat: IntArray
        private val directory: ByteArray
        private val streams: Map<String, Entry>
        private val miniStream by lazy {
            val root = streamEntry(directory, 0)
            readChain(file, fat, sectorBytes, sectorBytes, root.sector, root.size)
        }
        private val miniFat by lazy {
            val count = file.i32(64)
            if (count !in 1..sectorCount) malformedContainer()
            val bytes = readChain(file, fat, sectorBytes, sectorBytes, file.i32(60), count * sectorBytes)
            IntArray(bytes.size / 4) { bytes.i32(it * 4) }
        }

        init {
            if (!recognizes(file) || sectorCount < 2 || file.u16(28) != 0xfffe ||
                file.u16(32) != 6 || file.i32(56) != MINI_STREAM_CUTOFF
            ) malformedContainer()
            fat = readFat()
            directory = readChain(file, fat, sectorBytes, sectorBytes, file.i32(48), size = null)
            streams = rootStreams()
        }

        fun hasStream(name: String): Boolean = name.lowercase() in streams

        fun readStream(name: String): ByteArray? {
            val entry = streams[name.lowercase()] ?: return null
            if (entry.size == 0) return ByteArray(0)
            return if (entry.size < MINI_STREAM_CUTOFF) {
                readChain(miniStream, miniFat, MINI_SECTOR_BYTES, 0, entry.sector, entry.size)
            } else {
                readChain(file, fat, sectorBytes, sectorBytes, entry.sector, entry.size)
            }
        }

        private fun sectorOffset(sector: Int): Int {
            if (sector !in 0 until sectorCount) malformedContainer()
            return (sector + 1) * sectorBytes
        }

        private fun readFat(): IntArray {
            val expected = file.i32(44)
            val difatCount = file.i32(72)
            val entriesPerSector = sectorBytes / 4
            if (expected !in 1..sectorCount || difatCount !in 0..sectorCount ||
                expected * entriesPerSector < sectorCount
            ) malformedContainer()

            val sectors = LinkedHashSet<Int>()
            fun addFatSector(id: Int) {
                if (id == NO_STREAM) return
                if (id !in 0 until sectorCount || sectors.size >= expected || !sectors.add(id)) {
                    malformedContainer()
                }
            }
            repeat(109) { addFatSector(file.i32(76 + it * 4)) }

            var next = file.i32(68)
            val visited = HashSet<Int>()
            repeat(difatCount) {
                if (!visited.add(next)) malformedContainer()
                val offset = sectorOffset(next)
                repeat(entriesPerSector - 1) { addFatSector(file.i32(offset + it * 4)) }
                next = file.i32(offset + sectorBytes - 4)
            }
            if (sectors.size != expected || (difatCount > 0 && next != END_OF_CHAIN)) {
                malformedContainer()
            }
            val offsets = sectors.map(::sectorOffset)
            val table = IntArray(sectorCount) { index ->
                file.i32(offsets[index / entriesPerSector] + (index % entriesPerSector) * 4)
            }
            if (sectors.any { table[it] != FAT_SECTOR }) malformedContainer()
            return table
        }

        private fun rootStreams(): Map<String, Entry> {
            if (directory.size < DIRECTORY_ENTRY_BYTES || directory[66] != 5.toByte()) {
                malformedContainer()
            }
            val streams = mutableMapOf<String, Entry>()
            val visited = BooleanArray(directory.size / DIRECTORY_ENTRY_BYTES)
            val pending = ArrayDeque<Int>()
            pending.addLast(directory.i32(76))
            while (pending.isNotEmpty()) {
                val id = pending.removeLast()
                if (id == NO_STREAM) continue
                if (id !in 1 until visited.size || visited[id]) malformedContainer()
                visited[id] = true
                val offset = id * DIRECTORY_ENTRY_BYTES
                pending.addLast(directory.i32(offset + 68))
                pending.addLast(directory.i32(offset + 72))
                val type = directory[offset + 66].toInt()
                if (type == 1) continue
                if (type != 2) malformedContainer()
                val nameBytes = directory.u16(offset + 64)
                if (nameBytes !in 4..64 || nameBytes % 2 != 0 ||
                    directory.u16(offset + nameBytes - 2) != 0
                ) malformedContainer()
                val name = String(directory, offset, nameBytes - 2, Charsets.UTF_16LE).lowercase()
                if (name in STREAM_NAMES &&
                    streams.put(name, streamEntry(directory, offset)) != null
                ) malformedContainer()
            }
            return streams
        }

        private fun streamEntry(directory: ByteArray, offset: Int): Entry {
            val size = directory.i32(offset + 120)
            if (size !in 0..file.size || (major == 4 && directory.i32(offset + 124) != 0)) {
                malformedContainer()
            }
            return Entry(directory.i32(offset + 116), size)
        }
    }

    private val STREAM_NAMES = setOf("worddocument", "0table", "1table", "encryptedpackage")
    private data class Entry(val sector: Int, val size: Int)

    private fun readChain(
        source: ByteArray,
        allocation: IntArray,
        sectorBytes: Int,
        baseOffset: Int,
        start: Int,
        size: Int?
    ): ByteArray {
        if (size == 0) return ByteArray(0)
        val fixed = size?.let { ByteArray(it) }
        val variable = if (size == null) ByteArrayOutputStream() else null
        val visited = BooleanArray(allocation.size)
        val available = ((source.size - baseOffset).toLong() + sectorBytes - 1) / sectorBytes
        var cursor = start
        var written = 0
        while (cursor != END_OF_CHAIN) {
            if (cursor !in allocation.indices || cursor >= available || visited[cursor]) malformedContainer()
            visited[cursor] = true
            val offset = baseOffset + cursor * sectorBytes
            if (fixed != null) {
                val count = minOf(sectorBytes, fixed.size - written)
                if (count > source.size - offset) malformedContainer()
                source.copyInto(fixed, written, offset, offset + count)
                written += count
                if (written == fixed.size) return fixed
            } else {
                checkNotNull(variable).write(source, offset, minOf(sectorBytes, source.size - offset))
            }
            cursor = allocation[cursor]
        }
        return variable?.toByteArray() ?: malformedContainer()
    }

    private fun ByteArray.checkRange(offset: Int, length: Int) {
        if (offset < 0 || length < 0 || offset > size - length) {
            throw FormatException("文件记录的正文位置越界，可能不完整或已损坏")
        }
    }

    private fun ByteArray.u16(offset: Int): Int {
        checkRange(offset, 2)
        return (this[offset].toInt() and 0xff) or ((this[offset + 1].toInt() and 0xff) shl 8)
    }

    private fun ByteArray.i32(offset: Int): Int = u16(offset) or (u16(offset + 2) shl 16)

    private fun malformedWord(): Nothing = throw FormatException("旧版 Word 正文索引无效或不完整")
    private fun malformedContainer(): Nothing = throw FormatException("OLE 文件结构无效或不完整")
    private class FormatException(message: String) : Exception(message)
}
