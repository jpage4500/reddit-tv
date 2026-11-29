package com.jpage4500.reddittv.manager

import com.jpage4500.reddittv.data.Feed
import com.jpage4500.reddittv.util.LoggerConfig
import com.jpage4500.reddittv.util.PlatformUtils
import io.ktor.http.*

private val log = LoggerConfig.createLogger("RedditLink")

/**
 * a reddit url the app can show itself: a post or a community's feed. see [RedditLink.parse]
 */
sealed class RedditLink {
    /** a post: [permalink] is "/r/space/comments/abc123/slug" or "/comments/abc123" */
    data class Post(val permalink: String) : RedditLink()

    data class Community(val feed: Feed) : RedditLink()

    /** a share link ("/r/space/s/AbCdE"): a redirect to the post, followed by [RedditClient.resolveLink] */
    data class Share(val url: String) : RedditLink()

    companion object {
        // the hosts reddit's pages are on. i.redd.it / v.redd.it / preview.redd.it are media, not pages
        private val HOSTS = setOf("reddit.com", "www.reddit.com", "old.reddit.com", "new.reddit.com", "np.reddit.com", "m.reddit.com", "i.reddit.com", "amp.reddit.com")
        private const val SHORT_HOST = "redd.it"

        private val ID = Regex("[A-Za-z0-9]+")
        private val NAME = Regex("[A-Za-z0-9_+]+")
        private val URL_IN_TEXT = Regex("""https?://[^\s<>"]+""")

        /** [url] as a link the app can open, or null for anything else (a user, the wiki, another site) */
        fun parse(url: String): RedditLink? {
            val parsed = runCatching { Url(url.trim()) }.getOrNull() ?: return null
            if (parsed.protocol != URLProtocol.HTTPS && parsed.protocol != URLProtocol.HTTP) return null
            val host = parsed.host.lowercase()
            val parts = parsed.segments.filter { it.isNotEmpty() }

            // redd.it/<id>: a post's short link
            if (host == SHORT_HOST) {
                val id = parts.singleOrNull()?.takeIf { ID.matches(it) } ?: return null
                return Post("/comments/$id")
            }
            if (host !in HOSTS) return null

            return when {
                // /comments/<id>[/slug[/comment]]
                parts.size >= 2 && parts[0] == "comments" && ID.matches(parts[1]) -> Post("/comments/${parts[1]}")
                // /gallery/<id>: a gallery post's own page
                parts.size == 2 && parts[0] == "gallery" && ID.matches(parts[1]) -> Post("/comments/${parts[1]}")
                parts.size >= 2 && parts[0].equals("r", ignoreCase = true) && NAME.matches(parts[1]) -> {
                    val sub = parts[1]
                    when {
                        // /r/<sub>/comments/<id>[/slug[/comment]]: a comment's link opens its post
                        parts.size >= 4 && parts[2] == "comments" && ID.matches(parts[3]) -> {
                            val slug = parts.getOrNull(4)?.let { "/$it" } ?: ""
                            Post("/r/$sub/comments/${parts[3]}$slug")
                        }
                        // /r/<sub>/s/<code>: what reddit's share button gives
                        parts.size == 4 && parts[2] == "s" -> Share(parsed.toString())
                        // /r/<sub> or /r/<sub>/<sort>
                        parts.size <= 3 && parts.getOrNull(2)?.let { it in FEED_SORTS } != false -> Community(Feed.subreddit(sub))
                        else -> null
                    }
                }
                else -> null
            }
        }

        /** the first url in shared text ("Check this out https://…"), or null */
        fun findUrl(text: String): String? = URL_IN_TEXT.find(text)?.value

        private val FEED_SORTS = setOf("hot", "new", "top", "rising", "controversial", "best")
    }
}

/**
 * opens [url]: in the app when it's a reddit post or community (see [AppEvents.openLink]), else in
 * the browser
 */
fun openLink(url: String) {
    if (RedditLink.parse(url) != null) {
        log.d("openLink: in app: $url")
        AppEvents.openLink.value = url
    } else {
        PlatformUtils.openUrl(url)
    }
}
