// SPDX-License-Identifier: Apache-2.0
package com.readabook.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val AppJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
    explicitNulls = false
}

/** Legado 兼容的书源结构：字段名保持原样，可直接吃下现成书源。 */
@Serializable
data class BookSource(
    @SerialName("bookSourceUrl") val url: String = "",
    @SerialName("bookSourceName") val name: String = "",
    @SerialName("bookSourceGroup") val group: String? = null,
    @SerialName("bookSourceType") val type: Int = 0,
    @SerialName("enabled") val enabled: Boolean = true,
    @SerialName("enabledExplore") val enabledExplore: Boolean = true,
    @SerialName("header") val header: String? = null,
    @SerialName("loginUrl") val loginUrl: String? = null,
    @SerialName("searchUrl") val searchUrl: String? = null,
    @SerialName("exploreUrl") val exploreUrl: String? = null,
    @SerialName("bookUrlPattern") val bookUrlPattern: String? = null,
    @SerialName("customOrder") val customOrder: Int = 0,
    @SerialName("weight") val weight: Int = 0,
    @SerialName("jsLib") val jsLib: String? = null,
    @SerialName("concurrentRate") val concurrentRate: String? = null,
    @SerialName("ruleSearch") val ruleSearch: RuleSearch? = null,
    @SerialName("ruleExplore") val ruleExplore: RuleSearch? = null,
    @SerialName("ruleBookInfo") val ruleBookInfo: RuleBookInfo? = null,
    @SerialName("ruleToc") val ruleToc: RuleToc? = null,
    @SerialName("ruleContent") val ruleContent: RuleContent? = null,
    // 本地元数据（不回写 Legado 格式）
    val localId: String = "",
    val addedAt: Long = 0L,
    val health: String = "unknown",
    val lastCheckAt: Long = 0L,
    val failCount: Int = 0,
    val fingerprint: String = "",
    val version: Int = 1,
    val note: String = ""
) {
    val origin: String get() = url.substringAfter("://").substringBefore("/").substringBefore(":")
}

@Serializable
data class RuleSearch(
    val checkKeyWord: String? = null,
    val bookList: String? = null,
    val name: String? = null,
    val author: String? = null,
    val intro: String? = null,
    val kind: String? = null,
    val lastChapter: String? = null,
    val updateTime: String? = null,
    val bookUrl: String? = null,
    val coverUrl: String? = null,
    val wordCount: String? = null
)

@Serializable
data class RuleBookInfo(
    val init: String? = null,
    val name: String? = null,
    val author: String? = null,
    val intro: String? = null,
    val kind: String? = null,
    val lastChapter: String? = null,
    val updateTime: String? = null,
    val coverUrl: String? = null,
    val tocUrl: String? = null,
    val wordCount: String? = null,
    val canReName: String? = null
)

@Serializable
data class RuleToc(
    val preUpdateJs: String? = null,
    val chapterList: String? = null,
    val chapterName: String? = null,
    val chapterUrl: String? = null,
    val formatJs: String? = null,
    val isVolume: String? = null,
    val isVip: String? = null,
    val updateTime: String? = null,
    val nextTocUrl: String? = null
)

@Serializable
data class RuleContent(
    val content: String? = null,
    val title: String? = null,
    val nextContentUrl: String? = null,
    val webJs: String? = null,
    val sourceRegex: String? = null,
    val replaceRegex: String? = null,
    val imageStyle: String? = null,
    val payAction: String? = null
)

enum class BookKind { ONLINE, LOCAL }

@Serializable
data class Book(
    val id: String,
    val title: String,
    val author: String = "",
    val cover: String = "",
    val intro: String = "",
    val kind: BookKind = BookKind.ONLINE,
    val sourceId: String = "",
    val originUrl: String = "",
    val tocUrl: String = "",
    val groupId: String = "默认",
    val localPath: String = "",
    val lastChapter: String = "",
    val wordCount: String = "",
    val status: String = "",
    /** 导入格式：TXT / MD / EPUB / PDF / MOBI / AZW3 / FB2 / CHM */
    val format: String = "TXT",
    /** 是否含富文本（插图 / 内联样式） */
    val rich: Boolean = false,
    val addedAt: Long = 0L,
    val lastReadAt: Long = 0L
)

@Serializable
data class Chapter(
    val bookId: String,
    val index: Int,
    val title: String,
    val url: String = "",
    val volume: Boolean = false,
    val wordCount: Int = 0,
    /** 富文本章节的本地 HTML 文件（EPUB 插图等） */
    val htmlPath: String = ""
)

@Serializable
data class Progress(
    val bookId: String,
    val chapterIndex: Int = 0,
    val charOffset: Int = 0,
    val paraHash: String = "",
    val percent: Float = 0f,
    val deviceId: String = "",
    val updatedAt: Long = 0L
)

@Serializable
data class Note(
    val id: String,
    val bookId: String,
    val chapterIndex: Int,
    val chapterTitle: String = "",
    val startOffset: Int = 0,
    val endOffset: Int = 0,
    val text: String = "",
    val content: String = "",
    val color: String = "#C8A24A",
    /** note=普通笔记，highlight=划线高亮 */
    val kind: String = "note",
    val createdAt: Long = 0L
)

/** 书签：章节 + 字符偏移，改字号不丢。 */
@Serializable
data class Bookmark(
    val id: String,
    val bookId: String,
    val chapterIndex: Int,
    val charOffset: Int = 0,
    val label: String = "",
    val createdAt: Long = 0L
)

@Serializable
data class Settings(
    val fontSize: Float = 19f,
    val lineHeight: Float = 1.9f,
    val paragraphSpacing: Float = 0.8f,
    val fontFamily: String = "serif",
    val theme: String = "paper",
    val pageMode: String = "cover",
    val textAlignJustify: Boolean = true,
    val indent: Boolean = true,
    val ttsEngine: String = "system",
    val ttsVoice: String = "",
    val ttsRate: Float = 1.0f,
    val ttsRoleSwitch: Boolean = true,
    val aiBaseUrl: String = "",
    val aiApiKey: String = "",
    val aiModel: String = "",
    val aiEmbedModel: String = "",
    val aiPersona: String = "你是一位耐心的中文伴读：回答控制在 150 字内，先给结论，再引用原文，不剧透当前进度之后的剧情。",
    val webdavUrl: String = "",
    val webdavUser: String = "",
    val webdavPass: String = "",
    val lanSync: Boolean = true,
    val autoCheckSource: Boolean = true,
    val checkIntervalHours: Int = 12,
    val deviceId: String = "",
    val fontPath: String = "",
    val columns: Int = 1,
    val marginH: Float = 72f,
    val syncEncryptPass: String = "",
    val personaPreset: String = "伴读",
    val language: String = "zh",
    val updateFeed: String = "",

    // ---- 阅读体验（路线图二期/三期） ----
    val zenMode: Boolean = false,
    val typewriterMode: Boolean = false,
    val readingRuler: Boolean = false,
    val stickyTitle: Boolean = true,
    val volumeFold: Boolean = true,
    val privacyMode: Boolean = false,
    val keyBindings: String = "",

    // ---- 文本工具 ----
    val convertTraditional: Boolean = false,
    val replaceRules: String = "",
    val cleanupRules: String = "",

    // ---- AI 增强 ----
    val localEmbedding: Boolean = true,
    val aiSkills: String = "",
    val activeSkill: String = "",
    val citationStrict: Boolean = true,

    // ---- 听书增强 ----
    val sleepMinutes: Int = 0,
    val ttsFilters: String = "",
    val roleVoices: String = "",

    // ---- 同步增强 ----
    val autoSync: Boolean = false,
    val autoSyncMinutes: Int = 15,
    val backupIncludeLocalBooks: Boolean = true,

    // ---- 更新闭环 ----
    val autoDownloadUpdate: Boolean = false
)

/** AI 技能：一段可复用的提示词模板。 */
@Serializable
data class AiSkill(
    val id: String,
    val name: String,
    val prompt: String,
    val builtin: Boolean = false
)

/** 同步冲突记录：用户可选择保留本地或远端。 */
@Serializable
data class SyncConflict(
    val id: String,
    val entity: String,
    val label: String,
    val local: String,
    val remote: String,
    val at: Long = 0L
)

/** 知识图谱节点/边：由已读章节中的人物共现推导。 */
@Serializable
data class GraphNode(val id: String, val label: String, val weight: Int = 1)

@Serializable
data class GraphEdge(val from: String, val to: String, val weight: Int = 1)

@Serializable
data class KnowledgeGraph(val nodes: List<GraphNode>, val edges: List<GraphEdge>)

/** 人物卡：由 LLM 从已读章节里抽取，只存本机。 */@Serializable
data class CharacterCard(
    val id: String,
    val bookId: String,
    val name: String,
    val role: String = "",
    val traits: String = "",
    val quote: String = "",
    val chapterIndex: Int = 0,
    val createdAt: Long = 0L
)

@Serializable
data class SearchResult(
    val sourceId: String,
    val sourceName: String,
    val name: String,
    val author: String,
    val cover: String,
    val intro: String,
    val bookUrl: String,
    val lastChapter: String,
    val kind: String
)

/** 解析 LLM 人物 JSON 用的宽松 DTO：字段可能缺失或带 null。 */
@Serializable
data class CharCardDto(
    val name: String = "",
    val role: String? = null,
    val traits: String? = null,
    val quote: String? = null
)
