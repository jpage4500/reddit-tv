package com.jpage4500.reddittv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jpage4500.reddittv.ui.theme.Colors
import com.jpage4500.reddittv.ui.theme.LocalRedditType
import org.jetbrains.compose.resources.*
import reddittv.composeapp.generated.resources.*

// the arrows: off the card, back to the post the remote was on
private val MOVE_AWAY_KEYS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

/**
 * "↑ 5 new posts" over the bottom of the feed, once coming back to the app after a while has put
 * [count] posts above the ones showing (see [com.jpage4500.reddittv.ui.screen.FeedState.checkForNew]).
 * OK or a tap runs [onClick], which scrolls up to them.
 *
 * with [takeFocus] (a remote or keyboard) it takes focus as it shows, so OK is all it takes. an arrow
 * is "not now": [onMoveAway] puts focus back on the post it was on, and losing focus — that way, or
 * to the menu — runs [onDismiss]
 */
@Composable
fun NewPostsCard(
    count: Int,
    takeFocus: Boolean,
    onClick: () -> Unit,
    onMoveAway: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val type = LocalRedditType.current
    val interaction = remember { MutableInteractionSource() }
    val isFocused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f)
    val focusRequester = remember { FocusRequester() }
    var wasFocused by remember { mutableStateOf(false) }
    LaunchedEffect(takeFocus) {
        if (takeFocus) {
            // a frame after the feed puts focus back on its post (back from one, or the menu closing),
            // which waits a frame itself
            withFrameNanos { }
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
        }
    }

    val shape = RoundedCornerShape(50)
    Text(
        text = pluralStringResource(Res.plurals.feed_new_posts, count, count),
        fontSize = type.tileTitle,
        fontWeight = FontWeight.Medium,
        color = if (isFocused) Colors.TextOnFocused else Colors.Text,
        modifier = modifier
            .focusProperties { canFocus = takeFocus }
            .focusRequester(focusRequester)
            .onFocusChanged {
                if (it.isFocused) {
                    wasFocused = true
                } else if (wasFocused) {
                    wasFocused = false
                    onDismiss()
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key in MOVE_AWAY_KEYS) {
                    onMoveAway()
                    true
                } else false
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(12.dp, shape)
            .clip(shape)
            .background(if (isFocused) Colors.CardFocused else Colors.Card)
            .border(1.dp, if (isFocused) Color.Transparent else Colors.CardBorder, shape)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    )
}
