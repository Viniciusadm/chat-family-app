package com.archieapps.chatapp.ui.components

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.archieapps.chatapp.R
import com.archieapps.chatapp.data.media.PhotoFiles
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.memberTone
import com.archieapps.chatapp.ui.theme.textStyle
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filter
import okio.Path.Companion.toOkioPath

data class RemotePhoto(val url: String)

val LocalImageLoader = staticCompositionLocalOf<ImageLoader> { error("ImageLoader missing") }

fun createImageLoader(context: Context, photos: PhotoFiles): ImageLoader = ImageLoader.Builder(context)
    .components {
        add(Keyer<RemotePhoto> { photo, _ -> photo.url })
        add(
            Fetcher.Factory<RemotePhoto> { photo, options, _ ->
                Fetcher {
                    val file = photos.file(photo.url)
                    SourceFetchResult(ImageSource(file.toOkioPath(), options.fileSystem), null, DataSource.DISK)
                }
            },
        )
    }
    .build()

@Composable
fun Photo(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    crossfadeMillis: Int = 0,
    onFailure: () -> Unit = {},
) {
    val context = LocalContext.current
    val request = remember(url, context) {
        ImageRequest.Builder(context).data(RemotePhoto(url)).crossfade(crossfadeMillis).build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        imageLoader = LocalImageLoader.current,
        modifier = modifier,
        contentScale = contentScale,
        onError = { onFailure() },
    )
}

@Composable
fun LocalPhoto(
    path: String,
    modifier: Modifier = Modifier,
    crossfadeMillis: Int = 0,
    contentScale: ContentScale = ContentScale.Crop,
    maxSide: Int? = null,
) {
    val context = LocalContext.current
    val request = remember(path, context, maxSide) {
        ImageRequest.Builder(context).data(File(path)).crossfade(crossfadeMillis).apply {
            if (maxSide != null) {
                size(maxSide, maxSide)
                memoryCachePolicy(CachePolicy.DISABLED)
            }
        }.build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        imageLoader = LocalImageLoader.current,
        modifier = modifier,
        contentScale = contentScale,
    )
}

fun initials(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
        .joinToString("") { String(Character.toChars(it.codePointAt(0))) }.uppercase()

@Composable
fun Avatar(name: String, photoUrl: String?, size: Dp, @DrawableRes icon: Int = R.drawable.ic_person_outline) {
    val colors = Theme.colors
    val group = icon == R.drawable.ic_people_outline
    val shape = if (group) RoundedCornerShape(size * 0.32f) else CircleShape
    var failed by remember(photoUrl) { mutableStateOf(false) }
    val letters = remember(name) { initials(name) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(if (group) colors.primaryTintStrong else memberTone(name).fill)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (photoUrl != null && !failed) {
            Photo(photoUrl, Modifier.fillMaxSize(), crossfadeMillis = 120) { failed = true }
        } else if (group || letters.isEmpty()) {
            Icon(icon, (size.value * 0.5f).roundToInt().dp, if (group) colors.primary else Color.White)
        } else {
            val style = remember(size) { textStyle(maxOf(12, (size.value * 0.38f).roundToInt()), FontWeight.Bold) }
            Label(letters, style, Color.White, maxLines = 1)
        }
    }
}
