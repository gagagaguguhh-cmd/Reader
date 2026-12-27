package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Size
import java.io.File

@Composable
fun MangaCoverImage(
    localPath: String,
    remoteUrl: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    isBlurred: Boolean = false,
    showBlurHint: Boolean = true,
    showReblurHint: Boolean = false
) {
    val context = LocalContext.current
    val imageRequest = remember(localPath, remoteUrl) {
        val localFile = if (localPath.isNotBlank()) {
            val f = File(localPath)
            val len = f.length()
            if (len > 0L) f to len else null
        } else null
        val target: Any? = localFile?.first ?: remoteUrl.takeIf { it.isNotBlank() }
        val isLocalFile = localFile != null
        val cacheKey = when {
            localFile != null -> "cover_${localPath}_${localFile.second}"
            remoteUrl.isNotBlank() -> "cover_url_$remoteUrl"
            else -> null
        }
        if (target != null && cacheKey != null) {
            ImageRequest.Builder(context)
                .data(target)
                .memoryCacheKey(cacheKey)
                .size(Size(360, 520))
                .precision(Precision.INEXACT)
                .bitmapConfig(Bitmap.Config.RGB_565)
                .diskCachePolicy(if (isLocalFile) CachePolicy.DISABLED else CachePolicy.ENABLED)
                .crossfade(false)
                .build()
        } else {
            null
        }
    }

    val supportsNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoStories,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            modifier = Modifier.size(28.dp)
        )
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = if (isBlurred) "Sampul disamarkan — $contentDescription" else contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isBlurred && supportsNativeBlur) Modifier.blur(22.dp) else Modifier)
            )
        }
        AnimatedVisibility(
            visible = isBlurred,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            if (supportsNativeBlur) {
                                listOf(
                                    Color.Black.copy(alpha = 0.42f),
                                    Color.Black.copy(alpha = 0.68f)
                                )
                            } else {
                                // API 24–30 fallback: heavy privacy veil so NSFW art is fully obscured
                                listOf(
                                    Color(0xF0111319),
                                    Color(0xF50B0C10)
                                )
                            }
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (showBlurHint) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .border(0.75.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = "Cover disamarkan",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "18+ • Ketuk",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 1
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Rounded.VisibilityOff,
                        contentDescription = "Cover disamarkan",
                        tint = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = !isBlurred && showReblurHint,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (showBlurHint) 38.dp else 4.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.62f),
                shape = RoundedCornerShape(999.dp)
            ) {
                if (showBlurHint) {
                    androidx.compose.foundation.layout.Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VisibilityOff,
                            contentDescription = "Ketuk sampul untuk blur lagi",
                            tint = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Ketuk blur",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 1
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Rounded.VisibilityOff,
                        contentDescription = "Ketuk sampul untuk blur lagi",
                        tint = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier
                            .padding(4.dp)
                            .size(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun EmptyStatePanel(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (action != null) {
            Spacer(modifier = Modifier.height(18.dp))
            action()
        }
    }
}

fun sourceBadgeSolidColor(source: String): Color = when (source) {
    com.example.data.remote.MangaSource.NHENTAI -> Color(0xFFBE123C)
    com.example.data.remote.MangaSource.DOUJINDESU -> Color(0xFF6D28D9)
    com.example.data.remote.MangaSource.KOMIKU -> Color(0xFF047857)
    com.example.data.remote.MangaSource.VORATOON -> Color(0xFF0284C7)
    else -> Color(0xFFE11D48)
}

@Composable
fun sourceBadgeColors(source: String): Pair<Color, Color> = when (source) {
    com.example.data.remote.MangaSource.NHENTAI -> Color(0xFFBE123C).copy(alpha = 0.22f) to Color(0xFFFB7185)
    com.example.data.remote.MangaSource.DOUJINDESU -> Color(0xFF6D28D9).copy(alpha = 0.22f) to Color(0xFFA78BFA)
    com.example.data.remote.MangaSource.KOMIKU -> Color(0xFF047857).copy(alpha = 0.22f) to Color(0xFF34D399)
    com.example.data.remote.MangaSource.VORATOON -> Color(0xFF0284C7).copy(alpha = 0.22f) to Color(0xFF38BDF8)
    else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.primary
}
