// SPDX-License-Identifier: Apache-2.0
package com.readabook.ai

import com.readabook.net.Net
import com.readabook.studio.LocalEmbed
import com.readabook.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import kotlin.math.ln
import kotlin.math.sqrt

/** 语义检索与角色伴读：BYOK，本地优先，全部走 OpenAI 兼容协议。 */
object Ai {

    data class Cfg(
        val base: String, val key: String, val model: String, val embedModel: String,
        // #26：可独立的 embedding 服务端点/密钥；留空则回落到生成模型 base，再回落本地 n-gram
        val embedBase: String = "", val embedKey: String = ""
    ) {
        val ready: Boolean get() = base.isNotBlank() && key.isNotBlank()
        val embedReady: Boolean get() = embedBase.isNotBlank() || ready
    }

    /** 引用：章节号 + 片段，点击可回原文。 */
    data class Ref(val chapterIndex: Int, val snippet: String)

    data class Answer(val text: String, val refs: List<Ref> = emptyList())

    fun chunk(text: String, size: Int = 600, overlap: Int = 40): List<String> {
        val clean = text.replace(Regex("\n{2,}"), "\n\n").trim()
        if (clean.length <= size) return listOf(clean)
        val out = mutableListOf<String>()
        var i = 0
        while (i < clean.length) {
            val end = (i + size).coerceAtMost(clean.length)
            out += clean.substring(i, end)
            if (end == clean.length) break
            i = (end - overlap).coerceAtLeast(i + 1)
        }
        return out
    }

    suspend fun embed(cfg: Cfg, texts: List<String>): List<DoubleArray> = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext emptyList()
        // 本地优先：没有可用 embedding 端点时回落到字符 n-gram 哈希嵌入（无网兜底）
        if (!cfg.embedReady) return@withContext texts.map { LocalEmbed.embed(it) }
        val eBase = cfg.embedBase.ifBlank { cfg.base }
        val eKey = if (cfg.embedBase.isNotBlank()) cfg.embedKey else cfg.key
        val body = buildJsonObject {
            put("model", cfg.embedModel.ifBlank { "text-embedding-3-small" })
            put("input", buildJsonArray { texts.forEach { add(it) } })
        }.toString()
        val resp = Net.post(
            eBase.trimEnd('/') + "/embeddings", body,
            mapOf("Authorization" to "Bearer $eKey", "Content-Type" to "application/json"),
            timeoutSec = 60
        )
        if (!resp.ok) return@withContext texts.map { LocalEmbed.embed(it) }
        val root = runCatching { Json.parseToJsonElement(resp.body).jsonObject }.getOrNull()
            ?: return@withContext texts.map { LocalEmbed.embed(it) }
        val data = root["data"]?.jsonArray ?: return@withContext texts.map { LocalEmbed.embed(it) }
        val embedded = data.mapNotNull { item ->
            val arr = item.jsonObject["embedding"]?.jsonArray ?: return@mapNotNull null
            DoubleArray(arr.size) { arr[it].jsonPrimitive.double }
        }
        if (embedded.size != texts.size) texts.map { LocalEmbed.embed(it) } else embedded
    }

    suspend fun chat(cfg: Cfg, messages: List<Pair<String, String>>, temperature: Double = 0.4): String =
        withContext(Dispatchers.IO) {
            if (!cfg.ready) return@withContext ""
            val body = buildJsonObject {
                put("model", cfg.model.ifBlank { "gpt-4o-mini" })
                put("temperature", temperature)
                put("messages", buildJsonArray {
                    messages.forEach { (role, content) ->
                        add(buildJsonObject { put("role", role); put("content", content) })
                    }
                })
            }.toString()
            val resp = Net.post(
                cfg.base.trimEnd('/') + "/chat/completions", body,
                mapOf("Authorization" to "Bearer ${cfg.key}", "Content-Type" to "application/json"),
                timeoutSec = 60
            )
            if (!resp.ok) return@withContext ""
            runCatching {
                Json.parseToJsonElement(resp.body).jsonObject["choices"]!!.jsonArray[0]
                    .jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.content
            }.getOrDefault("")
        }

    fun cosine(a: DoubleArray, b: DoubleArray): Double {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0.0
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        val d = sqrt(na) * sqrt(nb)
        return if (d == 0.0) 0.0 else dot / d
    }

    /** 建立整本书的向量索引（按章增量，已索引的章节跳过）。 */
    suspend fun indexBook(store: Store, bookId: String, chapters: Map<Int, String>, cfg: Cfg) {
        withContext(Dispatchers.IO) {
            val localMode = !cfg.ready
            chapters.forEach { (idx, text) ->
                if (text.isBlank()) return@forEach
                if (store.aiChunks(bookId, idx).isNotEmpty()) return@forEach
                val chunks = chunk(text)
                val vecs = if (localMode) chunks.map { LocalEmbed.embed(it) } else embed(cfg, chunks)
                if (vecs.size == chunks.size) {
                    store.putAiChunks(bookId, idx, chunks.mapIndexed { i, c ->
                        Triple(i, c, LocalEmbed.encode(vecs[i]))
                    }, model = if (localMode) "local" else cfg.embedModel)
                }
            }
        }
    }

    // ---------------- 中文 BM25 ----------------

    /** 中文没有空格，用二元组当词，成本低且对短查询够用。 */
    private fun tokens(s: String): List<String> {
        val clean = s.replace(Regex("[^\\u4e00-\\u9fa5a-zA-Z0-9]"), " ")
        val words = clean.split(" ").filter { it.isNotBlank() }
        val out = mutableListOf<String>()
        for (w in words) {
            if (w.length <= 2) { out += w; continue }
            for (i in 0 until w.length - 1) out += w.substring(i, i + 2)
        }
        return out
    }

    private fun bm25(query: String, docs: List<String>): DoubleArray {
        val q = tokens(query)
        if (q.isEmpty() || docs.isEmpty()) return DoubleArray(docs.size)
        val k1 = 1.4
        val b = 0.72
        val docTokens = docs.map { tokens(it) }
        val avg = docTokens.sumOf { it.size }.toDouble() / docs.size
        val df = HashMap<String, Int>()
        docTokens.forEach { ts -> ts.toSet().forEach { df[it] = (df[it] ?: 0) + 1 } }
        val n = docs.size
        return DoubleArray(docs.size) { i ->
            var score = 0.0
            val ts = docTokens[i]
            val len = ts.size.toDouble()
            q.forEach { term ->
                val f = ts.count { it == term }.toDouble()
                val idf = ln(1 + (n - (df[term] ?: 0) + 0.5) / ((df[term] ?: 0) + 0.5))
                score += idf * (f * (k1 + 1)) / (f + k1 * (1 - b + b * len / avg.coerceAtLeast(1.0)))
            }
            score
        }
    }

    /** 伴读：只检索当前阅读位置之前的段落，硬性防剧透。 */
    suspend fun ask(
        store: Store,
        bookId: String,
        upToChapter: Int,
        cfg: Cfg,
        persona: String,
        question: String
    ): Answer = withContext(Dispatchers.IO) {
        val stored = store.aiChunks(bookId, upToChapter)
        if (stored.isEmpty()) {
            return@withContext Answer("这本书还没有建立索引。点上面的「建索引」，只索引已读章节，不会剧透。")
        }
        val docs = stored.map { it.second }
        val lexical = bm25(question, docs)
        val queryVec = embed(cfg, listOf(question)).firstOrNull()
        val dense = if (queryVec != null) {
            stored.map { (_, _, vec) ->
                val arr = runCatching { vec.split(",").map { it.toDouble() }.toDoubleArray() }.getOrNull()
                if (arr == null) 0.0 else cosine(queryVec, arr)
            }.toDoubleArray()
        } else DoubleArray(stored.size)

        // 混合打分：向量占七成，BM25 占三成；两者归一化后相加
        var maxLex = 0.0
        for (v in lexical) if (v > maxLex) maxLex = v
        var maxDense = 0.0
        for (v in dense) if (v > maxDense) maxDense = v
        if (maxLex <= 0.0) maxLex = 1.0
        if (maxDense <= 0.0) maxDense = 1.0
        val scores = stored.indices.map { i ->
            dense[i] / maxDense * 0.7 + lexical[i] / maxLex * 0.3
        }
        val top = scores.indices.sortedByDescending { scores[it] }.take(6)
        val context = top.joinToString("\n\n") { "【第 ${stored[it].first + 1} 章】" + docs[it].take(600) }
        val refs = top.map { Ref(stored[it].first, docs[it].replace("\n", " ").take(48)) }
        val system = if (persona.isBlank())
            "你是阅读助手。只依据提供的原文片段回答，不要编造剧情，不要提及用户尚未读到的章节。"
        else persona
        val text = chat(
            cfg,
            listOf(
                "system" to system,
                "user" to "【原文片段】\n$context\n\n【问题】\n$question\n\n请用中文回答，控制在 200 字内。"
            )
        )
        // 无 Key 时仍给出可核验的原文摘录，不让本地索引白做
        val fallback = if (text.isBlank())
            "未配置生成模型，以下为本地检索到的原文片段：\n\n" + context.take(600) else text
        Answer(fallback, refs)
    }

    /**
     * 人物卡抽取：只喂当前章，模型必须回 JSON 数组。
     * 解析退化为「截取第一个 [ 到最后一个 ]」——模型爱加解释文字，硬解析会白跑。
     */
    suspend fun characters(
        cfg: Cfg,
        bookId: String,
        chapterIndex: Int,
        chapterTitle: String,
        text: String
    ): List<com.readabook.model.CharacterCard> {
        if (!cfg.ready || text.isBlank()) return emptyList()
        val raw = chat(
            cfg,
            listOf(
                "system" to "你是一位中文小说编辑，只从给定文本里抽取人物，不编造文本中未出现的信息。",
                "user" to "章节：$chapterTitle\n\n${text.take(4000)}\n\n" +
                    "抽出本章出现的主要人物，最多 6 个，只输出 JSON 数组，不要任何解释。格式：" +
                    """[{"name":"姓名","role":"身份或立场","traits":"性格与动机(20字内)","quote":"最能代表此人的一句原文(20字内)"}]"""
            ),
            temperature = 0.2
        )
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        val arr = raw.substring(start, end + 1)
        val list = runCatching {
            com.readabook.model.AppJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(com.readabook.model.CharCardDto.serializer()), arr
            )
        }.getOrElse { return emptyList() }
        val now = System.currentTimeMillis()
        return list.filter { it.name.isNotBlank() }.take(6).map { dto ->
            com.readabook.model.CharacterCard(
                id = java.util.UUID.nameUUIDFromBytes("$bookId|$chapterIndex|${dto.name}".toByteArray()).toString(),
                bookId = bookId, name = dto.name.trim(), role = dto.role.orEmpty(), traits = dto.traits.orEmpty(),
                quote = dto.quote.orEmpty(), chapterIndex = chapterIndex, createdAt = now
            )
        }
    }

    /** 本章摘要：只喂当前章，天然不剧透。 */
    suspend fun summarize(cfg: Cfg, title: String, text: String): String {
        if (!cfg.ready || text.isBlank()) return ""
        return chat(
            cfg,
            listOf(
                "system" to "你是一位严谨的中文图书编辑，只做摘要，不评价文笔。",
                "user" to "章节：$title\n\n${text.take(3000)}\n\n用三行中文概括本章发生了什么，每行 25 字以内。"
            ),
            temperature = 0.2
        )
    }
}
