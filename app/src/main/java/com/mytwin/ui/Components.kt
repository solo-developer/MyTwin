package com.mytwin.ui

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mytwin.capture.Channel

/** The title of a tab. */
@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) =
    Column(modifier.padding(top = 12.dp), Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

/** The top of a screen about one person. */
@Composable
fun PersonHeader(name: String, channels: List<Channel>, onBack: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Avatar(name, Modifier.padding(start = 4.dp, end = 12.dp))
        Column {
            Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ChannelTags(channels)
        }
    }

private val AvatarHues = listOf(
    Color(0xFF1C6B62), Color(0xFF8A4F0F), Color(0xFF3B5BA5), Color(0xFF8C3B5E), Color(0xFF5A6420), Color(0xFF6A4A9C),
)

/** Initials on a colour that stays the same for a name. Phone numbers get a plain figure. */
@Composable
fun Avatar(name: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val hue = AvatarHues[Math.floorMod(name.hashCode(), AvatarHues.size)]
    val initials = name.split(' ').filter { it.isNotEmpty() && it.first().isLetter() }
        .let { words -> listOfNotNull(words.firstOrNull(), words.drop(1).lastOrNull()) }.joinToString("") { it.first().uppercase() }
    // The name is always written next to it, so a screen reader should not read the initials.
    Box(modifier.size(size).clip(CircleShape).background(hue).clearAndSetSemantics { }, Alignment.Center) {
        if (initials.isEmpty()) Icon(Icons.Default.Person, null, tint = Color.White)
        else Text(initials, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.36f).sp)
    }
}

@Composable
fun ChannelDot(channel: Channel, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val color = when (channel) {
        Channel.SMS -> if (dark) Color(0xFFB0BEC5) else Color(0xFF607D8B)
        Channel.WHATSAPP -> Color(0xFF25A75A)
        Channel.MESSENGER -> Color(0xFF3D7DF5)
        Channel.INSTAGRAM -> Color(0xFFD6417F)
        Channel.TEAMS -> if (dark) Color(0xFF9EA2F0) else Color(0xFF5B5FC7)
        Channel.VIBER -> if (dark) Color(0xFFD48CFF) else Color(0xFF9C36D9)
    }
    Box(modifier.size(8.dp).clip(CircleShape).background(color))
}

/** Which apps a chat is in. */
@Composable
fun ChannelTags(channels: List<Channel>) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    channels.forEach {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ChannelDot(it)
            Hint(it.label)
        }
    }
}

/** When a scheduled reply goes out. */
@Composable
fun SendingAt(time: String) = Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
    Pill("Sending at $time", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer, TwinIcons.Clock)
}

/** A short status, such as "Urgent". */
@Composable
fun Pill(text: String, container: Color, content: Color, icon: ImageVector? = null) = Surface(shape = CircleShape, color = container, contentColor = content) {
    Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(14.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

private val TheirShape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
val MyShape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)

/** What they wrote: on the left, neutral. */
@Composable
fun TheirBubble(text: String, maxLines: Int = Int.MAX_VALUE) = Box(Modifier.fillMaxWidth().padding(end = 40.dp)) {
    Surface(Modifier.widthIn(max = 480.dp), TheirShape, MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** What the user would write: on the right, in the app's colour. */
@Composable
fun MyBubble(text: String, maxLines: Int = Int.MAX_VALUE) = Box(Modifier.fillMaxWidth().padding(start = 40.dp), Alignment.CenterEnd) {
    Surface(Modifier.widthIn(max = 480.dp), MyShape, MaterialTheme.colorScheme.primaryContainer) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** Another version of the reply. A tap puts it in the text field. */
@Composable
fun OptionBubble(text: String, enabled: Boolean, maxLines: Int = Int.MAX_VALUE, onPick: () -> Unit) = Surface(
    onPick, Modifier.fillMaxWidth(), enabled, MaterialTheme.shapes.medium, MaterialTheme.colorScheme.card,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) { Text(text, Modifier.padding(horizontal = 14.dp, vertical = 12.dp), maxLines = maxLines, overflow = TextOverflow.Ellipsis) }

/** The reply being edited looks like the bubble it will become. */
@Composable
fun replyColors(): TextFieldColors = MaterialTheme.colorScheme.run {
    TextFieldDefaults.colors(
        focusedContainerColor = primaryContainer, unfocusedContainerColor = primaryContainer, disabledContainerColor = primaryContainer,
        focusedTextColor = onPrimaryContainer, unfocusedTextColor = onPrimaryContainer, disabledTextColor = onPrimaryContainer.copy(alpha = 0.6f),
        focusedLabelColor = primary, unfocusedLabelColor = primary, disabledLabelColor = primary.copy(alpha = 0.6f),
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
    )
}

enum class NoteKind { INFO, NEEDS_YOU, PROBLEM }

/** Something the user should know before acting. */
@Composable
fun Note(text: String, kind: NoteKind = NoteKind.INFO) {
    val c = MaterialTheme.colorScheme
    val (container, content) = when (kind) {
        NoteKind.INFO -> c.surfaceContainerHigh to c.onSurfaceVariant
        NoteKind.NEEDS_YOU -> c.tertiaryContainer to c.onTertiaryContainer
        NoteKind.PROBLEM -> c.errorContainer to c.onErrorContainer
    }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, container, content) {
        Row(Modifier.padding(12.dp), Arrangement.spacedBy(10.dp)) {
            val icon = when (kind) {
                NoteKind.INFO -> Icons.Default.Info
                NoteKind.NEEDS_YOU -> Icons.Default.Edit
                NoteKind.PROBLEM -> Icons.Default.Warning
            }
            Icon(icon, null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun IconBadge(icon: ImageVector, on: Boolean = true) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(40.dp).clip(CircleShape).background(if (on) c.primaryContainer else c.surfaceContainerHigh), Alignment.Center) {
        Icon(icon, null, Modifier.size(20.dp), if (on) c.onPrimaryContainer else c.onSurfaceVariant)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 56.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    Box(Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) {
        Icon(icon, null, Modifier.size(32.dp), MaterialTheme.colorScheme.onPrimaryContainer)
    }
    Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
fun ActionChip(label: String, onClick: () -> Unit, enabled: Boolean = true, icon: ImageVector? = null, strong: Boolean = false, channel: Channel? = null) {
    val c = MaterialTheme.colorScheme
    AssistChip(
        onClick, { Text(label) }, Modifier.height(36.dp), enabled, shape = CircleShape, border = null,
        leadingIcon = channel?.let { { ChannelDot(it, Modifier.padding(start = 4.dp)) } } ?: icon?.let { { Icon(it, null, Modifier.size(18.dp)) } },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = if (strong) c.tertiaryContainer else c.secondaryContainer, labelColor = if (strong) c.onTertiaryContainer else c.onSecondaryContainer,
            leadingIconContentColor = if (strong) c.onTertiaryContainer else c.onSecondaryContainer, disabledContainerColor = c.surfaceContainerHigh,
        ),
    )
}

/** Rows that belong together: only the outer corners are fully round. */
fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) 20.dp else 6.dp
    val bottom = if (index == count - 1) 20.dp else 6.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

@Composable
fun GroupRow(index: Int, count: Int, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) = Surface(
    modifier.fillMaxWidth().padding(bottom = 3.dp).clip(groupShape(index, count)).clickable(onClick = onClick), color = MaterialTheme.colorScheme.card,
) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { content() }
}

fun ago(at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at < DateUtils.MINUTE_IN_MILLIS) "Now"
    else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL).toString()
}

@Composable
fun SendButton(label: String, enabled: Boolean, onClick: () -> Unit) = Button(onClick, enabled = enabled, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
    Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(18.dp))
    Text(label, Modifier.padding(start = 8.dp))
}

@Composable
fun LaterButton(enabled: Boolean, onClick: () -> Unit) = FilledTonalButton(onClick, enabled = enabled, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
    Icon(TwinIcons.Clock, null, Modifier.size(18.dp))
    Text("Later", Modifier.padding(start = 8.dp))
}
