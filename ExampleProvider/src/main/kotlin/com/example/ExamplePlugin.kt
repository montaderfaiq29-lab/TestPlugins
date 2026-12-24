package com.example

import android.content.Context
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class ExamplePlugin : BasePlugin() {
    override fun load(context: Context) {
        registerMainAPI(ExampleProvider())
    }
}
