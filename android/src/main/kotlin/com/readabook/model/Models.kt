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
    val wordCount: Int = 0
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

    // ---- 阶段一/二新增：搜索并发数、TTS定时、字体大小、本地检索 ----
    /** 并发搜索的书源数量上限 */
    val searchConcurrency: Int = 8,
    /** 渐进式展示搜索结果：书源逐个返回即刷新 */
    val progressiveSearch: Boolean = true,
    /** 同一本书允许搜索并发的换源数量 */
    val maxSourcesPerSearch: Int = 40,
    /** 朗读定时停止（分钟，0=不限时） */
    val ttsSleepMinutes: Int = 0,
    /** 章节正文是否预取下一章 */
    val prefetchNextChapter: Boolean = true,
    /** 首次启动引导是否已看过 */
    val onboardingDone: Boolean = false,

    // ---- 阶段三增强（全平台对齐）----
    // 书源与搜索
    val opdsUrl: String = "",                       // #07 OPDS 目录客户端
    val sourceAuditOnImport: Boolean = true,        // #12 导入时规则安全审计
    val autoCheckChapters: Boolean = false,         // #10 后台目录巡检/新章提醒
    val searchQualitySort: Boolean = true,          // #11 搜索质量评分排序
    // 阅读体验
    val customCss: String = "",                     // #13 EPUB CSS 注入
    val verticalLayout: Boolean = false,            // #14 中文竖排
    val autoTheme: Boolean = false,                 // #18 自动日夜
    val autoScrollSpeed: Float = 0f,                // #21 自动翻页速度（字/秒，0=关）
    val findRegex: Boolean = false,                 // #23 全书搜索正则
    // AI 与知识
    val embedProvider: String = "local",            // #26 嵌入来源 local/openai
    val embedBaseUrl: String = "",                  // #26 远端 embedding 端点
    val embedApiKey: String = "",
    val indexFullBook: Boolean = false,             // #27 全书索引（关=仅已读，防剧透）
    val aiProviderPreset: String = "custom",        // #28 供应商预设
    val bilingualMode: Boolean = false,             // #32 双语对照
    val translateLang: String = "en",               // #32 目标语言
    val noteTags: String = "",                      // #34 笔记标签（逗号分隔）
    // 听书
    val ttsContinueChapters: Boolean = true,        // #41 跨章连续朗读
    val sleepFadeOut: Boolean = true,               // #43 定时结束渐弱
    val favoriteVoices: String = "",                // #42 收藏音色
    // 同步与工程
    val tlsRequired: Boolean = false,               // #45 强制 TLS
    val kosyncUrl: String = "",                     // #48 KOSync 深度兼容
    val kosyncUser: String = "",
    val kosyncPass: String = "",
    val updateChannel: String = "stable"            // #58 更新通道（差分包预留）
)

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
data class HealthReport(
    val sourceId: String,
    val ok: Boolean,
    val latencyMs: Long,
    val stage: String,
    val detail: String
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
