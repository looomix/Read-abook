// SPDX-License-Identifier: Apache-2.0
package com.readabook

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.res.painterResource
import com.readabook.core.AppLog
import com.readabook.store.Store
import com.readabook.sync.Sync
import com.readabook.ui.AppRoot
import java.io.File

fun main(args: Array<String>) {
    AppLog.install()
    val dir = File(System.getProperty("user.home"), ".readabook")
    val store = Store(dir)
    // 无界面导入：`readabook --import book.txt`，方便批量入库与自动化测试
    val importIdx = args.indexOf("--import")
    if (importIdx >= 0 && importIdx + 1 < args.size) {
        val f = File(args[importIdx + 1])
        if (!f.exists()) {
            println("文件不存在：${f.absolutePath}")
            return
        }
        val imported = runCatching { com.readabook.format.Importer.import(store, f).book }.getOrNull()
            ?: runCatching { com.readabook.library.Library.importTxt(store, f) }.getOrNull()
        if (imported == null) {
            println("导入失败：${f.absolutePath}")
        } else {
            println("已导入：${imported.title}（${imported.format}），${store.chapters(imported.id).size} 章")
        }
        store.close()
        return
    }
    val state = AppState(store)
    // 局域网接力服务：只监听本机端口，供同一 Wi-Fi 下的另一台设备拉取
    runCatching {
        if (state.settings.lanSync) {
            Sync.startLanServer(store, state.deviceId)
            state.refreshPairing(8765)
        }
    }
    application {
        Window(
            onCloseRequest = {
                // 关窗时必须保证真的能退出：任何清理抛异常都不能把窗口留在"点了没反应"的状态
                runCatching { state.flushSession() }
                runCatching { state.shutdown() }
                runCatching { Sync.stopLanServer() }
                exitApplication()
            },
            title = "Read abook",
            icon = painterResource("icon.png"),
            state = WindowState(size = DpSize(1360.dp, 900.dp))
        ) {
            AppRoot(state)
        }
    }
}
