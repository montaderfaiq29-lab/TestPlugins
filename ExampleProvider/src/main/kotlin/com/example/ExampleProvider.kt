val domains = listOf("https://s1.playiri.com", "https://oro4.xyz")

        pathRegex.findAll(text).forEach { m ->
            val dir1 = m.groupValues[1]
            val dir2 = m.groupValues[2]
            val hash = m.groupValues[3]
            domains.forEach { domain ->
                foundM3u8.add("$domain/hls2/$dir1/$dir2/${hash}_n/index-v1-a1.m3u8")
            }
        }

        val hashes = linkedSetOf<String>()
        hash12Regex.findAll(text).forEach { hashes.add(it.groupValues[1]) }
        thumbHashRegex.findAll(text).forEach { hashes.add(it.groupValues[1]) }

        hashes.forEach { hash ->
            domains.forEach { domain ->
                foundM3u8.add("$domain/hls2/01/00001/${hash}_n/index-v1-a1.m3u8")
            }
        }
    }

    private fun collectEmbedAndMediaUrls(doc: Document, baseUrl: String, urlsToScan: MutableSet<String>) {
        val selectors = listOf(
            "iframe[src]", "iframe[data-src]", "embed[src]", "video[src]",
            "video source[src]", "source[src]", "object[data]"
        )
        for (sel in selectors) {
            for (el in doc.select(sel)) {
                val url = el.absUrl("src").ifBlank { el.absUrl("data-src") }
                    .ifBlank { el.absUrl("data") }
                    .ifBlank { el.attr("src") }
                if (url.startsWith("http") && url != baseUrl) {
                    urlsToScan.add(url)
                }
            }
        }
    }

    private fun collectInlineScripts(
        doc: Document,
        foundM3u8: MutableSet<String>,
        subtitlesFound: MutableSet<String>
    ) {
        for (script in doc.select("script")) {
            val content = normalizeText(script.data())
            if (content.isBlank()) continue
            if (
                content.contains("m3u8", true) ||
                content.contains("playiri", true) ||
                content.contains("playeriz", true) ||
                content.contains("hls2", true)
            ) {
                extractFromText(content, foundM3u8, subtitlesFound)
            }
        }
    }

    private suspend fun isWorkingM3u8(url: String): Boolean {
        return try {
            val resp = app.get(url, headers = STREAM_HEADERS, referer = PLAYER_REFERER)
            if (resp.code !in 200..299) return false
            val text = resp.text.trimStart()
            text.startsWith("#EXTM3U") ||
                resp.headers["content-type"]?.contains("mpegurl", ignoreCase = true) == true
        } catch (_: Exception) {
            false
        }
    }
}
