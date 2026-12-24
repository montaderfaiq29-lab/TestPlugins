package com.example

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

// =====================================================================
// 1) ضع رابط الموقع هنا فقط (بدون / في النهاية)
// =====================================================================
const val BASE_URL = "https://www.arabx.cam"

// =====================================================================
// 2) مسارات الأقسام (عدّلها إن كانت مختلفة في موقعك)
// =====================================================================
val SECTION_PATHS = mapOf(
    "latest" to "/",
    "best" to "/best",
    "most-viewed" to "/most-viewed"
)

private const val PLAYER_ORIGIN = "https://playeriz.com"
private const val PLAYER_REFERER = "https://playeriz.com/"
private const val USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/81.0.4044.138 Safari/537.36 OPR/68.0.3618.165"

private val SITE_HEADERS = mapOf(
    "User-Agent" to USER_AGENT,
    "Accept-Language" to "en-US,en;q=0.9,ar;q=0.8"
)

private val STREAM_HEADERS = mapOf(
    "Accept" to "*/*",
    "Origin" to PLAYER_ORIGIN,
    "Referer" to PLAYER_REFERER,
    "User-Agent" to USER_AGENT
)

class ExampleProvider : MainAPI() {
    override var mainUrl = BASE_URL.trimEnd('/')
    override var name = "Playiri Provider"
    override val hasMainPage = true
    override val hasDownloadSupport = false
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    private val siteUrl get() = BASE_URL.trimEnd('/')

    override val mainPage = listOf(
        MainPageRequest(name = "الأحدث", data = "latest"),
        MainPageRequest(name = "الأفضل", data = "best"),
        MainPageRequest(name = "الأعلى مشاهدة", data = "most-viewed")
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        val path = SECTION_PATHS[request.data] ?: "/"
        val candidates = buildList {
            if (page <= 1) {
                add("$siteUrl$path")
            } else {
                add("$siteUrl$path?page=$page")
                add("$siteUrl$path/page/$page")
                add("$siteUrl/page/$page")
            }
        }

        for (url in candidates.distinct()) {
            try {
                val doc = app.get(url, headers = SITE_HEADERS, referer = siteUrl).document
                val items = parseCards(doc)
                if (items.isNotEmpty()) {
                    return HomePageResponse(
                        listOf(HomePageList(request.name, items)),
                        hasNext = items.isNotEmpty()
                    )
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    override suspend fun search(query: String): List<SearchResponse>? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val candidates = listOf(
            "$siteUrl/?s=$encoded",
            "$siteUrl/search?q=$encoded",
            "$siteUrl/search/$encoded"
        )
        for (url in candidates) {
            try {
                val doc = app.get(url, headers = SITE_HEADERS, referer = siteUrl).document
                val items = parseCards(doc)
                if (items.isNotEmpty()) return items
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, headers = SITE_HEADERS, referer = siteUrl).document

        val title = extractTitle(doc) ?: return null
        val poster = extractPoster(doc)
        val plot = extractPlot(doc)

        val watchUrl = extractWatchOrPlayerUrl(doc, url)
        val episodeLinks = extractEpisodes(doc, url)
        return if (episodeLinks.size > 1) {
            val episodes = episodeLinks.mapIndexed { index, pair ->
                val ep = newEpisode(pair.second)
                ep.name = pair.first.ifBlank { "الحلقة ${index + 1}" }
                ep.season = 1
                ep.episode = index + 1
                ep
            }
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes).apply {
                this.posterUrl = poster
                this.plot = plot
            }
        } else {
            val playData = episodeLinks.firstOrNull()?.second ?: watchUrl ?: url
            newMovieLoadResponse(title, url, TvType.Movie, playData).apply {
                this.posterUrl = poster
                this.plot = plot
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val foundM3u8 = linkedSetOf<String>()
        val urlsToScan = linkedSetOf<String>()
        val subtitlesFound = linkedSetOf<String>()

        urlsToScan.add(data)

        try {
            val resp = app.get(data, headers = SITE_HEADERS, referer = siteUrl)
            val normalized = normalizeText(resp.text)
            extractFromText(normalized, foundM3u8, subtitlesFound)

            val doc = resp.document
            collectEmbedAndMediaUrls(doc, data, urlsToScan)
            collectInlineScripts(doc, foundM3u8, subtitlesFound)
        } catch (_: Exception) {
        }

        val queue = urlsToScan.toMutableList()
        var scanned = 0
        while (queue.isNotEmpty() && scanned < 8 && foundM3u8.isEmpty()) {
            val target = queue.removeAt(0)
            if (target.isBlank()  target.startsWith("javascript:")  target.startsWith("data:")) continue
            if (foundM3u8.contains(target)) continue

            scanned++
            try {
                val resp = app.get(
                    target,
                    headers = SITE_HEADERS + mapOf(
                        "Origin" to PLAYER_ORIGIN,
                        "Referer" to PLAYER_REFERER
                    ),
                    referer = PLAYER_REFERER
                )
                val raw = resp.text
                val normalized = normalizeText(raw)
                extractFromText(normalized, foundM3u8, subtitlesFound)

                if (resp.url.contains(".m3u8", ignoreCase = true)) {
                    foundM3u8.add(resp.url)
                }

                val doc = resp.document
                collectEmbedAndMediaUrls(doc, target, urlsToScan)
                queue.addAll(urlsToScan.filter { it !in queue && it != target })
            } catch (_: Exception) {
            }
        }

        if (foundM3u8.isEmpty()) {
            val combinedText = try {
                normalizeText(app.get(data, headers = SITE_HEADERS, referer = siteUrl).text)
            } catch (_: Exception) {
                ""
            }
            rebuildFromHashes(combinedText, foundM3u8)
        }

        val sortedLinks = foundM3u8.distinct().sortedWith(
            compareByDescending<String> { it.contains("master.m3u8", true) }
                .thenByDescending { it.contains("index-", true) }
        )

        var added = false

        for (link in sortedLinks) {
            val valid = if (link.contains("master.m3u8", true) || link.contains("index-", true)) {
                true
            } else {
                isWorkingM3u8(link)
            }
            if (valid) {
                callback.invoke(
                    newExtractorLink(
                        source = this.name,
                        name = if (link.contains("master.m3u8", true)) "HLS Master (Auto)" else "HLS Stream",
                            url = link,
                        type = ExtractorLinkType.M3U8
                    ) {
                        this.referer = PLAYER_REFERER
                        this.quality = Qualities.Unknown.value
                        this.headers = STREAM_HEADERS
                    }
                )
                added = true
            }
        }

        for (sub in subtitlesFound) {
            val lang = if (sub.contains(".ar.", true) || sub.contains("arabic", true)) "Arabic" else "English"
            subtitleCallback.invoke(SubtitleFile(lang, sub))
        }

        return added
    }

    private fun parseCards(doc: Document): List<SearchResponse> {
        val results = linkedMapOf<String, SearchResponse>()

        val cardSelectors = listOf(
            "article", ".movie-item", ".film-item", ".item", ".card",
            ".post-item", ".video-item", "div[class*=movie]", "div[class*=film]",
            "div[class*=item]", "li[class*=item]", ".grid-item"
        )

        for (selector in cardSelectors) {
            for (element in doc.select(selector)) {
                parseCardElement(element, results)
            }
        }

        if (results.isEmpty()) {
            for (a in doc.select("a[href]")) {
                val img = a.selectFirst("img") ?: a.parent()?.selectFirst("img")
                if (img != null) {
                    parseAnchorAsCard(a, img, results)
                }
            }
        }

        return results.values.toList()
    }

    private fun parseCardElement(element: Element, results: MutableMap<String, SearchResponse>) {
        val a = element.selectFirst("a[href]") ?: return
        val img = element.selectFirst("img") ?: return
        parseAnchorAsCard(a, img, results)
    }

    private fun parseAnchorAsCard(a: Element, img: Element, results: MutableMap<String, SearchResponse>) {
        val href = a.absUrl("href").ifBlank { a.attr("href") }
        if (href.isBlank() || !href.startsWith("http")) return
        if (href == siteUrl  href.contains("/category/")  href.contains("/genre/") || href.contains("/tag/")) return

        val title = extractCardTitle(a, img)
        if (title.isBlank() || title.length < 2) return

        val poster = extractImageUrl(img) ?: a.parent()?.selectFirst("img")?.let { extractImageUrl(it) }
        val isSeries = href.contains("series", true) ||
            href.contains("season", true) ||
            href.contains("episode", true) ||
            title.contains("مسلسل") ||
            title.contains("حلقة")

        val existing = results[href]
        if (existing == null) {
            val response = if (isSeries) {
                newTvSeriesSearchResponse(title, href, this)
            } else {
                newMovieSearchResponse(title, href, this)
            }
            response.posterUrl = poster
            results[href] = response
        } else if (existing.posterUrl.isNullOrBlank() && poster != null) {
            existing.posterUrl = poster
        }
    }

    private fun extractCardTitle(a: Element, img: Element): String {
        return listOfNotNull(
            img.attr("alt").takeIf { it.isNotBlank() },
            a.selectFirst(".title, .name, h2, h3, h4")?.text()?.takeIf { it.isNotBlank() },
            a.attr("title").takeIf { it.isNotBlank() },
            a.text().takeIf { it.isNotBlank() }
        ).firstOrNull()?.trim() ?: ""
    }

    private fun extractImageUrl(img: Element): String? {
        val candidates = listOf(
            img.absUrl("src"),
            img.absUrl("data-src"),
            img.absUrl("data-lazy-src"),
            img.attr("src"),
            img.attr("data-src"),
            img.attr("data-lazy-src")
        )
        return candidates.firstOrNull { it.startsWith("http") }
    }

    
