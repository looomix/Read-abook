// SPDX-License-Identifier: Apache-2.0
package com.readabook.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {

    private lateinit var ui: AppUi

    private val pickTxt = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { ui.importTxt(uri) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        ui = AppUi(this)
        // #50：从"继续阅读"快捷方式进入时，自动打开上次读的书
        if (intent?.action == "resume_reading") {
            ui.books.firstOrNull()?.let { runCatching { ui.openBook(it) } }
        }
        setContent {
            AppRoot(ui, onPickTxt = { pickTxt.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) })
        }
    }

    override fun onDestroy() {
        runCatching { ui.shutdown() }
        super.onDestroy()
    }
}
