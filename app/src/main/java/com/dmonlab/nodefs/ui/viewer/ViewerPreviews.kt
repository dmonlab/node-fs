package com.dmonlab.nodefs.ui.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.AudioMetadata
import com.dmonlab.nodefs.data.EpubBook
import com.dmonlab.nodefs.data.EpubParser
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.ImageDecodeResult
import com.dmonlab.nodefs.data.ImageFormatSupport
import com.dmonlab.nodefs.data.model.FileKind
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.NodeFsTray
import com.dmonlab.nodefs.ui.components.TrayActionItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

// ---- EPUB ------------------------------------------------------------------------------------

private sealed interface EpubLoadState {
    data object Loading : EpubLoadState
    data class Loaded(val book: EpubBook) : EpubLoadState
    data class Failed(val message: String) : EpubLoadState
}

@Composable
internal fun EpubPreview(file: File) {
    var state by remember(file.path) { mutableStateOf<EpubLoadState>(EpubLoadState.Loading) }
    var chapterIndex by remember(file.path) { mutableIntStateOf(0) }
    var showChapters by remember(file.path) { mutableStateOf(false) }
    LaunchedEffect(file.path, file.lastModified()) {
        state = EpubLoadState.Loading
        state = withContext(Dispatchers.IO) {
            runCatching { EpubParser.parse(file) }
                .fold(
                    onSuccess = { EpubLoadState.Loaded(it) },
                    onFailure = { EpubLoadState.Failed(it.message ?: "Couldn't read this EPUB.") },
                )
        }
    }
    when (val current = state) {
        EpubLoadState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is EpubLoadState.Failed -> NoPreview(
            kind = FileKind.DOCUMENT,
            title = "Couldn't open this EPUB",
            message = current.message,
            iconRes = R.drawable.ic_description,
            onOpenWith = null,
            onShare = null,
        )
        is EpubLoadState.Loaded -> {
            val book = current.book
            val safeIndex = chapterIndex.coerceIn(0, book.chapters.lastIndex)
            val chapter = book.chapters[safeIndex]
            val listState = rememberLazyListState()
            LaunchedEffect(safeIndex) {
                runCatching { listState.scrollToItem(0) }
            }
            Column(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(key = "book-header") {
                        Surface(
                            shape = RoundedCornerShape(28.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text(
                                    text = book.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (book.author.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = book.author,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "${book.chapters.size} chapter${if (book.chapters.size == 1) "" else "s"} · EPUB",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    item(key = "chapter-${safeIndex}") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = chapter.title,
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            SelectionContainer {
                                Text(
                                    text = chapter.text,
                                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 27.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    ) {
                        FilledTonalIconButton(
                            onClick = { if (safeIndex > 0) chapterIndex = safeIndex - 1 },
                            enabled = safeIndex > 0,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(painter = painterResource(R.drawable.ic_skip_previous), contentDescription = "Previous chapter")
                        }
                        TextButton(
                            onClick = { showChapters = true },
                            modifier = Modifier.padding(horizontal = 4.dp),
                        ) {
                            Text("${safeIndex + 1} / ${book.chapters.size}")
                        }
                        FilledTonalIconButton(
                            onClick = { if (safeIndex < book.chapters.lastIndex) chapterIndex = safeIndex + 1 },
                            enabled = safeIndex < book.chapters.lastIndex,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(painter = painterResource(R.drawable.ic_skip_next), contentDescription = "Next chapter")
                        }
                    }
                }
            }
            if (showChapters) {
                NodeFsTray(
                    title = "Chapters",
                    subtitle = book.title,
                    onDismissRequest = { showChapters = false },
                ) {
                    book.chapters.forEachIndexed { index, item ->
                        TrayActionItem(
                            label = item.title,
                            subtitle = "Chapter ${index + 1}",
                            selected = index == safeIndex,
                            onClick = {
                                chapterIndex = index
                                showChapters = false
                            },
                        )
                    }
                }
            }
        }
    }
}

// ---- HTML ------------------------------------------------------------------------------------

@Composable
internal fun HtmlPreview(file: File) {
    val context = LocalContext.current
    var error by remember(file.path) { mutableStateOf<String?>(null) }
    var loading by remember(file.path) { mutableStateOf(true) }
    val webView = remember(file.path) {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = false
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.domStorageEnabled = false
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            setBackgroundColor(android.graphics.Color.WHITE)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true
                override fun onPageFinished(view: WebView?, url: String?) {
                    loading = false
                }
            }
        }
    }
    DisposableEffect(webView) {
        onDispose {
            runCatching {
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.destroy()
            }
        }
    }
    LaunchedEffect(file.path, file.lastModified()) {
        loading = true
        error = null
        val html = withContext(Dispatchers.IO) {
            runCatching {
                if (file.length() > MAX_HTML_BYTES) throw IOException("This HTML file is too large to preview (${FileFormats.formatSize(file.length())}).")
                file.readText(Charsets.UTF_8)
            }.getOrElse { error = it.message ?: "Couldn't read this HTML file."; return@withContext null }
        }
        if (html != null) {
            webView.loadDataWithBaseURL(Uri.fromFile(file).toString(), html, "text/html", "UTF-8", null)
        } else {
            loading = false
        }
    }
    val message = error
    if (message != null) {
        NoPreview(
            kind = FileKind.TEXT,
            title = "Couldn't preview this HTML file",
            message = message,
            iconRes = R.drawable.ic_code,
            onOpenWith = null,
            onShare = null,
        )
    } else {
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}

// ---- Fonts -----------------------------------------------------------------------------------

private sealed interface FontLoadState {
    data object Loading : FontLoadState
    data class Loaded(val typeface: Typeface) : FontLoadState
    data class Failed(val message: String) : FontLoadState
}

@Composable
internal fun FontPreview(file: File, displayName: String) {
    var state by remember(file.path) { mutableStateOf<FontLoadState>(FontLoadState.Loading) }
    var sample by remember(file.path) { mutableStateOf("The quick brown fox jumps over the lazy dog") }
    LaunchedEffect(file.path) {
        state = withContext(Dispatchers.IO) {
            runCatching {
                if (!FileClassifier.supportsFontPreview(displayName)) {
                    throw IOException("This font format can't be rendered on Android. Open it with another app to inspect it.")
                }
                val typeface = Typeface.createFromFile(file)
                    ?: throw IOException("Android couldn't load this font file.")
                FontLoadState.Loaded(typeface)
            }.getOrElse { FontLoadState.Failed(it.message ?: "Couldn't load this font.") }
        }
    }
    when (val current = state) {
        FontLoadState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is FontLoadState.Failed -> NoPreview(
            kind = FileKind.DOCUMENT,
            title = "Couldn't preview this font",
            message = current.message,
            iconRes = R.drawable.ic_description,
            onOpenWith = null,
            onShare = null,
        )
        is FontLoadState.Loaded -> {
            val family = FontFamily(current.typeface)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(displayName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${FileClassifier.formatLabel(displayName)} · ${FileFormats.formatSize(file.length())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OutlinedTextField(
                    value = sample,
                    onValueChange = { sample = it },
                    label = { Text("Sample text") },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SpecimenLine(sample.ifBlank { " " }, family, 44.sp, "Display")
                        SpecimenLine(sample.ifBlank { " " }, family, 30.sp, "Headline")
                        SpecimenLine(sample.ifBlank { " " }, family, 22.sp, "Title")
                        SpecimenLine(sample.ifBlank { " " }, family, 17.sp, "Body")
                        SpecimenLine(sample.ifBlank { " " }, family, 14.sp, "Label")
                    }
                }
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "ABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789 !?&@#%()[]{}",
                        fontFamily = family,
                        fontSize = 20.sp,
                        lineHeight = 28.sp,
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SpecimenLine(text: String, family: FontFamily, size: androidx.compose.ui.unit.TextUnit, label: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = text,
            fontFamily = family,
            fontSize = size,
            lineHeight = size * 1.2f,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---- Extra image formats ---------------------------------------------------------------------

private sealed interface CustomImageState {
    data object Loading : CustomImageState
    data class Loaded(val bitmap: Bitmap) : CustomImageState
    data class Failed(val message: String) : CustomImageState
}

@Composable
internal fun CustomImagePreview(file: File, displayName: String) {
    var state by remember(file.path, file.lastModified()) { mutableStateOf<CustomImageState>(CustomImageState.Loading) }
    LaunchedEffect(file.path, file.lastModified()) {
        state = CustomImageState.Loading
        state = withContext(Dispatchers.IO) {
            runCatching {
                if (file.length() > MAX_DECODED_IMAGE_BYTES) {
                    throw IOException("This image is too large to decode (${FileFormats.formatSize(file.length())}).")
                }
                val result = ImageFormatSupport.decode(displayName, file.readBytes())
                    ?: throw IOException("No decoder is available for this image format.")
                val bitmap = when (result) {
                    is ImageDecodeResult.Raster -> Bitmap.createBitmap(
                        result.image.argb,
                        result.image.width,
                        result.image.height,
                        Bitmap.Config.ARGB_8888,
                    )
                    is ImageDecodeResult.Encoded -> BitmapFactory.decodeByteArray(result.bytes, 0, result.bytes.size)
                        ?: throw IOException("The embedded image preview couldn't be decoded.")
                }
                CustomImageState.Loaded(bitmap)
            }.getOrElse { CustomImageState.Failed(it.message ?: "Couldn't decode this image.") }
        }
    }
    when (val current = state) {
        CustomImageState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is CustomImageState.Failed -> NoPreview(
            kind = FileKind.IMAGE,
            title = "Couldn't decode this image",
            message = current.message,
            iconRes = R.drawable.ic_image,
            onOpenWith = null,
            onShare = null,
        )
        is CustomImageState.Loaded -> {
            ZoomableBox(modifier = Modifier.fillMaxSize()) { transformModifier ->
                Image(
                    bitmap = current.bitmap.asImageBitmap(),
                    contentDescription = displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(transformModifier),
                )
            }
        }
    }
}

// ---- Audio tag editor ------------------------------------------------------------------------

@Composable
internal fun AudioTagDialog(
    fileName: String,
    metadata: AudioMetadata,
    onSave: (AudioMetadata) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(metadata) { mutableStateOf(metadata.title) }
    var artist by remember(metadata) { mutableStateOf(metadata.artist) }
    var album by remember(metadata) { mutableStateOf(metadata.album) }
    var track by remember(metadata) { mutableStateOf(metadata.track) }
    var year by remember(metadata) { mutableStateOf(metadata.year) }
    var genre by remember(metadata) { mutableStateOf(metadata.genre) }
    NodeFsTray(
        title = "Edit audio tags",
        subtitle = "$fileName · ${metadata.codec}",
        fillHeight = true,
        onDismissRequest = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(
                onClick = {
                    onSave(
                        metadata.copy(
                            title = title.trim(),
                            artist = artist.trim(),
                            album = album.trim(),
                            track = track.trim(),
                            year = year.trim(),
                            genre = genre.trim(),
                        ),
                    )
                },
            ) { Text("Save tags") }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = artist,
                onValueChange = { artist = it },
                label = { Text("Artist") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = album,
                onValueChange = { album = it },
                label = { Text("Album") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = track,
                onValueChange = { track = it },
                label = { Text("Track") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = year,
                onValueChange = { year = it },
                label = { Text("Year") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = genre,
                onValueChange = { genre = it },
                label = { Text("Genre") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private const val MAX_HTML_BYTES = 4L * 1024L * 1024L
private const val MAX_DECODED_IMAGE_BYTES = 96L * 1024L * 1024L
