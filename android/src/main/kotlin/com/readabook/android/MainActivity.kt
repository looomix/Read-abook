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
        setContent {
            AppRoot(ui, onPickTxt = { pickTxt.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) })
        }
    }

    override fun onDestroy() {
        runCatching { ui.shutdown() }
        super.onDestroy()
    }
}
