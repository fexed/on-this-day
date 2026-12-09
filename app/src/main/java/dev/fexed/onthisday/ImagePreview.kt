package dev.fexed.onthisday

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException

internal data class ImageTransform(val zoom: Float = 1f, val offset: Offset = Offset.Zero)

internal fun imageTransform(
    current: ImageTransform,
    bounds: IntSize,
    newZoom: Float,
    pan: Offset = Offset.Zero,
    centroid: Offset = Offset(bounds.width / 2f, bounds.height / 2f)
): ImageTransform {
    val zoom = newZoom.coerceIn(1f, 5f)
    if (zoom == 1f) return ImageTransform()
    val focus = centroid - Offset(bounds.width / 2f, bounds.height / 2f)
    val ratio = zoom / current.zoom
    val moved = current.offset * ratio + focus * (1f - ratio) + pan
    val maxX = bounds.width * (zoom - 1f) / 2f
    val maxY = bounds.height * (zoom - 1f) / 2f
    return ImageTransform(zoom, Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY)))
}

@Composable
internal fun ImagePreview(image: EventImage, thumbnail: ByteArray, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var data by remember(image, thumbnail) { mutableStateOf(thumbnail) }
    var zoom by remember(image) { mutableFloatStateOf(1f) }
    var offset by remember(image) { mutableStateOf(Offset.Zero) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }

    fun transform(
        newZoom: Float,
        pan: Offset = Offset.Zero,
        centroid: Offset = Offset(bounds.width / 2f, bounds.height / 2f)
    ) {
        val result = imageTransform(ImageTransform(zoom, offset), bounds, newZoom, pan, centroid)
        zoom = result.zoom
        offset = result.offset
    }

    LaunchedEffect(image, thumbnail) {
        try {
            EventImages.loadPreview(image)?.let { data = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Log.w("ImagePreview", "Unable to load larger image", e)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.84f))) {
            Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { bounds = it }) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(data).size(1280).build(),
                    contentDescription = stringResource(R.string.event_image_description),
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(bounds) {
                            detectTransformGestures { centroid, pan, gestureZoom, _ ->
                                transform(zoom * gestureZoom, pan, centroid)
                            }
                        }
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = offset.x
                            translationY = offset.y
                        },
                    contentScale = ContentScale.Fit,
                    onError = {
                        Log.w("ImagePreview", "Image decode failed", it.result.throwable)
                        if (data !== thumbnail) data = thumbnail
                    }
                )
            }
            val zoomOut = stringResource(R.string.zoom_out)
            val zoomIn = stringResource(R.string.zoom_in)
            Row(
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(onClick = { transform(zoom / 1.5f) }, enabled = zoom > 1f) {
                    Text("-", color = Color.White, modifier = Modifier.semantics { contentDescription = zoomOut })
                }
                TextButton(onClick = { transform(zoom * 1.5f) }, enabled = zoom < 5f) {
                    Text("+", color = Color.White, modifier = Modifier.semantics { contentDescription = zoomIn })
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close), color = Color.White) }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.75f)).navigationBarsPadding()
                    .heightIn(max = 160.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)
            ) {
                TextButton(onClick = { uriHandler.openUri(image.fileUrl) }) {
                    Text(
                        stringResource(R.string.image_creator, ImageMetadata.title(image).orEmpty(), image.creator),
                        color = Color.White
                    )
                }
                TextButton(onClick = { uriHandler.openUri(image.licenseUrl) }) {
                    Text(image.license, color = Color.White)
                }
            }
        }
    }
}
