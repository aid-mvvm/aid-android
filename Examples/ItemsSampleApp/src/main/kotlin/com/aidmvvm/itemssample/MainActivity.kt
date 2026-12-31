package com.aidmvvm.itemssample

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

class MainActivity : ComponentActivity() {
    private lateinit var controller: ItemsSampleController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = ItemsSampleController()

        intent?.dataString?.let { deepLink ->
            controller.openDeepLink(deepLink)
        }

        setContent {
            ItemsSampleRoot(controller = controller)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.dataString?.let { deepLink ->
            controller.openDeepLink(deepLink)
        }
    }

    override fun onDestroy() {
        if (::controller.isInitialized) {
            controller.close()
        }
        super.onDestroy()
    }
}
