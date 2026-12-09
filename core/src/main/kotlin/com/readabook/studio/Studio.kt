// SPDX-License-Identifier: Apache-2.0
package com.readabook.studio

import com.readabook.ai.Ai
import com.readabook.model.AppJson
import com.readabook.model.BookSource
import com.readabook.model.CharacterCard
import com.readabook.model.GraphEdge
import com.readabook.model.GraphNode
import com.readabook.model.KnowledgeGraph
import com.readabook.source.SourceService
import com.readabook.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.sqrt

/**
 * 本地优先的文本与知识工具（路线图 #07 #08 #09 #10 #11 #12 #19）。
 * 不依赖任何外部模型即可完成检索、引用校验和文本清洗；
 * 只有在用户显式配置 Key 时才调用远端 LLM 做生成类任务。
 */

/** 字符 n-gram 哈希嵌入：完全离线、确定性、无需下载模型。 */
object LocalEmbed {
    const val DIM = 256
    private val SEED = "read-abook-local-v1".hashCode()

    fun embed(text: String): DoubleArray {
        val v = DoubleArray(DIM)
        val clean = text.lowercase().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return v
        fun add(token: String, weight: Double) {
            var h = SEED
            for (c in token) h = 31 * h + c.code
            val i = (h and 0x7FFFFFFF) % DIM
            v[i] += if ((h shr 16) and 1 == 0) weight else -weight
        }
        for (ch in clean) add(ch.toString(), 1.0)
        for (i in 0 until clean.length - 1) add(clean.substring(i, i + 2), 1.4)
        // 长度差异不能主导相似度
        val norm = sqrt(v.sumOf { it * it })
        if (norm > 0) for (i in v.indices) v[i] /= norm
        return v
    }

    fun encode(vec: DoubleArray): String = vec.joinToString(",") { "%.5f".format(it) }

    fun decode(raw: String): DoubleArray? = runCatching {
        raw.split(",").map { it.toDouble() }.toDoubleArray()
    }.getOrNull()?.takeIf { it.size == DIM }
}

data class VerifiedRef(
    val chapterIndex: Int,
    val snippet: String,
    val verified: Boolean
)

object Studio {

    // ---------------- #07 逐句引用 + 防幻觉校验 ----------------

    private fun normalize(s: String): String = s.replace(Regex("\\s+"), "").replace(Regex("[“”\"'‘’]"), "")

    /** 校验 LLM 给出的引用片段是否真的出现在对应章节原文里。 */
    fun verifyRefs(refs: List<Ai.Ref>, chapterTexts: Map<Int, String>): List<VerifiedRef> = refs.map { ref ->
        val source = normalize(chapterTexts[ref.chapterIndex].orEmpty())
        val quote = normalize(ref.snippet)
        VerifiedRef(ref.chapterIndex, ref.snippet, quote.length >= 6 && source.contains(quote.take(24)))
    }

    /** 从回答里抽出带引号的句子，逐句回原文校验；未通过的句子不展示为"引用"。 */
    fun extractQuotes(answer: String, chapterTexts: Map<Int, String>): List<VerifiedRef> {
        val found = Regex("[“「\"]([^”」\"]{4,120})[”」\"]").findAll(answer).map { it.groupValues[1] }.toList()
        return found.map { quote ->
            val hit = chapterTexts.entries.firstOrNull { normalize(it.value).contains(normalize(quote)) }
            VerifiedRef(hit?.key ?: -1, quote, hit != null)
        }
    }

    // ---------------- #08 人物知识图谱 / 时间线 ----------------

    /** 用人物在已读章节中的共现关系构图；节点权重=出现章数，边权重=同章共现次数。 */
    fun buildGraph(cards: List<CharacterCard>, chapterTexts: Map<Int, String>): KnowledgeGraph {
        val names = cards.map { it.name.trim() }.filter { it.length in 1..12 }.distinct()
        if (names.isEmpty()) return KnowledgeGraph(emptyList(), emptyList())
        val counts = names.associateWith { name -> chapterTexts.count { it.value.contains(name) } }.toMutableMap()
        val edgeWeights = HashMap<Pair<String, String>, Int>()
        chapterTexts.values.forEach { text ->
            val present = names.filter { text.contains(it) }
            for (i in present.indices) for (j in i + 1 until present.size) {
                val key = listOf(present[i], present[j]).sorted().let { it[0] to it[1] }
                edgeWeights[key] = (edgeWeights[key] ?: 0) + 1
            }
        }
        return KnowledgeGraph(
            nodes = names.map { GraphNode(it, it, counts[it] ?: 0) }.sortedByDescending { it.weight },
            edges = edgeWeights.map { (k, w) -> GraphEdge(k.first, k.second, w) }.sortedByDescending { it.weight }
        )
    }

    /** 时间线：人物首次出现的章节，按章节排序。 */
    fun timeline(cards: List<CharacterCard>): List<Pair<String, Int>> =
        cards.groupBy { it.name }.map { (name, list) -> name to list.minOf { it.chapterIndex } }.sortedBy { it.second }

    // ---------------- #09 跨书 / 系列问答 ----------------

    suspend fun askAcrossBooks(
        store: Store,
        bookIds: List<String>,
        upToByBook: Map<String, Int>,
        cfg: Ai.Cfg,
        persona: String,
        question: String,
        limit: Int = 24
    ): Ai.Answer = withContext(Dispatchers.IO) {
        val chunks = bookIds.flatMap { id ->
            store.aiChunks(id, upToByBook[id] ?: Int.MAX_VALUE).map { triple -> id to triple }
        }
        if (chunks.isEmpty()) return@withContext Ai.Answer("这些书还没有建立索引。先在每本书里点「建索引」。")
        val qvec = LocalEmbed.embed(question)
        val ranked = chunks.map { (bookId, triple) ->
            val vec = LocalEmbed.decode(triple.third) ?: LocalEmbed.embed(triple.second)
            val score = Ai.cosine(qvec, vec)
            Triple(score, bookId, triple)
        }.sortedByDescending { it.first }.take(limit)

        val context = ranked.joinToString("\n\n") { (_, bookId, triple) ->
            val title = store.findBook(bookId)?.title ?: bookId
            "【$title · 第 ${triple.first + 1} 章】${triple.second.take(500)}"
        }
        val refs = ranked.map { (_, bookId, triple) ->
            Ai.Ref(triple.first, "${store.findBook(bookId)?.title ?: bookId}：${triple.second.replace("\n", " ").take(48)}")
        }
        val answer = Ai.chat(
            cfg,
            listOf(
                "system" to (persona.ifBlank { "你是阅读助手，只依据提供的原文回答，不编造情节。" } + " 回答末尾请列出引用书名与章节。"),
                "user" to "【原文片段】\n$context\n\n【问题】$question\n\n请用中文回答，200 字以内。"
            )
        )
        Ai.Answer(answer, refs)
    }

    // ---------------- #10 AI 辅助文本清洗（离线规则兜底） ----------------

    private val adLines = Regex(
        "^\\s*(?:请记住本书|最新网址|笔趣阁|一秒记住|手机用户请|本章未完|求月票|求推荐票|加入书签|首发网站|www\\.|http[s]?://).*$",
        RegexOption.IGNORE_CASE
    )

    fun cleanText(text: String, replaceRules: String = ""): String {
        var out = text.replace("\r\n", "\n").replace('\r', '\n')
            .lines().filter { it.isNotBlank() && !adLines.matches(it) }
            .joinToString("\n")
        out = out.replace(Regex("[ \\t]{2,}"), " ").replace(Regex("\\n{3,}"), "\n\n")
        replaceRules.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.forEach { rule ->
            val parts = rule.split(Regex("\\s*(?:=>|=|→)\\s*"), limit = 2)
            if (parts.size == 2) {
                out = runCatching { out.replace(Regex(parts[0]), parts[1]) }.getOrDefault(out)
            }
        }
        return out.trim()
    }

    // ---------------- #19 简繁转换 / 乱码修复 ----------------

    private val s2t = mapOf(
        '书' to '書', '读' to '讀', '页' to '頁', '图' to '圖', '关' to '關', '发' to '發', '现' to '現',
        '这' to '這', '个' to '個', '们' to '們', '来' to '來', '时' to '時', '为' to '為', '说' to '說',
        '语' to '語', '题' to '題', '记' to '記', '笔' to '筆', '边' to '邊', '过' to '過', '还' to '還',
        '将' to '將', '对' to '對', '导' to '導', '视' to '視', '觉' to '覺', '应' to '應', '该' to '該',
        '万' to '萬', '与' to '與', '风' to '風', '云' to '雲', '电' to '電', '话' to '話', '声' to '聲',
        '车' to '車', '马' to '馬', '鸟' to '鳥', '龙' to '龍', '国' to '國', '学' to '學', '国' to '國',
        '体' to '體', '从' to '從', '会' to '會', '东' to '東', '头' to '頭', '长' to '長', '门' to '門',
        '闻' to '聞', '间' to '間', '里' to '裡', '后' to '後', '只' to '隻', '干' to '幹', '几' to '幾'
    )

    fun toTraditional(text: String): String = text.map { s2t[it] ?: it }.joinToString("")

    /** 常见"UTF-8 被当 GBK 读"造成的乱码：尝试按字节回退重解。 */
    fun repairMojibake(text: String): String {
        if (!text.contains(Regex("[ÃÂåæçèéêëìíîïðñòóôõö]"))) return text
        return runCatching {
            String(text.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
        }.getOrDefault(text)
    }

    // ---------------- #04 AI 辅助生成 / 修复书源规则 ----------------

    suspend fun repairSource(cfg: Ai.Cfg, source: BookSource, sampleHtml: String): BookSource? =
        withContext(Dispatchers.IO) {
            if (!cfg.ready) return@withContext null
            val current = AppJson.encodeToString(BookSource.serializer(), source)
            val raw = Ai.chat(
                cfg,
                listOf(
                    "system" to "你是 Legado 书源规则专家。只输出修正后的完整书源 JSON，不要解释、不要 Markdown 代码块。",
                    "user" to "原书源：\n${current.take(6000)}\n\n站点样例 HTML：\n${sampleHtml.take(8000)}\n\n" +
                        "请修正 searchUrl/ruleSearch/ruleBookInfo/ruleToc/ruleContent 中失效的选择器，保持其他字段不变。"
                ),
                temperature = 0.1
            )
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return@withContext null
            SourceService.parseSources(raw.substring(start, end + 1)).firstOrNull()
        }

    // ---------------- #12 AI 技能模板 ----------------

    fun builtinSkills(): List<com.readabook.model.AiSkill> = listOf(
        com.readabook.model.AiSkill("brief", "剧情速记", "只依据已读原文，用三句话概括本章冲突、转折与悬念，不剧透后文。", true),
        com.readabook.model.AiSkill("character", "人物动机", "分析提问中人物在本章的动机，引用两处原文佐证；没有依据就直说没有。", true),
        com.readabook.model.AiSkill("style", "写法赏析", "从叙事视角、节奏与修辞三个角度赏析本章，各引用一句原文。", true),
        com.readabook.model.AiSkill("quiz", "阅读理解", "基于已读内容出 3 道题，先不给答案；用户回答后再逐题点评。", true)
    )

    /** 技能模板注入到系统提示词前面，避免用户提示词覆盖防剧透约束。 */
    fun applySkill(persona: String, skillPrompt: String): String =
        if (skillPrompt.isBlank()) persona else "$skillPrompt\n\n边界：只引用已读章节，不剧透后文，不编造原文。"
}
