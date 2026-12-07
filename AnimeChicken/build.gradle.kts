android {
    namespace = "com.animechicken.cs"
}

version = 1

cloudstream {
    description = "Anime and Anime Movie streaming via AnimeChicken / AllAnime API"
    authors = listOf("AnimeChicken")

    /**
     * Status: 0 = Down, 1 = Ok, 2 = Slow, 3 = Beta-only
     */
    status = 1

    tvTypes = listOf("Anime", "AnimeMovie")

    requiresResources = false
    language = "en"

    iconUrl = "https://allmanga.to/favicon.ico"
}
