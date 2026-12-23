package com.dmonlab.nodefs.ui.viewer

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import android.view.ViewGroup
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.AudioMetadata
import com.dmonlab.nodefs.data.AudioMetadataStore
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.ImageFormatSupport
import com.dmonlab.nodefs.data.model.FileKind
import com.dmonlab.nodefs.ui.components.BackIconButton
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.NodeFsLoadingIndicator
import com.dmonlab.nodefs.ui.components.fileIconRes
import com.dmonlab.nodefs.ui.components.kindTint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val MAX_VIEWER_TEXT_BYTES = 1_500_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(
    path: String,
    title: String,
    readOnly: Boolean,
    container: AppContainer,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
) {
    val context = LocalContext.current
    val file = remember(path) { File(path) }
    val displayName = title.ifBlank { file.name }
    val kind = remember(displayName) { FileClassifier.kindFor(displayName, isDirectory = false) }
    val mime = remember(displayName) { FileClassifier.mimeTypeFor(displayName) }
    val exists = remember(path) { file.exists() && file.isFile }

    val openWith = {
        openWithExternal(context, file, mime) { container.messages.show(it) }
    }
    val share = {
        shareExternally(context, file, mime) { container.messages.show(it) }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = {
                    Text(
                        text = buildString {
                            append(FileClassifier.formatLabel(displayName, kind))
                            if (exists) append(" · ").append(FileFormats.formatSize(file.length()))
                            if (readOnly) append(" · read-only preview")
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackIconButton(onClick = onBack) },
                actions = {
                    if (exists && kind == FileKind.TEXT && !readOnly) {
                        IconButton(onClick = { onEdit(path) }) {
                            Icon(painter = painterResource(R.drawable.ic_edit), contentDescription = "Edit")
                        }
                    }
                    if (exists) {
                        IconButton(onClick = share) {
                            Icon(painter = painterResource(R.drawable.ic_share), contentDescription = "Share")
                        }
                        IconButton(onClick = openWith) {
                            Icon(painter = painterResource(R.drawable.ic_open_in_new), contentDescription = "Open with another app")
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                ),
        ) {
            when {
                !exists -> NoPreview(
                    kind = kind,
                    title = "File not available",
                    message = "This file no longer exists at its original location. It may have been moved, renamed or deleted.",
                    iconRes = R.drawable.ic_file,
                    onOpenWith = null,
                    onShare = null,
                )

                kind == FileKind.IMAGE && ImageFormatSupport.usesCustomDecoder(displayName) ->
                    CustomImagePreview(file = file, displayName = displayName)

                kind == FileKind.IMAGE -> ZoomableImageFile(file = file, displayName = displayName)

                kind == FileKind.PDF -> PdfPreview(file = file)

                kind == FileKind.VIDEO -> VideoPreview(file = file)

                kind == FileKind.AUDIO -> AudioPreview(file = file, displayName = displayName, onMessage = container.messages::show)

                kind == FileKind.DOCUMENT && FileClassifier.isEpub(displayName) -> EpubPreview(file = file)

                kind == FileKind.DOCUMENT && FileClassifier.isFont(displayName) -> FontPreview(file = file, displayName = displayName)

                kind == FileKind.TEXT && FileClassifier.isHtmlDocument(displayName) -> HtmlPreview(file = file)

                kind == FileKind.TEXT -> TextPreview(file = file, displayName = displayName)

                else -> NoPreview(
                    kind = kind,
                    title = if (kind == FileKind.ARCHIVE) "Open this archive from Browse" else "No built-in preview for this format",
                    message = if (kind == FileKind.ARCHIVE) {
                        "Node FS can browse and extract ZIP, TAR, TAR.GZ, TAR.BZ2, TAR.XZ, TAR.ZST and 7z archives. Go back to Browse and tap the archive to open its contents."
                    } else {
                        "${FileClassifier.formatLabel(displayName, kind)} files can't be previewed inside Node FS yet. Open this file with another app or share it."
                    },
                    iconRes = fileIconRes(kind, displayName),
                    onOpenWith = openWith,
                    onShare = share,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoPreview(
    kind: FileKind,
    title: String,
    message: String,
    iconRes: Int,
    onOpenWith: (() -> Unit)?,
    onShare: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        NodeFsIconTile(
            icon = iconRes,
            tint = kindTint(kind),
            size = 96.dp,
            iconSize = 46.dp,
            shape = MaterialTheme.shapes.extraLarge,
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (onOpenWith != null || onShare != null) {
            Spacer(Modifier.height(24.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (onOpenWith != null) {
                    Button(onClick = onOpenWith) {
                        Icon(painter = painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open with…")
                    }
                }
                if (onShare != null) {
                    FilledTonalButton(onClick = onShare) {
                        Icon(painter = painterResource(R.drawable.ic_share), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share")
                    }
                }
            }
        }
    }
}

@Composable
internal fun ZoomableBox(
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 6f)
        scale = nextScale
        offset = if (nextScale > 1f) offset + panChange else Offset.Zero
    }
    Box(
        modifier = modifier
            .clipToBounds()
            .transformable(transformState)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        content(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}

@Composable
private fun ZoomableImageFile(file: File, displayName: String) {
    val context = LocalContext.current
    val model = remember(file.path) { ImageRequest.Builder(context).data(file).crossfade(true).build() }
    ZoomableBox(modifier = Modifier.fillMaxSize()) { transformModifier ->
        SubcomposeAsyncImage(
            model = model,
            contentDescription = displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .then(transformModifier),
            loading = {
                NodeFsLoadingIndicator()
            },
            error = {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    NodeFsIconTile(
                        icon = R.drawable.ic_image,
                        tint = MaterialTheme.colorScheme.error,
                        size = 80.dp,
                        iconSize = 38.dp,
                        shape = MaterialTheme.shapes.extraLarge,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text("Couldn't decode this image", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "The file may be damaged or use an unsupported codec. Try Open with another app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            },
        )
    }
}

// ---- PDF -------------------------------------------------------------------------------------

@Composable
private fun PdfPreview(file: File) {
    var pageCount by remember(file.path) { mutableStateOf<Int?>(null) }
    var loadError by remember(file.path) { mutableStateOf<String?>(null) }
    var pageIndex by remember(file.path) { mutableIntStateOf(0) }

    LaunchedEffect(file.path) {
        runCatching { withContext(Dispatchers.IO) { pdfPageCount(file) } }
            .onSuccess { pageCount = it }
            .onFailure { loadError = it.message ?: "The PDF couldn't be opened." }
    }

    when {
        loadError != null -> NoPreview(
            kind = FileKind.PDF,
            title = "Couldn't open this PDF",
            message = loadError ?: "The document may be damaged or password-protected.",
            iconRes = R.drawable.ic_pdf,
            onOpenWith = null,
            onShare = null,
        )

        pageCount == null -> NodeFsLoadingIndicator()

        pageCount == 0 -> NoPreview(
            kind = FileKind.PDF,
            title = "This PDF has no pages",
            message = "The document appears to be empty.",
            iconRes = R.drawable.ic_pdf,
            onOpenWith = null,
            onShare = null,
        )

        else -> {
            val count = pageCount ?: 1
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    PdfPageImage(file = file, pageIndex = pageIndex)
                }
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .navigationBarsPadding()
                        .padding(bottom = 18.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        IconButton(onClick = { if (pageIndex > 0) pageIndex-- }, enabled = pageIndex > 0) {
                            Icon(painter = painterResource(R.drawable.ic_skip_previous), contentDescription = "Previous page")
                        }
                        Text(
                            text = "${pageIndex + 1} / $count",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        IconButton(onClick = { if (pageIndex < count - 1) pageIndex++ }, enabled = pageIndex < count - 1) {
                            Icon(painter = painterResource(R.drawable.ic_skip_next), contentDescription = "Next page")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPageImage(file: File, pageIndex: Int) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = file.path, key2 = pageIndex) {
        value = withContext(Dispatchers.IO) {
            runCatching { renderPdfPage(file, pageIndex) }.getOrNull()?.asImageBitmap()
        }
    }
    ZoomableBox(modifier = Modifier.fillMaxSize()) { transformModifier ->
        val page = bitmap
        if (page == null) {
            NodeFsLoadingIndicator()
        } else {
            Image(
                bitmap = page,
                contentDescription = "PDF page ${pageIndex + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .then(transformModifier),
            )
        }
    }
}

private fun pdfPageCount(file: File): Int {
    val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    var renderer: PdfRenderer? = null
    try {
        renderer = PdfRenderer(descriptor)
        return renderer.pageCount
    } finally {
        runCatching { renderer?.close() }
        runCatching { descriptor.close() }
    }
}

private fun renderPdfPage(file: File, pageIndex: Int): Bitmap {
    val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    var renderer: PdfRenderer? = null
    var page: PdfRenderer.Page? = null
    try {
        renderer = PdfRenderer(descriptor)
        page = renderer.openPage(pageIndex)
        val scale = (1600f / page.width.toFloat()).coerceIn(1f, 2.5f)
        val width = (page.width * scale).toInt().coerceAtLeast(1)
        val height = (page.height * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    } finally {
        runCatching { page?.close() }
        runCatching { renderer?.close() }
        runCatching { descriptor.close() }
    }
}

// ---- Video -----------------------------------------------------------------------------------

@Composable
private fun VideoPreview(file: File) {
    val context = LocalContext.current
    var error by remember(file.path) { mutableStateOf<String?>(null) }
    val videoView = remember(file.path) { VideoView(context) }

    DisposableEffect(file.path) {
        val controller = MediaController(context)
        controller.setAnchorView(videoView)
        videoView.setMediaController(controller)
        videoView.setOnPreparedListener { player ->
            player.isLooping = false
            runCatching { videoView.start() }
        }
        videoView.setOnErrorListener { _, _, _ ->
            error = "This video can't be played natively. Try Open with another app, or save it and use a dedicated player."
            true
        }
        runCatching { videoView.setVideoPath(file.absolutePath) }
            .onFailure { error = it.message ?: "Couldn't open this video." }
        onDispose {
            runCatching { videoView.stopPlayback() }
        }
    }

    val message = error
    if (message != null) {
        NoPreview(
            kind = FileKind.VIDEO,
            title = "Couldn't play this video",
            message = message,
            iconRes = R.drawable.ic_video,
            onOpenWith = null,
            onShare = null,
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                factory = {
                    videoView.apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        requestFocus()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
            )
        }
    }
}

// ---- Audio -----------------------------------------------------------------------------------

@Composable
private fun AudioPreview(file: File, displayName: String, onMessage: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var prepared by remember(file.path) { mutableStateOf(false) }
    var isPlaying by remember(file.path) { mutableStateOf(false) }
    var duration by remember(file.path) { mutableIntStateOf(0) }
    var position by remember(file.path) { mutableIntStateOf(0) }
    var error by remember(file.path) { mutableStateOf<String?>(null) }
    var metadata by remember(file.path) { mutableStateOf<AudioMetadata?>(null) }
    var showTagEditor by remember(file.path) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val player = remember(file.path) { MediaPlayer() }

    LaunchedEffect(file.path, file.lastModified()) {
        metadata = withContext(Dispatchers.IO) {
            runCatching { AudioMetadataStore.read(file) }.getOrNull()
        }
    }

    DisposableEffect(file.path) {
        runCatching {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener {
                prepared = true
                duration = it.duration.coerceAtLeast(0)
                runCatching { it.start() }
                isPlaying = true
            }
            player.setOnCompletionListener {
                isPlaying = false
                position = duration
            }
            player.setOnErrorListener { _, _, _ ->
                error = "This audio format can't be played natively. Try Open with another app."
                true
            }
            player.prepareAsync()
        }.onFailure { error = it.message ?: "Couldn't open this audio file." }
        onDispose {
            runCatching { player.stop() }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(isPlaying, prepared, file.path) {
        while (isPlaying && prepared) {
            position = runCatching { player.currentPosition }.getOrDefault(position)
            delay(250)
        }
    }

    val message = error
    if (message != null) {
        NoPreview(
            kind = FileKind.AUDIO,
            title = "Couldn't play this audio",
            message = message,
            iconRes = R.drawable.ic_audio,
            onOpenWith = null,
            onShare = null,
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        NodeFsIconTile(
            icon = R.drawable.ic_audio,
            tint = scheme.primary,
            size = 120.dp,
            iconSize = 58.dp,
            shape = MaterialTheme.shapes.extraLargeIncreased,
        )
        Spacer(Modifier.height(22.dp))
        val tags = metadata
        Text(
            text = tags?.title?.takeIf { it.isNotBlank() } ?: displayName,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = buildString {
                append(FileClassifier.formatLabel(displayName)).append(" · ").append(FileFormats.formatSize(file.length()))
                tags?.artist?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(28.dp))
        Slider(
            value = position.toFloat().coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
            onValueChange = { value ->
                if (prepared) {
                    position = value.toInt()
                    runCatching { player.seekTo(value.toInt()) }
                }
            },
            valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
            enabled = prepared,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatPlaybackTime(position), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            Text(formatPlaybackTime(duration), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            FilledTonalIconButton(
                onClick = {
                    if (prepared) {
                        val target = (position - 10_000).coerceAtLeast(0)
                        runCatching { player.seekTo(target) }
                        position = target
                    }
                },
                enabled = prepared,
                modifier = Modifier.size(52.dp),
            ) {
                Icon(painter = painterResource(R.drawable.ic_skip_previous), contentDescription = "Back 10 seconds")
            }
            FilledIconButton(
                onClick = {
                    if (prepared) {
                        if (isPlaying) {
                            runCatching { player.pause() }
                            isPlaying = false
                            position = runCatching { player.currentPosition }.getOrDefault(position)
                        } else {
                            if (duration > 0 && position >= duration - 250) {
                                runCatching { player.seekTo(0) }
                                position = 0
                            }
                            runCatching { player.start() }
                            isPlaying = true
                        }
                    }
                },
                enabled = prepared,
                modifier = Modifier.size(68.dp),
            ) {
                if (!prepared) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp, color = scheme.onPrimary)
                } else if (isPlaying) {
                    Icon(painter = painterResource(R.drawable.ic_pause), contentDescription = "Pause", modifier = Modifier.size(30.dp))
                } else {
                    Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = "Play", modifier = Modifier.size(34.dp))
                }
            }
            FilledTonalIconButton(
                onClick = {
                    if (prepared) {
                        val target = (position + 10_000).coerceAtMost(duration.coerceAtLeast(0))
                        runCatching { player.seekTo(target) }
                        position = target
                    }
                },
                enabled = prepared,
                modifier = Modifier.size(52.dp),
            ) {
                Icon(painter = painterResource(R.drawable.ic_skip_next), contentDescription = "Forward 10 seconds")
            }
        }
        Spacer(Modifier.height(22.dp))
        AudioMetadataCard(
            metadata = metadata,
            editable = AudioMetadataStore.supportsEditing(displayName),
            onEdit = { showTagEditor = true },
        )
    }

    if (showTagEditor) {
        val tags = metadata ?: AudioMetadata()
        AudioTagDialog(
            fileName = file.name,
            metadata = tags,
            onDismiss = { showTagEditor = false },
            onSave = { updated ->
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { AudioMetadataStore.write(file, updated) } }
                        .onSuccess {
                            metadata = updated
                            showTagEditor = false
                            onMessage("Saved tags for ${file.name}")
                        }
                        .onFailure { onMessage(it.message ?: "Couldn't save audio tags.") }
                }
            },
        )
    }
}

@Composable
private fun AudioMetadataCard(metadata: AudioMetadata?, editable: Boolean, onEdit: () -> Unit) {
    val stackVertically = LocalDensity.current.fontScale >= 1.35f
    Surface(
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = metadata?.codec?.takeIf { it.isNotBlank() }?.let { "Tags · $it" } ?: "Tags",
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.primary,
            )
            val rows = listOfNotNull(
                metadata?.title?.takeIf { it.isNotBlank() }?.let { "Title" to it },
                metadata?.artist?.takeIf { it.isNotBlank() }?.let { "Artist" to it },
                metadata?.album?.takeIf { it.isNotBlank() }?.let { "Album" to it },
                metadata?.track?.takeIf { it.isNotBlank() }?.let { "Track" to it },
                metadata?.year?.takeIf { it.isNotBlank() }?.let { "Year" to it },
                metadata?.genre?.takeIf { it.isNotBlank() }?.let { "Genre" to it },
            )
            if (rows.isEmpty()) {
                Text(
                    text = "No embedded title, artist or album tags.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                rows.forEach { (label, value) ->
                    if (stackVertically) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(72.dp),
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (editable) {
                Spacer(Modifier.height(4.dp))
                FilledTonalButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) {
                    Icon(painter = painterResource(R.drawable.ic_edit), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Edit tags")
                }
            }
        }
    }
}

private fun formatPlaybackTime(millis: Int): String {
    val safe = millis.coerceAtLeast(0) / 1000
    return String.format(Locale.US, "%d:%02d", safe / 60, safe % 60)
}

// ---- Text / Markdown -------------------------------------------------------------------------

private sealed interface TextLoadState {
    data object Loading : TextLoadState
    data class Loaded(val text: String, val truncated: Boolean, val totalBytes: Long) : TextLoadState
    data class Failed(val message: String) : TextLoadState
}

@Composable
private fun TextPreview(file: File, displayName: String) {
    var state by remember(file.path) { mutableStateOf<TextLoadState>(TextLoadState.Loading) }
    LaunchedEffect(file.path, file.lastModified()) {
        state = TextLoadState.Loading
        state = withContext(Dispatchers.IO) {
            try {
                when {
                    !file.canRead() -> TextLoadState.Failed("Node FS can't read this file. Check All files access in Settings.")
                    file.length() > MAX_VIEWER_TEXT_BYTES -> {
                        val prefix = ByteArray(MAX_VIEWER_TEXT_BYTES.toInt())
                        var read = 0
                        file.inputStream().use { input ->
                            while (read < prefix.size) {
                                val count = input.read(prefix, read, prefix.size - read)
                                if (count < 0) break
                                read += count
                            }
                        }
                        TextLoadState.Loaded(String(prefix, 0, read, Charsets.UTF_8), truncated = true, totalBytes = file.length())
                    }
                    else -> TextLoadState.Loaded(file.readText(Charsets.UTF_8), truncated = false, totalBytes = file.length())
                }
            } catch (error: Throwable) {
                TextLoadState.Failed(error.message ?: "Couldn't read this file as UTF-8 text.")
            }
        }
    }
    when (val current = state) {
        TextLoadState.Loading -> NodeFsLoadingIndicator()
        is TextLoadState.Failed -> NoPreview(
            kind = FileKind.TEXT,
            title = "Couldn't preview this text",
            message = current.message,
            iconRes = fileIconRes(FileKind.TEXT, displayName),
            onOpenWith = null,
            onShare = null,
        )
        is TextLoadState.Loaded -> {
            val extension = FileClassifier.extensionOf(displayName)
            Column(modifier = Modifier.fillMaxSize()) {
                if (current.truncated) {
                    Surface(
                        shape = MaterialTheme.shapes.largeIncreased,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = "Showing the first ${FileFormats.formatSize(MAX_VIEWER_TEXT_BYTES)} of ${FileFormats.formatSize(current.totalBytes)}. Open with another app to view the whole file.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (extension == "md" || extension == "markdown") {
                        MarkdownText(
                            markdown = current.text,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                        )
                    } else {
                        CodePreview(text = current.text, displayName = displayName)
                    }
                }
            }
        }
    }
}

@Composable
private fun CodePreview(text: String, displayName: String) {
    val colors = rememberSyntaxColors()
    val language = remember(displayName) { languageForFileName(displayName) }
    val highlighted = remember(text, language, colors) { highlightCode(text, language, colors) }
    SelectionContainer(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Text(
            text = highlighted,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = FontFamily.Monospace,
                lineHeight = 21.sp,
                fontSize = 13.sp,
            ),
        )
    }
}

// ---- External apps ---------------------------------------------------------------------------

private fun openWithExternal(context: Context, file: File, mime: String, onMessage: (String) -> Unit) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(intent, "Open with")
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }.onFailure { onMessage(it.message ?: "No app on this device can open this file.") }
}

private fun shareExternally(context: Context, file: File, mime: String, onMessage: (String) -> Unit) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri(file.name, uri)
        val chooser = Intent.createChooser(intent, "Share ${file.name}")
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }.onFailure { onMessage(it.message ?: "No app on this device can receive this file.") }
}
