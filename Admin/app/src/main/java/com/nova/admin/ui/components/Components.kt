package com.nova.admin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nova.admin.data.Fmt
import com.nova.admin.data.Loaded
import com.nova.admin.data.friendly
import com.nova.admin.navigation.LocalNavigator
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.Brand
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type

/** A page with an optional back arrow, title, subtitle and trailing actions. */
@Composable
fun DeskPage(
    title: String,
    subtitle: String? = null,
    back: Boolean = true,
    snackbar: SnackbarHostState? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val nav = LocalNavigator.current
    Scaffold(
        containerColor = scheme.surface,
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surface),
                navigationIcon = {
                    if (back) IconButton(onClick = { nav.back() }) { Icon(NovaIcons.Back, contentDescription = "Back") }
                },
                title = {
                    Column {
                        Text(title, style = type.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (subtitle != null) Text(subtitle, style = type.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = actions,
            )
        },
        bottomBar = bottomBar,
        content = content,
    )
}

/** A readable-width scrolling list for a page body. */
@Composable
fun PageList(padding: PaddingValues, modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    LazyColumn(
        modifier = modifier.fillMaxSize().readableWidth(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = padding.calculateTopPadding() + 4.dp,
            bottom = padding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/** Loading, error and empty handling around a [Loaded] value. */
@Composable
fun <T> LoadedContent(state: Loaded<T>, padding: PaddingValues = PaddingValues(), content: @Composable (T) -> Unit) {
    val data = state.data
    when {
        data != null -> content(data)
        state.error != null -> ErrorState(state.error!!.friendly(), Modifier.padding(padding)) { state.refresh() }
        else -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
    }
}

@Composable
fun ErrorState(message: String, modifier: Modifier = Modifier, retry: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ShapeIcon(NovaIcons.WifiOff, scheme.errorContainer, scheme.onErrorContainer, size = 72)
        Spacer(Modifier.height(16.dp))
        Text(message, style = type.bodyLarge, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Button(onClick = retry) { Text("Try again") }
    }
}

@Composable
fun EmptyState(title: String, body: String? = null, icon: ImageVector = NovaIcons.Check) {
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ShapeIcon(icon, scheme.secondaryContainer, scheme.onSecondaryContainer, size = 64)
        Spacer(Modifier.height(12.dp))
        Text(title, style = type.titleMediumEmphasized)
        if (body != null) {
            Spacer(Modifier.height(4.dp))
            Text(body, style = type.bodyMedium, color = scheme.onSurfaceVariant)
        }
    }
}

/** An icon on an expressive cookie shape (Material's official [MaterialShapes]). */
@Composable
fun ShapeIcon(icon: ImageVector, container: Color, content: Color, size: Int = 44, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(container),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size((size * 0.45f).dp)) }
}

/** Initials on a cookie-shaped avatar, as on the canvas. */
@Composable
fun Avatar(name: String, size: Int = 44, container: Color = scheme.primaryContainer, content: Color = scheme.onPrimaryContainer) {
    Box(
        Modifier.size(size.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Text(Fmt.initials(name), style = if (size >= 64) type.titleLargeEmphasized else type.labelLargeEmphasized, color = content)
    }
}

enum class Tone { Neutral, Good, Warn, Bad, Info, Brand }

@Composable
fun toneColors(tone: Tone): Pair<Color, Color> = when (tone) {
    Tone.Neutral -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    Tone.Good -> Brand.colors.successContainer to Brand.colors.onSuccessContainer
    Tone.Warn -> Brand.colors.cautionContainer to Brand.colors.caution
    Tone.Bad -> scheme.errorContainer to scheme.onErrorContainer
    Tone.Info -> scheme.secondaryContainer to scheme.onSecondaryContainer
    Tone.Brand -> scheme.primaryContainer to scheme.onPrimaryContainer
}

/** A small status pill ("ON THE WAY", "Free", "Late"). */
@Composable
fun Pill(text: String, tone: Tone = Tone.Neutral) {
    val (bg, fg) = toneColors(tone)
    Text(
        text,
        style = type.labelSmallEmphasized,
        color = fg,
        maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

fun rideTone(status: String): Tone = when (status) {
    "requested" -> Tone.Warn
    "accepted", "arriving" -> Tone.Info
    "in_progress" -> Tone.Brand
    "completed" -> Tone.Good
    "cancelled", "expired", "no_drivers" -> Tone.Bad
    else -> Tone.Neutral
}

/** A rounded card row: leading, title, supporting line, trailing; clickable when [onClick] is set. */
@Composable
fun RowCard(
    title: String,
    supporting: String? = null,
    modifier: Modifier = Modifier,
    overline: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    container: Color = scheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onClick) else Modifier),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) }
            Column(Modifier.weight(1f)) {
                if (overline != null) Text(overline, style = type.labelSmallEmphasized, color = scheme.onSurfaceVariant)
                Text(title, style = type.titleSmallEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (supporting != null) Text(supporting, style = type.bodySmall, color = scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (trailing != null) { Spacer(Modifier.width(10.dp)); trailing() }
        }
    }
}

@Composable
fun SectionTitle(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = type.labelLargeEmphasized, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = type.labelMedium, color = scheme.onSurfaceVariant)
    }
}

/** A big number with a caption: "7 Live trips". */
@Composable
fun StatTile(value: String, label: String, modifier: Modifier = Modifier, tone: Tone = Tone.Neutral, onClick: (() -> Unit)? = null) {
    val (bg, fg) = if (tone == Tone.Neutral) scheme.surfaceContainer to scheme.onSurface else toneColors(tone)
    Column(
        modifier.clip(MaterialTheme.shapes.extraLarge).background(bg)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
    ) {
        Text(value, style = type.headlineMediumEmphasized, color = fg)
        Text(label, style = type.labelMedium, color = fg.copy(alpha = 0.85f))
    }
}

/** Single-select connected button group (M3 Expressive ToggleButton + ButtonGroupDefaults shapes). */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, label ->
            ToggleButton(
                checked = selected == index,
                onCheckedChange = { onSelect(index) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.semantics { role = Role.RadioButton },
            ) { Text(label, maxLines = 1) }
        }
    }
}

/** A settings-style row with a switch. */
@Composable
fun SwitchRow(title: String, supporting: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(scheme.surfaceContainerLow)
            .clickable(enabled = enabled) { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = type.titleSmallEmphasized)
            if (supporting != null) Text(supporting, style = type.bodySmall, color = scheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** Full-width primary action at the bottom of a page. */
@Composable
fun BottomAction(
    label: String,
    enabled: Boolean = true,
    busy: Boolean = false,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(scheme.surface).padding(horizontal = 16.dp, vertical = 12.dp).readableWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (secondary != null) TextButton(onClick = onSecondary, modifier = Modifier.heightIn(min = 56.dp)) { Text(secondary) }
        Button(
            onClick = onClick,
            enabled = enabled && !busy,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            colors = if (destructive) ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError) else ButtonDefaults.buttonColors(),
        ) {
            if (busy) LoadingIndicator(Modifier.size(24.dp), color = scheme.onPrimary) else Text(label, style = type.labelLargeEmphasized)
        }
    }
}

/** Asks for a short reason (the server keeps it in the activity log). */
@Composable
fun ReasonDialog(
    title: String,
    confirm: String,
    hint: String = "Reason",
    destructive: Boolean = false,
    minLength: Int = 3,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(300) },
                label = { Text(hint) }, minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.trim().length >= minLength) {
                Text(confirm, color = if (destructive) scheme.error else scheme.primary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Back") } },
    )
}

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, destructive: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = if (destructive) scheme.error else scheme.primary) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Back") } },
    )
}

/** A soft panel used for "Say to the caller" read-backs and notes. */
@Composable
fun Panel(modifier: Modifier = Modifier, container: Color = scheme.surfaceContainer, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(container).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

/** A line of "label: value" inside a panel. */
@Composable
fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = type.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = type.bodyMediumEmphasized)
    }
}
