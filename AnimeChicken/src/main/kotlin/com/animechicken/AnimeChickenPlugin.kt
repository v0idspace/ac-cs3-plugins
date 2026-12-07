package com.animechicken

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class AnimeChickenPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(AnimeChickenProvider())
        registerExtractorAPI(Bysekoze())
        registerExtractorAPI(WatchAnimeUns())
    }
}
