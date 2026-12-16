package com.duoparlo.ml.mt

import com.duoparlo.domain.Language
import com.duoparlo.domain.TranslationPair
import org.json.JSONObject
import java.io.File
import java.text.Normalizer

class MarianTokenizer(modelDir: File) {

    val decoderStartTokenId: Int
    val eosTokenId: Int
    val padTokenId: Int
    val maxLength: Int
    val badWordsIds: Set<Int>
    val numHiddenLayers: Int
    val decoderAttentionHeads: Int
    val headDim: Int

    private val vocab: Map<String, Int>
    private val idToToken: Array<String?>
    private val unkTokenId: Int
    private val cmnHansTokenId: Int?
    private val trieRoot = TrieNode()

    init {
        val configFile = File(modelDir, "config.json")
        val vocabFile = File(modelDir, "vocab.json")
        val spmFile = File(modelDir, "source.spm")

        val configJson = JSONObject(configFile.readText(Charsets.UTF_8))
        decoderStartTokenId = configJson.optInt("decoder_start_token_id", DEFAULT_PAD_TOKEN_ID)
        eosTokenId = configJson.optInt("eos_token_id", DEFAULT_EOS_TOKEN_ID)
        padTokenId = configJson.optInt("pad_token_id", DEFAULT_PAD_TOKEN_ID)
        maxLength = configJson.optInt("max_length", DEFAULT_MAX_LENGTH)
        numHiddenLayers = configJson.optInt("decoder_layers", configJson.optInt("num_hidden_layers", 6))
        decoderAttentionHeads = configJson.optInt("decoder_attention_heads", 8)
        val dModel = configJson.optInt("d_model", 512)
        headDim = (dModel / decoderAttentionHeads.coerceAtLeast(1)).coerceAtLeast(1)

        val parsedBadWords = LinkedHashSet<Int>()
        val badWordsArray = configJson.optJSONArray("bad_words_ids")
        if (badWordsArray != null) {
            for (i in 0 until badWordsArray.length()) {
                val inner = badWordsArray.optJSONArray(i)
                if (inner != null) {
                    for (j in 0 until inner.length()) {
                        parsedBadWords.add(inner.optInt(j))
                    }
                } else {
                    val single = badWordsArray.optInt(i, -1)
                    if (single >= 0) parsedBadWords.add(single)
                }
            }
        }
        if (parsedBadWords.isEmpty()) {
            parsedBadWords.add(padTokenId)
        }
        badWordsIds = parsedBadWords

        val vocabJson = JSONObject(vocabFile.readText(Charsets.UTF_8))
        val mutableVocab = HashMap<String, Int>(vocabJson.length() * 2)
        var maxId = 0
        val keys = vocabJson.keys()
        while (keys.hasNext()) {
            val token = keys.next()
            val id = vocabJson.getInt(token)
            mutableVocab[token] = id
            if (id > maxId) maxId = id
        }
        vocab = mutableVocab

        val reverseVocab = arrayOfNulls<String>(maxId + 1)
        for ((token, id) in mutableVocab) {
            if (id in reverseVocab.indices) {
                reverseVocab[id] = token
            }
        }
        idToToken = reverseVocab

        unkTokenId = mutableVocab[UNK_TOKEN] ?: DEFAULT_UNK_TOKEN_ID
        cmnHansTokenId = mutableVocab[CMN_HANS_PREFIX_TOKEN]

        val pieces = SentencePieceModelParser.parse(spmFile)
        for (entry in pieces) {
            if (entry.type == SentencePieceModelParser.PieceType.NORMAL ||
                entry.type == SentencePieceModelParser.PieceType.USER_DEFINED
            ) {
                if (entry.piece.isNotEmpty()) {
                    insertIntoTrie(entry.piece, entry.score)
                }
            }
        }
    }

    fun encode(text: String, pair: TranslationPair): IntArray {
        val normalized = normalizeForSentencePiece(text)
        if (normalized.isEmpty()) return IntArray(0)

        val pieces = viterbiSegment(normalized)
        val prefixId = if (pair.source == Language.ENGLISH && pair.target == Language.CHINESE) {
            cmnHansTokenId ?: DEFAULT_CMN_HANS_TOKEN_ID
        } else {
            null
        }
        val maxContentTokens = (maxLength - 1 - if (prefixId != null) 1 else 0).coerceAtLeast(1)

        val tokenIds = ArrayList<Int>(pieces.size + 2)
        if (prefixId != null) {
            tokenIds.add(prefixId)
        }

        val effectiveEosId = vocab[EOS_TOKEN] ?: eosTokenId
        var added = 0
        for (piece in pieces) {
            if (added >= maxContentTokens) break
            tokenIds.add(vocab[piece] ?: unkTokenId)
            added++
        }
        tokenIds.add(effectiveEosId)
        return tokenIds.toIntArray()
    }

    fun decode(tokenIds: List<Int>, targetLanguage: Language): String {
        if (tokenIds.isEmpty()) return ""

        val sb = StringBuilder()
        for (id in tokenIds) {
            if (id == padTokenId || id == eosTokenId) continue
            val token = if (id in idToToken.indices) idToToken[id] else null
            if (token == null) continue
            if (token == PAD_TOKEN || token == EOS_TOKEN || token == BOS_TOKEN || token == UNK_TOKEN) {
                continue
            }
            if (token.startsWith(">>") && token.endsWith("<<")) {
                continue
            }
            sb.append(token)
        }

        var decoded = sb.toString()
            .replace(SENTENCEPIECE_SPACE, ' ')
        decoded = MULTI_SPACE_REGEX.replace(decoded, " ").trim()
        if (decoded.isEmpty()) return ""

        if (targetLanguage.isCjkNoSpaceScript) {
            decoded = CJK_INNER_SPACE_REGEX.replace(decoded, "")
            decoded = SPACE_BEFORE_CJK_PUNCT_REGEX.replace(decoded, "")
            decoded = SPACE_AFTER_CJK_OPEN_PUNCT_REGEX.replace(decoded, "")
            decoded = CJK_TO_PUNCT_SPACE_REGEX.replace(decoded, "")
            decoded = MULTI_SPACE_REGEX.replace(decoded, " ").trim()
        }
        return decoded
    }

    private fun normalizeForSentencePiece(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val nfkc = Normalizer.normalize(trimmed, Normalizer.Form.NFKC)
        val collapsed = MULTI_SPACE_REGEX.replace(nfkc, " ").trim()
        if (collapsed.isEmpty()) return ""
        return SENTENCEPIECE_SPACE + collapsed.replace(' ', SENTENCEPIECE_SPACE)
    }

    private fun viterbiSegment(input: String): List<String> {
        val n = input.length
        if (n == 0) return emptyList()

        val bestScore = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val prevIndex = IntArray(n + 1) { -1 }
        val bestPiece = arrayOfNulls<String>(n + 1)
        bestScore[0] = 0.0

        for (i in 0 until n) {
            val baseScore = bestScore[i]
            if (baseScore == Double.NEGATIVE_INFINITY) continue

            var node: TrieNode? = trieRoot
            var matchedAny = false
            for (j in i until n) {
                node = node?.children?.get(input[j]) ?: break
                val piece = node.piece
                if (piece != null) {
                    matchedAny = true
                    val candidate = baseScore + node.score
                    if (candidate > bestScore[j + 1]) {
                        bestScore[j + 1] = candidate
                        prevIndex[j + 1] = i
                        bestPiece[j + 1] = piece
                    }
                }
            }

            val cpLength = Character.charCount(input.codePointAt(i))
            if (!matchedAny || bestScore[i + cpLength] == Double.NEGATIVE_INFINITY) {
                val candidate = baseScore + UNK_PENALTY
                if (candidate > bestScore[i + cpLength]) {
                    bestScore[i + cpLength] = candidate
                    prevIndex[i + cpLength] = i
                    bestPiece[i + cpLength] = UNK_TOKEN
                }
            }
        }

        val reversed = ArrayList<String>()
        var cursor = n
        while (cursor > 0) {
            val piece = bestPiece[cursor] ?: UNK_TOKEN
            val prev = prevIndex[cursor]
            if (prev < 0) break
            reversed.add(piece)
            cursor = prev
        }
        reversed.reverse()

        val collapsed = ArrayList<String>(reversed.size)
        for (piece in reversed) {
            if (piece == UNK_TOKEN && collapsed.lastOrNull() == UNK_TOKEN) {
                continue
            }
            collapsed.add(piece)
        }
        return collapsed
    }

    private fun insertIntoTrie(piece: String, score: Float) {
        var current = trieRoot
        for (element in piece) {
            current = current.children.getOrPut(element) { TrieNode() }
        }
        if (current.piece == null || score > current.score) {
            current.piece = piece
            current.score = score
        }
    }

    private class TrieNode {
        val children = HashMap<Char, TrieNode>(4)
        var piece: String? = null
        var score: Float = 0f
    }

    companion object {
        private const val SENTENCEPIECE_SPACE = '\u2581'
        private const val EOS_TOKEN = "</s>"
        private const val BOS_TOKEN = "<s>"
        private const val PAD_TOKEN = "<pad>"
        private const val UNK_TOKEN = "<unk>"
        private const val CMN_HANS_PREFIX_TOKEN = ">>cmn_Hans<<"

        private const val DEFAULT_EOS_TOKEN_ID = 0
        private const val DEFAULT_UNK_TOKEN_ID = 1
        private const val DEFAULT_CMN_HANS_TOKEN_ID = 5
        private const val DEFAULT_PAD_TOKEN_ID = 65_000
        private const val DEFAULT_MAX_LENGTH = 512
        private const val UNK_PENALTY = -100.0

        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val CJK_INNER_SPACE_REGEX =
            Regex("(?<=[\\u3040-\\u30ff\\u3400-\\u9fff])\\s+(?=[\\u3040-\\u30ff\\u3400-\\u9fff])")
        private val SPACE_BEFORE_CJK_PUNCT_REGEX = Regex("\\s+(?=[，。！？；：、）」》】”’])")
        private val SPACE_AFTER_CJK_OPEN_PUNCT_REGEX = Regex("(?<=[（「《【“‘])\\s+")
        private val CJK_TO_PUNCT_SPACE_REGEX =
            Regex("(?<=[\\u3040-\\u30ff\\u3400-\\u9fff])\\s+(?=[,.!?;:)])")
    }
}
