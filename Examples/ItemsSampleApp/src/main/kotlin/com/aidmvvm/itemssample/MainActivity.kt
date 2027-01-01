package com.aidmvvm.itemssample

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

class MainActivity : ComponentActivity() {
    internal lateinit var controller: ItemsSampleController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val demoTourEnabled = intent?.getBooleanExtra(DEMO_TOUR_EXTRA, false) == true
        controller = if (demoTourEnabled) {
            val json = assets.open("demo_tour.json").bufferedReader().use { it.readText() }
            ItemsSampleController(demoTour = DemoTour(json))
        } else {
            ItemsSampleController()
        }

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

    companion object {
        const val DEMO_TOUR_EXTRA = "com.aidmvvm.itemssample.DEMO_TOUR"
    }

    override fun onDestroy() {
        if (::controller.isInitialized) {
            controller.close()
        }
        super.onDestroy()
    }
}
