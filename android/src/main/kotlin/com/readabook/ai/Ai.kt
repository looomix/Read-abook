// SPDX-License-Identifier: Apache-2.0
package com.readabook.ai

import com.readabook.model.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Android 端 AI 伴读：走 OpenAI 兼容协议（/chat/completions）。
 * 本地优先：baseUrl 可指向 Ollama / LM Studio 等本机服务，Key 可留空。
 * 所有请求在 IO 线程执行，带超时与错误归类，失败时返回可读提示而非抛异常。
 */
object Ai {

    data class Cfg(
        val baseUrl: String,
        val apiKey: String,
        val model: String,
        val persona: String
    ) {
        val ready: Boolean get() = baseUrl.isNotBlank()
    }

    data class Answer(val ok: Boolean, val text: String)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 针对当前章节提问。context 为当前章节正文（自动截断），question 为用户问题。
     * 采用"先结论后引用、不剧透"的人设（可在设置里改）。
     */
    suspend fun ask(
        cfg: Cfg,
        context: String,
        question: String,
        history: List<Pair<String, String>> = emptyList()
    ): Answer = withContext(Dispatchers.IO) {
        if (!cfg.ready) return@withContext Answer(false, "请先在设置里填写 AI 服务地址（支持 Ollama 等本地服务）。")
        if (question.isBlank()) return@withContext Answer(false, "问题不能为空。")

        val base = cfg.baseUrl.trim().trimEnd('/')
        val endpoint = if (base.endsWith("/v1")) "$base/chat/completions" else "$base/v1/chat/completions"
        val trimmedContext = context.take(6000)

        val messages = buildJsonArray {
            add(buildJsonObject {
                put("role", "system")
                put("content", cfg.persona.ifBlank {
                    "你是耐心伴读，回答控制在150字内，先给结论再引用原文，不剧透。"
                })
            })
            if (trimmedContext.isNotBlank()) {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", "以下是当前章节内容，仅作为回答依据：\n$trimmedContext")
                })
            }
            history.takeLast(6).forEach { (role, content) ->
                add(buildJsonObject { put("role", role); put("content", content) })
            }
            add(buildJsonObject { put("role", "user"); put("content", question) })
        }

        val body = buildJsonObject {
            put("model", cfg.model.ifBlank { "qwen2.5:3b" })
            put("messages", messages)
            put("temperature", 0.4)
        }.toString()

        try {
            val builder = Request.Builder()
                .url(endpoint)
                .header("Content-Type", "application/json")
            if (cfg.apiKey.isNotBlank()) builder.header("Authorization", "Bearer ${cfg.apiKey}")
            val req = builder.post(body.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            client.newCall(req).execute().use { resp ->
                val payload = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = runCatching {
                        json.parseToJsonElement(payload).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                    }.getOrNull()
                    return@withContext Answer(false, "AI 服务返回 ${resp.code}：${detail ?: payload.take(120)}")
                }
                val text = runCatching {
                    json.parseToJsonElement(payload).jsonObject["choices"]!!.jsonArray[0]
                        .jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.content
                }.getOrNull()
                if (text.isNullOrBlank()) Answer(false, "AI 没有返回内容，请检查模型名是否正确。")
                else Answer(true, text.trim())
            }
        } catch (e: Exception) {
            Answer(false, "连接 AI 服务失败：${e.message ?: "未知错误"}。若用本机 Ollama，请确认地址是 http://<本机IP>:11434 且已翻墙无关的局域网可达。")
        }
    }

    /** 简单连通性测试，供设置页“测试连接”按钮使用 */
    suspend fun test(cfg: Cfg): Answer = withContext(Dispatchers.IO) {
        if (!cfg.ready) return@withContext Answer(false, "请先填写服务地址。")
        val base = cfg.baseUrl.trim().trimEnd('/')
        val url = if (base.endsWith("/v1")) "$base/models" else "$base/v1/models"
        try {
            val builder = Request.Builder().url(url)
            if (cfg.apiKey.isNotBlank()) builder.header("Authorization", "Bearer ${cfg.apiKey}")
            client.newCall(builder.get().build()).execute().use { resp ->
                if (resp.isSuccessful) Answer(true, "连接成功")
                else Answer(false, "返回 ${resp.code}，请检查地址与密钥。")
            }
        } catch (e: Exception) {
            Answer(false, "无法连接：${e.message ?: "未知错误"}")
        }
    }
}
