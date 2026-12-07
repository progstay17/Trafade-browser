package com.trafade.browser

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import com.trafade.browser.ui.TrafadeRoot

class MainActivity : ComponentActivity() {

    private lateinit var state: TrafadeState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = TrafadeState(application)
        intent?.let { handleIntent(it) }
        setContent {
            BackHandler(enabled = true) {
                when {
                    state.screen != Screen.BROWSER -> state.showBrowser()
                    state.canGoBack -> state.goBack()
                    else -> finish()
                }
            }
            TrafadeRoot(state)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onPause() {
        state.persistSession()
        super.onPause()
    }

    override fun onDestroy() {
        state.dispose()
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent) {
        intent.data?.takeIf { it.scheme == "trafade" }?.let { state.handleDeepLink(it) }
    }
}
