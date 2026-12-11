// SPDX-License-Identifier: Apache-2.0
package com.readabook.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.readabook.AppState

/**
 * 阶段三增强工具面板（桌面端）。
 * 汇总书源审计 / 网页剪藏 / OPDS 客户端 / 诊断等实用入口。
 */
@Composable
fun EnhancedToolsSection(state: AppState) {
    Panel(Modifier.fillMaxWidth()) {
        Text("增强工具箱", style = MaterialTheme.typography.titleMedium)
        Text("网页剪藏、OPDS 订阅、规则安全审计", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        Spacer(Modifier.height(12.dp))

        // #08 网页剪藏
        var url by remember { mutableStateOf("") }
        var clipTitle by remember { mutableStateOf("") }
        Text("网页剪藏 / URL 转书", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, placeholder = { Text("https://example.com/article") }, shape = RoundedCornerShape(9.dp))
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = clipTitle, onValueChange = { clipTitle = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, placeholder = { Text("书名（留空取域名）") }, shape = RoundedCornerShape(9.dp))
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = { state.webClip(url, clipTitle) }, shape = RoundedCornerShape(9.dp)) {
            Text("剪藏为本地书")
        }
        Spacer(Modifier.height(16.dp))

        // #07 OPDS 客户端
        Text("OPDS 目录客户端", style = MaterialTheme.typography.titleSmall)
        Text("在设置 → 搜索与书源 → OPDS 目录地址填入地址后抓取", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        OutlinedButton(onClick = { state.fetchOpds() }, shape = RoundedCornerShape(9.dp)) { Text("抓取 OPDS 目录") }
        if (state.opdsEntries.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                state.opdsEntries.take(30).forEach { e ->
                    Text("· ${e.title}${if (e.author.isNotBlank()) " — ${e.author}" else ""}",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        // #12 规则安全审计
        Text("书源安全审计", style = MaterialTheme.typography.titleSmall)
        var auditText by remember { mutableStateOf("") }
        OutlinedButton(onClick = {
            auditText = state.currentBook?.let { book ->
                val src = state.sources.firstOrNull { it.localId == book.sourceId }
                if (src != null) state.auditSourceText(src) else "当前书没有关联在线书源"
            } ?: "先打开一本在线书"
        }, shape = RoundedCornerShape(9.dp)) { Text("审计当前书的书源") }
        if (auditText.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(auditText, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
        }
        Spacer(Modifier.height(16.dp))

        // #11 + #57
        Row {
            OutlinedButton(onClick = { state.reRankSearchResults() }, shape = RoundedCornerShape(9.dp)) {
                Text("搜索结果质量重排")
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { state.exportDiagnosticsEnhanced() }, shape = RoundedCornerShape(9.dp)) {
                Text("导出诊断报告")
            }
        }
        Spacer(Modifier.height(16.dp))

        // #36 阅读周报
        Text("知识输出", style = MaterialTheme.typography.titleSmall)
        Row {
            OutlinedButton(onClick = {
                pickSaveFile("reading-weekly", "md")?.let { state.exportWeeklyReport(it) }
            }, shape = RoundedCornerShape(9.dp)) { Text("导出周报") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = {
                pickSaveFile("notes", "tsv")?.let { state.exportAnnotationsEnhanced(it, "anki") }
            }, shape = RoundedCornerShape(9.dp)) { Text("导出 Anki") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = {
                pickSaveFile("notes", "md")?.let { state.exportAnnotationsEnhanced(it, "obsidian") }
            }, shape = RoundedCornerShape(9.dp)) { Text("导出 Obsidian") }
        }
    }
}
