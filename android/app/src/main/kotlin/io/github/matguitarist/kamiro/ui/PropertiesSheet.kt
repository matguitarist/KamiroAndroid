package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Details
import io.github.matguitarist.kamiro.data.FolderSize
import io.github.matguitarist.kamiro.model.Facts
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import io.github.matguitarist.kamiro.system.OpenFile
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What [items] weigh in all, folders with what's in them. [isWhole] once every folder is measured. */
private class Total(val bytes: Long, val files: Int, val folders: Int, val isWhole: Boolean, val isPartial: Boolean)

/** Everything about an item, or the total of several. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PropertiesSheet(items: List<FileItem>, onClose: () -> Unit) {
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.tagged().verticalScroll(rememberScrollState()).padding(bottom = 16.dp).testTag("properties")) {
            val one = items.singleOrNull()
            Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (one != null) {
                    Thumbnail(one, Modifier.size(64.dp))
                    Spacer(Modifier.width(16.dp))
                }
                Column {
                    Text(
                        one?.name ?: pluralStringResource(R.plurals.items, items.size, items.size),
                        Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    )
                    if (one != null) Text(kindText(one), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (items.any { it.isFolder } || one == null) Totals(items) else Fact(R.string.sort_size, exactSize(items.first().size))
            if (one != null) {
                Fact(R.string.path, one.path)
                if (one.modified != 0L) Fact(R.string.sort_date, dateText(one.modified))
                if (!one.isFolder) More(one)
            }
            Text(
                stringResource(R.string.hold_to_copy), Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Added up while the folders are measured. */
@Composable
private fun Totals(items: List<FileItem>) {
    val sizes = (LocalContext.current.applicationContext as KamiroApp).sizes
    val total by produceState<Total?>(null, items) {
        val (folders, files) = items.partition { it.isFolder }
        val measured = ArrayList<FolderSize>()
        var closed = false
        // A folder counts for itself among several; alone, only what's in it does.
        val own = if (items.size == 1) 0 else folders.size
        fun sum(isWhole: Boolean) = Total(
            files.sumOf { it.size } + measured.sumOf { it.bytes }, files.size + measured.sumOf { it.files }, own + measured.sumOf { it.folders },
            isWhole, closed || measured.any { it.partial },
        )
        value = sum(folders.isEmpty())
        folders.forEachIndexed { at, folder ->
            sizes.measure(folder.path)?.let { measured += it } ?: run { closed = true }
            value = sum(at == folders.lastIndex)
        }
    }
    val now = total ?: return
    Fact(R.string.sort_size, if (now.isWhole) exactSize(now.bytes) else null)
    if (now.isWhole) {
        Fact(R.string.contents, listOf(
            pluralStringResource(R.plurals.files, now.files, now.files), pluralStringResource(R.plurals.folders, now.folders, now.folders),
        ).joinToString())
        if (now.isPartial) {
            Text(
                stringResource(R.string.partly_closed), Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** What only this kind of file has, and the fingerprint. */
@Composable
private fun More(item: FileItem) {
    val context = LocalContext.current
    val details by produceState(Details(), item) { value = Details.of(context, item) }
    val type by produceState("", item) { value = withContext(Dispatchers.IO) { OpenFile.typeOf(item) } }
    with(details) {
        if (width > 0 && height > 0) {
            val pixels = stringResource(R.string.pixels, width, height)
            val millions = width.toLong() * height / 1_000_000.0
            Fact(
                R.string.dimensions,
                if (item.kind == Kind.Image && millions >= 1) "$pixels · ${stringResource(R.string.megapixels, Facts.plain(millions, LocalConfiguration.current.locales[0]))}" else pixels,
            )
        }
        if (duration > 0) Fact(R.string.duration, Facts.duration(duration))
        taken?.let { Fact(R.string.taken, dateText(it)) }
        camera?.let { Fact(R.string.camera, it) }
        exposure?.let { Fact(R.string.exposure, it) }
        place?.let { Fact(R.string.taken_at, it) }
        title?.let { Fact(R.string.song_title, it) }
        artist?.let { Fact(R.string.artist, it) }
        album?.let { Fact(R.string.album, it) }
        app?.let { Fact(R.string.app, it) }
        version?.let { Fact(R.string.version, it) }
        installed?.let { Fact(R.string.installed, it) }
        packageName?.let { Fact(R.string.package_name, it) }
    }
    if (type.isNotEmpty() && type != OpenFile.UNKNOWN) Fact(R.string.mime, type)
    Fingerprint(item)
}

/** SHA-256 reads the whole file: only when it's asked for. */
@Composable
private fun Fingerprint(item: FileItem) {
    var asked by remember(item) { mutableStateOf(false) }
    var sum by remember(item) { mutableStateOf<String?>(null) }
    val failed = stringResource(R.string.file_unreadable)
    LaunchedEffect(asked) { if (asked) sum = Details.fingerprint(item.path) ?: failed }
    if (asked) return Fact(R.string.sha256, sum, code = true)
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(R.string.sha256, Modifier.weight(1f))
        TextButton({ asked = true }, Modifier.testTag("sha256")) { Text(stringResource(R.string.work_out)) }
    }
}

@Composable
private fun Label(text: Int, modifier: Modifier = Modifier) =
    Text(stringResource(text), modifier, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Holding it copies it. Null while it's being worked out. */
@Composable
private fun Fact(label: Int, value: String?, code: Boolean = false) {
    val context = LocalContext.current
    val touch = LocalHapticFeedback.current
    Column(
        Modifier.fillMaxWidth()
            .combinedClickable(
                enabled = value != null, onClick = { }, onLongClickLabel = stringResource(R.string.copy),
                onLongClick = {
                    touch.performHapticFeedback(HapticFeedbackType.LongPress)
                    OpenFile.copyText(context, value.orEmpty())
                },
            )
            .heightIn(min = 48.dp).padding(horizontal = 24.dp, vertical = 6.dp),
    ) {
        Label(label)
        if (value == null) CircularProgressIndicator(Modifier.padding(vertical = 4.dp).size(16.dp), strokeWidth = 2.dp)
        else Text(value, style = MaterialTheme.typography.bodyLarge.let { if (code) it.copy(fontFamily = FontFamily.Monospace) else it })
    }
}

/** "3.2 MB (3,214,567 bytes)" */
@Composable
private fun exactSize(bytes: Long): String {
    val short = sizeText(bytes)
    if (bytes < 1_000) return short
    val many = bytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    // The plural only takes an Int, and only its form matters: the number itself can be larger.
    return "$short (${pluralStringResource(R.plurals.bytes, many, bytes)})"
}

@Composable
private fun dateText(millis: Long): String = dateText(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime())

@Composable
private fun dateText(date: LocalDateTime): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(date, locale) { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT).withLocale(locale).format(date) }
}
