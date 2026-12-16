package com.jpage4500.reddittv.ui.screen

import androidx.compose.runtime.*
import com.jpage4500.reddittv.data.*
import com.jpage4500.reddittv.manager.RedditClient
import com.jpage4500.reddittv.util.DateUtils
import com.jpage4500.reddittv.util.LoggerConfig
import com.jpage4500.reddittv.util.SettingsManager
import com.jpage4500.reddittv.util.ToastManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.*
import reddittv.composeapp.generated.resources.*

private val log = LoggerConfig.createLogger("FeedState")

/**
 * the posts of one [Feed], paged as the user scrolls. lives as long as the screen (see
 * [rememberFeedState]) so going back from a post keeps the position and the pages loaded
 */
class FeedState(
    val feed: Feed,
    val sort: FeedSort,
    private val scope: CoroutineScope,
) {
    // what the feed shows: [loaded] minus what the hide settings filter out
    val posts = mutableStateListOf<Post>()
    // every post loaded so far, so a changed hide setting re-filters without a reload
    private val loaded = mutableListOf<Post>()
    private var hidePinned = SettingsManager.getBoolean(AppPref.HIDE_PINNED)
    private var hideNoMedia = SettingsManager.getBoolean(AppPref.HIDE_NO_MEDIA)
    // a mostly-text feed (r/programming): "hide posts without media" would leave it nearly empty,
    // so this feed shows them anyway
    private var isMostlyText = false
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var isEnd by mutableStateOf(false)
        private set
    // the last few pages were all hidden by the settings: stop paging in on our own until asked
    // (a feed like r/programming with "hide posts without media" would otherwise page forever)
    var isStalled by mutableStateOf(false)
        private set
    // a [refresh] is fetching the first page again, with the old posts still showing
    var isRefreshing by mutableStateOf(false)
        private set
    // bumped each time a [refresh] replaces the posts: the screens go back to the top
    var refreshCount by mutableStateOf(0)
        private set
    // posts [checkForNew] put above the ones showing, not yet scrolled up to: the "new posts" card
    var newCount by mutableStateOf(0)
        private set
    // when the first page last arrived. see [isStale]
    private var loadedAtMs = 0L

    private var after: String? = null
    // top: which of [TOP_RANGES] is being paged. when today's top runs out the feed carries on into
    // the week's (then month, year, all time), skipping posts it already has
    private var topRange = 0
    private var job: Job? = null

    /**
     * load the feed again from the first page. with posts showing they stay until the new page
     * arrives (and stay put if it fails); with none (an error, still loading) it starts over
     */
    fun refresh() {
        job?.cancel()
        isLoading = false
        isRefreshing = false
        if (posts.isEmpty()) {
            reset()
            loadMore()
        } else {
            load(MAX_PAGES, isFresh = true)
        }
    }

    /**
     * back in the app after a while (if [isStale]): fetch the first page again and put the posts
     * not seen yet on top, leaving the ones showing — and the place in them — as they are.
     * [newCount] counts them for the "new posts" card
     */
    fun checkForNew() {
        if (posts.isEmpty() || isLoading || !isStale()) return
        isLoading = true
        error = null
        job = scope.launch {
            RedditClient.getFeed(feed, sort, null, TOP_RANGES.first())
                .onSuccess { page ->
                    loadedAtMs = DateUtils.nowMs()
                    val ids = loaded.mapTo(HashSet()) { it.id }
                    val added = page.posts.filter { it.id !in ids }
                    loaded.addAll(0, added)
                    val shown = added.filter { isShown(it) }
                    posts.addAll(0, shown)
                    newCount += shown.size
                    log.d("checkForNew: ${feed.path}: +${added.size}, shown:${shown.size}, total:${posts.size}")
                }
                // nothing new to show is all a failure means here: the posts showing stay put
                .onFailure { log.e("checkForNew: ${feed.path}: ${it.message}") }
            isLoading = false
        }
    }

    /** the new posts have been scrolled up to (or passed over): the card goes */
    fun clearNew() {
        newCount = 0
    }

    /** the first page arrived more than [maxAgeMs] ago */
    fun isStale(maxAgeMs: Long = STALE_MS): Boolean =
        loadedAtMs > 0 && DateUtils.nowMs() - loadedAtMs > maxAgeMs

    private fun reset() {
        posts.clear()
        loaded.clear()
        after = null
        topRange = 0
        isEnd = false
        isStalled = false
        isMostlyText = false
        newCount = 0
    }

    /** the user asked for more (the "Load more" button): resumes paging after [isStalled] */
    fun loadMoreAnyway() {
        isStalled = false
        loadMore()
    }

    /**
     * the next page; ignored while one is loading, at the end, or [isStalled]. [pagesLeft] caps how
     * many pages one call fetches looking for posts the hide settings let through
     */
    fun loadMore(pagesLeft: Int = MAX_PAGES) {
        if (isLoading || isEnd || isStalled) return
        load(pagesLeft, isFresh = false)
    }

    /** fetch the next page — or with [isFresh], the first one again, replacing what's loaded */
    private fun load(pagesLeft: Int, isFresh: Boolean) {
        isLoading = true
        isRefreshing = isFresh
        error = null
        job = scope.launch {
            var shownCount = 0
            val range = if (isFresh) TOP_RANGES.first() else TOP_RANGES[topRange]
            RedditClient.getFeed(feed, sort, if (isFresh) null else after, range)
                .onSuccess { page ->
                    if (isFresh) {
                        reset()
                        refreshCount++
                    }
                    if (loaded.isEmpty()) loadedAtMs = DateUtils.nowMs()
                    // a page can repeat a post that moved up while scrolling, and a longer top range
                    // repeats the shorter one's posts
                    val ids = loaded.mapTo(HashSet()) { it.id }
                    val added = page.posts.filter { it.id !in ids }
                    loaded += added
                    after = page.after
                    if (page.after == null && sort == FeedSort.TOP && topRange < TOP_RANGES.lastIndex) {
                        // the end of this range's top: the next page comes from a longer one
                        topRange++
                        log.d("loadMore: ${feed.path}: end of top/$range, next: top/${TOP_RANGES[topRange]}")
                    } else {
                        isEnd = page.after == null
                    }
                    if (checkMostlyText()) {
                        shownCount = posts.size
                    } else {
                        val shown = added.filter { isShown(it) }
                        posts += shown
                        shownCount = shown.size
                    }
                    log.d("loadMore: ${feed.path}: +${page.posts.size}, shown:$shownCount, total:${posts.size}")
                }
                .onFailure {
                    if (isFresh) {
                        // the old posts are still good: keep them, and their paging, as they were
                        log.e("load: ${feed.path}: refresh failed: ${it.message}")
                        ToastManager.showToast(Res.string.feed_refresh_failed, success = false)
                        isLoading = false
                        isRefreshing = false
                        return@launch
                    }
                    error = when {
                        // a search's "HTTP 403" says nothing: signed out there's no way to search at all
                        feed.isSearch && !RedditClient.isSignedIn -> getString(Res.string.feed_search_needs_sign_in, feed.subredditName ?: "")
                        feed.isSearch -> getString(Res.string.feed_search_failed, feed.subredditName ?: "")
                        else -> it.message ?: getString(Res.string.feed_load_failed, feed.label.ifEmpty { getString(Res.string.feed_home) })
                    }
                }
            isLoading = false
            isRefreshing = false
            // a page the hide settings emptied adds nothing to scroll towards: fetch the next one,
            // up to [MAX_PAGES] in a row
            if (error == null && !isEnd && (shownCount == 0 || posts.size < MIN_SHOWN)) {
                if (pagesLeft > 1) load(pagesLeft - 1, isFresh = false)
                else if (hideNoMedia && !isMostlyText && posts.size < MIN_SHOWN) {
                    // still too few to fill the screen: give up hiding the text posts
                    log.d("loadMore: ${feed.path}: only ${posts.size} with media after $MAX_PAGES pages, showing all")
                    isMostlyText = true
                    refilter()
                } else {
                    log.d("loadMore: ${feed.path}: stalled after $MAX_PAGES pages, shown:${posts.size}")
                    isStalled = true
                }
            }
        }
    }

    /** apply changed hide settings to the posts already loaded */
    fun setFilters(hidePinned: Boolean, hideNoMedia: Boolean) {
        if (hidePinned == this.hidePinned && hideNoMedia == this.hideNoMedia) return
        this.hidePinned = hidePinned
        this.hideNoMedia = hideNoMedia
        isMostlyText = false
        if (!checkMostlyText()) refilter()
        log.d("setFilters: hidePinned:$hidePinned, hideNoMedia:$hideNoMedia, shown:${posts.size}/${loaded.size}")
        isStalled = false
        if (!isEnd && posts.size < MIN_SHOWN) loadMore()
    }

    private fun isShown(post: Post): Boolean {
        if (hidePinned && post.isStickied) return false
        if (hideNoMedia && !isMostlyText && !post.hasMedia) return false
        return true
    }

    /** rebuild [posts] from [loaded] with the current filters */
    private fun refilter() {
        val shown = loaded.filter { isShown(it) }
        posts.clear()
        posts += shown
    }

    /**
     * with "hide posts without media" on, decide from what's loaded whether this is a mostly-text
     * feed — fewer than [MIN_MEDIA_SHARE] of a page's worth with media — and if so show everything.
     * true when it just switched (and [posts] was rebuilt)
     */
    private fun checkMostlyText(): Boolean {
        // a feed that ended short (r/programming's top of the day: 7 posts) is judged on what it has
        if (!hideNoMedia || isMostlyText || loaded.isEmpty() || (loaded.size < MIN_SAMPLE && !isEnd)) return false
        val withMedia = loaded.count { it.hasMedia }
        if (withMedia >= loaded.size * MIN_MEDIA_SHARE) return false
        log.d("checkMostlyText: ${feed.path}: $withMedia/${loaded.size} with media, showing all")
        isMostlyText = true
        refilter()
        return true
    }

    /** reflect a vote locally right away */
    fun updatePost(post: Post) {
        val i = posts.indexOfFirst { it.id == post.id }
        if (i >= 0) posts[i] = post
        val j = loaded.indexOfFirst { it.id == post.id }
        if (j >= 0) loaded[j] = post
    }

    private companion object {
        // keep fetching pages until at least this many posts are showing (or the feed ends)
        const val MIN_SHOWN = 12
        // most pages fetched in a row without enough to show, before waiting for "Load more"
        const val MAX_PAGES = 3
        // posts loaded before judging whether a feed is mostly text (a page is 25)
        const val MIN_SAMPLE = 20
        // below this share of posts with media, a feed shows its text posts too
        const val MIN_MEDIA_SHARE = 0.25
        // top's time ranges, paged in turn as each runs out
        val TOP_RANGES = listOf("day", "week", "month", "year", "all")
        // coming back to the app after this long, the feed checks for new posts (see RootScreen)
        const val STALE_MS = 15L * 60L * 1000L
    }
}

@Composable
fun rememberFeedState(feed: Feed, sort: FeedSort): FeedState {
    val scope = rememberCoroutineScope()
    val state = remember(feed, sort) { FeedState(feed, sort, scope).also { it.loadMore() } }
    val hidePinned by SettingsManager.getBoolAsState(AppPref.HIDE_PINNED)
    val hideNoMedia by SettingsManager.getBoolAsState(AppPref.HIDE_NO_MEDIA)
    LaunchedEffect(state, hidePinned, hideNoMedia) { state.setFilters(hidePinned, hideNoMedia) }
    return state
}
