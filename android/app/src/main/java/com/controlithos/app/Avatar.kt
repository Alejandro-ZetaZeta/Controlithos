package com.controlithos.app

import android.graphics.Outline
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import android.graphics.ImageDecoder
import androidx.compose.ui.text.TextStyle

@Composable
fun GifAvatar(
    path: String?,
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
    ringColor: Color? = null,
    ringWidth: Dp = 1.5.dp,
) {
    val ring = ringColor ?: MythAmber
    var drawable by remember(path) { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(path) {
        drawable = if (path.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                try {
                    val file = File(path)
                    if (file.exists() && file.length() > 0) {
                        ImageDecoder.decodeDrawable(ImageDecoder.createSource(file))
                    } else null
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MythPanelHi)
            .border(ringWidth, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val d = drawable
        if (d != null) {
            AndroidView(
                modifier = Modifier.matchParentSize(),
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        clipToOutline = true
                        outlineProvider = object : ViewOutlineProvider() {
                            override fun getOutline(view: View, outline: Outline) {
                                outline.setOval(0, 0, view.width, view.height)
                            }
                        }
                    }
                },
                update = { iv ->
                    if (iv.drawable !== d) {
                        iv.setImageDrawable(d)
                    }
                    if (d is AnimatedImageDrawable) {
                        d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        if (!d.isRunning) {
                            try {
                                d.start()
                            } catch (_: Exception) {
                            }
                        }
                    }
                },
            )
        } else {
            Text(
                text = name.trim().take(1).uppercase().ifBlank { "M" },
                style = TextStyle(
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.42f).sp,
                    color = MythCyan,
                ),
            )
        }
    }
}
