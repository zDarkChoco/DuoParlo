package com.duoparlo.ml.mt

import java.io.File

object SentencePieceModelParser {

    enum class PieceType(val code: Int) {
        NORMAL(1),
        UNKNOWN(2),
        CONTROL(3),
        USER_DEFINED(4),
        UNUSED(5),
        BYTE(6);

        companion object {
            fun fromCode(code: Int): PieceType =
                entries.firstOrNull { it.code == code } ?: NORMAL
        }
    }

    data class SentencePieceEntry(
        val piece: String,
        val score: Float,
        val type: PieceType,
    )

    fun parse(file: File): List<SentencePieceEntry> =
        parse(file.readBytes())

    fun parse(bytes: ByteArray): List<SentencePieceEntry> {
        val entries = ArrayList<SentencePieceEntry>(32_000)
        val reader = ProtoReader(bytes, 0, bytes.size)

        while (reader.hasRemaining()) {
            val tag = reader.readVarint()
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()

            if (fieldNumber == MODEL_PROTO_PIECES_FIELD && wireType == WIRE_TYPE_LENGTH_DELIMITED) {
                val length = reader.readVarint().toInt()
                val start = reader.position
                val end = start + length
                if (end > bytes.size) {
                    throw IllegalArgumentException("Truncated SentencePiece message in source.spm")
                }
                entries.add(parseSentencePiece(bytes, start, end))
                reader.position = end
            } else {
                reader.skipField(wireType)
            }
        }
        return entries
    }

    private fun parseSentencePiece(bytes: ByteArray, start: Int, end: Int): SentencePieceEntry {
        val reader = ProtoReader(bytes, start, end)
        var piece = ""
        var score = 0f
        var type = PieceType.NORMAL

        while (reader.hasRemaining()) {
            val tag = reader.readVarint()
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()

            when {
                fieldNumber == SP_PIECE_FIELD && wireType == WIRE_TYPE_LENGTH_DELIMITED -> {
                    val length = reader.readVarint().toInt()
                    val strStart = reader.position
                    val strEnd = strStart + length
                    if (strEnd > end) {
                        throw IllegalArgumentException("Truncated piece string in source.spm")
                    }
                    piece = String(bytes, strStart, length, Charsets.UTF_8)
                    reader.position = strEnd
                }
                fieldNumber == SP_SCORE_FIELD && wireType == WIRE_TYPE_FIXED32 -> {
                    score = reader.readFloat32()
                }
                fieldNumber == SP_TYPE_FIELD && wireType == WIRE_TYPE_VARINT -> {
                    type = PieceType.fromCode(reader.readVarint().toInt())
                }
                else -> reader.skipField(wireType)
            }
        }
        return SentencePieceEntry(piece = piece, score = score, type = type)
    }

    private class ProtoReader(
        private val data: ByteArray,
        start: Int,
        private val end: Int,
    ) {
        var position: Int = start

        fun hasRemaining(): Boolean = position < end

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (position < end) {
                val b = data[position++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) {
                    return result
                }
                shift += 7
                if (shift >= 64) {
                    throw IllegalArgumentException("Malformed varint in source.spm")
                }
            }
            throw IllegalArgumentException("Unexpected EOF while reading varint in source.spm")
        }

        fun readFloat32(): Float {
            if (position + 4 > end) {
                throw IllegalArgumentException("Unexpected EOF while reading float32 in source.spm")
            }
            val bits = (data[position].toInt() and 0xFF) or
                ((data[position + 1].toInt() and 0xFF) shl 8) or
                ((data[position + 2].toInt() and 0xFF) shl 16) or
                ((data[position + 3].toInt() and 0xFF) shl 24)
            position += 4
            return Float.fromBits(bits)
        }

        fun skipField(wireType: Int) {
            when (wireType) {
                WIRE_TYPE_VARINT -> readVarint()
                WIRE_TYPE_FIXED64 -> {
                    if (position + 8 > end) {
                        throw IllegalArgumentException("Unexpected EOF skipping fixed64")
                    }
                    position += 8
                }
                WIRE_TYPE_LENGTH_DELIMITED -> {
                    val length = readVarint().toInt()
                    if (length < 0 || position + length > end) {
                        throw IllegalArgumentException("Invalid length-delimited field length: $length")
                    }
                    position += length
                }
                WIRE_TYPE_FIXED32 -> {
                    if (position + 4 > end) {
                        throw IllegalArgumentException("Unexpected EOF skipping fixed32")
                    }
                    position += 4
                }
                else -> throw IllegalArgumentException("Unsupported protobuf wire type: $wireType")
            }
        }
    }

    private const val MODEL_PROTO_PIECES_FIELD = 1
    private const val SP_PIECE_FIELD = 1
    private const val SP_SCORE_FIELD = 2
    private const val SP_TYPE_FIELD = 3

    private const val WIRE_TYPE_VARINT = 0
    private const val WIRE_TYPE_FIXED64 = 1
    private const val WIRE_TYPE_LENGTH_DELIMITED = 2
    private const val WIRE_TYPE_FIXED32 = 5
}
