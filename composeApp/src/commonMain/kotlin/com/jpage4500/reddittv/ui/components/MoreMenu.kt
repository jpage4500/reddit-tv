package com.jpage4500.reddittv.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.jpage4500.reddittv.ui.theme.Colors
import com.jpage4500.reddittv.ui.theme.DialogTheme
import com.jpage4500.reddittv.ui.theme.changeTextSize
import com.jpage4500.reddittv.util.Utils
import org.jetbrains.compose.resources.*
import reddittv.composeapp.generated.resources.*

/** an icon button in a feed's or a post's header (search, ⋮), with the focus ring on its circle */
@Composable
fun HeaderIcon(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(40.dp)
            .focusRing(CircleShape)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Colors.Text, modifier = Modifier.size(22.dp))
    }
}

/** the ⋮ in a header */
@Composable
fun MoreButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    HeaderIcon(MenuIcons.More, stringResource(Res.string.feed_more), onClick, modifier)
}

/**
 * the ⋮ menu, in the dialogs' look. [content] gets the modifier for its first item, where a remote
 * or keyboard starts
 */
@Composable
fun MoreMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable (first: Modifier) -> Unit) {
    val firstRequester = remember { FocusRequester() }
    DialogTheme {
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
            LaunchedEffect(Unit) {
                if (Utils.isFocusDriven()) {
                    withFrameNanos { }
                    runCatching { firstRequester.requestFocus() }
                }
            }
            content(Modifier.focusRequester(firstRequester))
        }
    }
}

/** one row of a [MoreMenu] */
@Composable
fun MoreMenuItem(text: String, icon: Painter, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) },
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
    )
}

/** Smaller text / Larger text: they leave the menu open, to step more than once */
@Composable
fun TextSizeMenuItems(first: Modifier = Modifier) {
    MoreMenuItem(stringResource(Res.string.text_smaller), painterResource(Res.drawable.minus), { changeTextSize(bigger = false) }, first)
    MoreMenuItem(stringResource(Res.string.text_larger), painterResource(Res.drawable.plus), { changeTextSize(bigger = true) })
}

/** Join r/… or Leave r/… (which asks first); closes the menu */
@Composable
fun JoinMenuItem(join: JoinState, community: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    MoreMenuItem(
        text = stringResource(if (join.isJoined) Res.string.post_leave else Res.string.post_join, community),
        icon = painterResource(if (join.isJoined) Res.drawable.icon_close else Res.drawable.icon_checkmark),
        enabled = !join.isPending,
        modifier = modifier,
        onClick = {
            onDismiss()
            join.onClick()
        },
    )
}
