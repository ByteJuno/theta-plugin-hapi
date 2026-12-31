package io.github.bytejuno.theta.plugin.hapi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun HapiBackIcon(tint: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(size.width * 0.62f, size.height * 0.22f)
            lineTo(size.width * 0.34f, size.height * 0.50f)
            lineTo(size.width * 0.62f, size.height * 0.78f)
        }
        drawPath(path, tint, style = stroke)
    }
}

@Composable
internal fun HapiChevronDownIcon(tint: Color, modifier: Modifier = Modifier.size(13.dp)) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(size.width * 0.2f, size.height * 0.36f)
            lineTo(size.width * 0.5f, size.height * 0.66f)
            lineTo(size.width * 0.8f, size.height * 0.36f)
        }
        drawPath(path, tint, style = stroke)
    }
}

@Composable
internal fun HapiChevronLeftIcon(tint: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(size.width * 0.64f, size.height * 0.22f)
            lineTo(size.width * 0.36f, size.height * 0.50f)
            lineTo(size.width * 0.64f, size.height * 0.78f)
        }
        drawPath(path, tint, style = stroke)
    }
}

@Composable
internal fun HapiChevronRightIcon(tint: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(size.width * 0.36f, size.height * 0.22f)
            lineTo(size.width * 0.64f, size.height * 0.50f)
            lineTo(size.width * 0.36f, size.height * 0.78f)
        }
        drawPath(path, tint, style = stroke)
    }
}

@Composable
internal fun HapiCloseIcon(tint: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.12f
        val pad = size.minDimension * 0.24f
        drawLine(tint, Offset(pad, pad), Offset(size.width - pad, size.height - pad), sw, StrokeCap.Round)
        drawLine(tint, Offset(size.width - pad, pad), Offset(pad, size.height - pad), sw, StrokeCap.Round)
    }
}

@Composable
internal fun HapiGearIcon(tint: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.095f
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val outer = size.minDimension * 0.42f
        val inner = size.minDimension * 0.30f
        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val x1 = cx + (cos(angle) * inner).toFloat()
            val y1 = cy + (sin(angle) * inner).toFloat()
            val x2 = cx + (cos(angle) * outer).toFloat()
            val y2 = cy + (sin(angle) * outer).toFloat()
            drawLine(tint, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw * 1.45f, cap = StrokeCap.Round)
        }
        drawCircle(tint, radius = size.minDimension * 0.28f, center = Offset(cx, cy), style = Stroke(width = sw))
        drawCircle(tint, radius = size.minDimension * 0.12f, center = Offset(cx, cy), style = Stroke(width = sw))
    }
}

@Composable
internal fun HapiMoreHorizIcon(tint: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier = modifier) {
        val r = size.minDimension * 0.085f
        val cy = size.height * 0.5f
        drawCircle(tint, r, Offset(size.width * 0.24f, cy))
        drawCircle(tint, r, Offset(size.width * 0.50f, cy))
        drawCircle(tint, r, Offset(size.width * 0.76f, cy))
    }
}

@Composable
internal fun HapiGlobeIcon(tint: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val r = size.minDimension * 0.39f
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        drawCircle(tint, radius = r, center = Offset(cx, cy), style = stroke)
        drawOval(
            color = tint,
            topLeft = Offset(cx - r * 0.46f, cy - r),
            size = Size(r * 0.92f, r * 2f),
            style = stroke,
        )
        drawLine(tint, Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
internal fun HapiNativeChatIcon(tint: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.105f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.14f, size.height * 0.18f),
            size = Size(size.width * 0.72f, size.height * 0.54f),
            cornerRadius = CornerRadius(size.minDimension * 0.16f, size.minDimension * 0.16f),
            style = stroke,
        )
        drawLine(tint, Offset(size.width * 0.30f, size.height * 0.40f), Offset(size.width * 0.70f, size.height * 0.40f), sw, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.30f, size.height * 0.54f), Offset(size.width * 0.56f, size.height * 0.54f), sw, StrokeCap.Round)
        val tail = Path().apply {
            moveTo(size.width * 0.30f, size.height * 0.72f)
            lineTo(size.width * 0.24f, size.height * 0.85f)
            lineTo(size.width * 0.44f, size.height * 0.72f)
        }
        drawPath(tail, tint, style = stroke)
    }
}

@Composable
internal fun HapiRefreshIcon(tint: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.105f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val pad = size.minDimension * 0.18f
        drawArc(
            color = tint,
            startAngle = -55f,
            sweepAngle = 295f,
            useCenter = false,
            topLeft = Offset(pad, pad),
            size = Size(size.width - pad * 2, size.height - pad * 2),
            style = stroke,
        )
        val arrow = Path().apply {
            moveTo(size.width * 0.74f, size.height * 0.16f)
            lineTo(size.width * 0.79f, size.height * 0.34f)
            lineTo(size.width * 0.61f, size.height * 0.33f)
        }
        drawPath(arrow, tint, style = stroke)
    }
}

@Composable
internal fun HapiArrowUpIcon(tint: Color, modifier: Modifier = Modifier.size(17.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.13f
        val cx = size.width * 0.5f
        drawLine(tint, Offset(cx, size.height * 0.80f), Offset(cx, size.height * 0.24f), sw, StrokeCap.Round)
        val head = Path().apply {
            moveTo(size.width * 0.25f, size.height * 0.46f)
            lineTo(cx, size.height * 0.21f)
            lineTo(size.width * 0.75f, size.height * 0.46f)
        }
        drawPath(head, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun HapiSendIcon(tint: Color, modifier: Modifier = Modifier.size(18.dp)) {
    HapiArrowUpIcon(tint = tint, modifier = modifier)
}

@Composable
internal fun HapiStopIcon(tint: Color, modifier: Modifier = Modifier.size(13.dp)) {
    Canvas(modifier = modifier) {
        val pad = size.minDimension * 0.14f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(size.width - pad * 2, size.height - pad * 2),
            cornerRadius = CornerRadius(size.minDimension * 0.22f, size.minDimension * 0.22f),
        )
    }
}

@Composable
internal fun HapiPlusIcon(tint: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.11f
        val mid = size.minDimension * 0.5f
        val pad = size.minDimension * 0.22f
        drawLine(tint, Offset(mid, pad), Offset(mid, size.height - pad), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(pad, mid), Offset(size.width - pad, mid), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
internal fun HapiCopyIcon(tint: Color, modifier: Modifier = Modifier.size(14.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.11f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.34f, size.height * 0.34f),
            size = Size(size.width * 0.52f, size.height * 0.52f),
            cornerRadius = CornerRadius(size.minDimension * 0.12f, size.minDimension * 0.12f),
            style = stroke,
        )
        val back = Path().apply {
            moveTo(size.width * 0.66f, size.height * 0.34f)
            lineTo(size.width * 0.66f, size.height * 0.18f)
            lineTo(size.width * 0.18f, size.height * 0.18f)
            lineTo(size.width * 0.18f, size.height * 0.66f)
            lineTo(size.width * 0.34f, size.height * 0.66f)
        }
        drawPath(back, tint, style = stroke)
    }
}

@Composable
internal fun HapiCheckIcon(tint: Color, modifier: Modifier = Modifier.size(14.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.14f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(size.width * 0.18f, size.height * 0.52f)
            lineTo(size.width * 0.42f, size.height * 0.74f)
            lineTo(size.width * 0.84f, size.height * 0.26f)
        }
        drawPath(path, tint, style = stroke)
    }
}

@Composable
internal fun HapiTrayIcon(tint: Color, modifier: Modifier = Modifier.size(17.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.10f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body = Path().apply {
            moveTo(size.width * 0.16f, size.height * 0.54f)
            lineTo(size.width * 0.28f, size.height * 0.24f)
            lineTo(size.width * 0.72f, size.height * 0.24f)
            lineTo(size.width * 0.84f, size.height * 0.54f)
            lineTo(size.width * 0.84f, size.height * 0.76f)
            lineTo(size.width * 0.16f, size.height * 0.76f)
            close()
        }
        drawPath(body, tint, style = stroke)
        val notch = Path().apply {
            moveTo(size.width * 0.16f, size.height * 0.54f)
            lineTo(size.width * 0.36f, size.height * 0.54f)
            lineTo(size.width * 0.42f, size.height * 0.64f)
            lineTo(size.width * 0.58f, size.height * 0.64f)
            lineTo(size.width * 0.64f, size.height * 0.54f)
            lineTo(size.width * 0.84f, size.height * 0.54f)
        }
        drawPath(notch, tint, style = stroke)
    }
}

@Composable
internal fun HapiClockIcon(tint: Color, modifier: Modifier = Modifier.size(17.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.105f
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        drawCircle(tint, size.minDimension * 0.38f, Offset(cx, cy), style = Stroke(width = sw))
        drawLine(tint, Offset(cx, cy), Offset(cx, size.height * 0.28f), sw, StrokeCap.Round)
        drawLine(tint, Offset(cx, cy), Offset(size.width * 0.68f, cy + size.height * 0.08f), sw, StrokeCap.Round)
    }
}

@Composable
internal fun HapiTerminalIcon(tint: Color, modifier: Modifier = Modifier.size(17.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.10f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.12f, size.height * 0.18f),
            size = Size(size.width * 0.76f, size.height * 0.64f),
            cornerRadius = CornerRadius(size.minDimension * 0.14f, size.minDimension * 0.14f),
            style = stroke,
        )
        val prompt = Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.38f)
            lineTo(size.width * 0.44f, size.height * 0.50f)
            lineTo(size.width * 0.28f, size.height * 0.62f)
        }
        drawPath(prompt, tint, style = stroke)
        drawLine(tint, Offset(size.width * 0.52f, size.height * 0.62f), Offset(size.width * 0.70f, size.height * 0.62f), sw, StrokeCap.Round)
    }
}

@Composable
internal fun HapiFolderIcon(tint: Color, modifier: Modifier = Modifier.size(17.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.10f
        val path = Path().apply {
            moveTo(size.width * 0.14f, size.height * 0.28f)
            lineTo(size.width * 0.40f, size.height * 0.28f)
            lineTo(size.width * 0.48f, size.height * 0.38f)
            lineTo(size.width * 0.86f, size.height * 0.38f)
            lineTo(size.width * 0.86f, size.height * 0.78f)
            lineTo(size.width * 0.14f, size.height * 0.78f)
            close()
        }
        drawPath(path, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun HapiFileIcon(tint: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.10f
        val path = Path().apply {
            moveTo(size.width * 0.24f, size.height * 0.14f)
            lineTo(size.width * 0.60f, size.height * 0.14f)
            lineTo(size.width * 0.78f, size.height * 0.32f)
            lineTo(size.width * 0.78f, size.height * 0.86f)
            lineTo(size.width * 0.24f, size.height * 0.86f)
            close()
        }
        drawPath(path, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(size.width * 0.36f, size.height * 0.52f), Offset(size.width * 0.64f, size.height * 0.52f), sw, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.36f, size.height * 0.68f), Offset(size.width * 0.58f, size.height * 0.68f), sw, StrokeCap.Round)
    }
}

@Composable
internal fun HapiGitBranchIcon(tint: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.105f
        val r = size.minDimension * 0.11f
        val leftX = size.width * 0.28f
        val rightX = size.width * 0.72f
        drawCircle(tint, r, Offset(leftX, size.height * 0.24f), style = Stroke(sw))
        drawCircle(tint, r, Offset(leftX, size.height * 0.76f), style = Stroke(sw))
        drawCircle(tint, r, Offset(rightX, size.height * 0.32f), style = Stroke(sw))
        drawLine(tint, Offset(leftX, size.height * 0.35f), Offset(leftX, size.height * 0.65f), sw, StrokeCap.Round)
        val curve = Path().apply {
            moveTo(rightX, size.height * 0.43f)
            cubicTo(rightX, size.height * 0.62f, leftX, size.height * 0.52f, leftX, size.height * 0.65f)
        }
        drawPath(curve, tint, style = Stroke(sw, cap = StrokeCap.Round))
    }
}

@Composable
internal fun HapiSearchIcon(tint: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.115f
        val r = size.minDimension * 0.27f
        val cx = size.width * 0.43f
        val cy = size.height * 0.43f
        drawCircle(tint, r, Offset(cx, cy), style = Stroke(sw))
        drawLine(tint, Offset(cx + r * 0.72f, cy + r * 0.72f), Offset(size.width * 0.82f, size.height * 0.82f), sw, StrokeCap.Round)
    }
}

@Composable
internal fun HapiPinIcon(tint: Color, modifier: Modifier = Modifier.size(14.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.11f
        val path = Path().apply {
            moveTo(size.width * 0.32f, size.height * 0.18f)
            lineTo(size.width * 0.68f, size.height * 0.18f)
            lineTo(size.width * 0.62f, size.height * 0.48f)
            lineTo(size.width * 0.76f, size.height * 0.60f)
            lineTo(size.width * 0.24f, size.height * 0.60f)
            lineTo(size.width * 0.38f, size.height * 0.48f)
            close()
        }
        drawPath(path, tint, style = Stroke(sw, join = StrokeJoin.Round))
        drawLine(tint, Offset(size.width * 0.50f, size.height * 0.60f), Offset(size.width * 0.50f, size.height * 0.88f), sw, StrokeCap.Round)
    }
}

@Composable
internal fun HapiEditIcon(tint: Color, modifier: Modifier = Modifier.size(15.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.105f
        val path = Path().apply {
            moveTo(size.width * 0.20f, size.height * 0.80f)
            lineTo(size.width * 0.26f, size.height * 0.58f)
            lineTo(size.width * 0.68f, size.height * 0.16f)
            lineTo(size.width * 0.84f, size.height * 0.32f)
            lineTo(size.width * 0.42f, size.height * 0.74f)
            close()
        }
        drawPath(path, tint, style = Stroke(sw, join = StrokeJoin.Round))
    }
}

@Composable
internal fun HapiTrashIcon(tint: Color, modifier: Modifier = Modifier.size(15.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.105f
        drawLine(tint, Offset(size.width * 0.20f, size.height * 0.26f), Offset(size.width * 0.80f, size.height * 0.26f), sw, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.38f, size.height * 0.16f), Offset(size.width * 0.62f, size.height * 0.16f), sw, StrokeCap.Round)
        val body = Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.26f)
            lineTo(size.width * 0.32f, size.height * 0.84f)
            lineTo(size.width * 0.68f, size.height * 0.84f)
            lineTo(size.width * 0.72f, size.height * 0.26f)
        }
        drawPath(body, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun HapiArchiveIcon(tint: Color, modifier: Modifier = Modifier.size(15.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.105f
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.14f, size.height * 0.18f),
            size = Size(size.width * 0.72f, size.height * 0.18f),
            cornerRadius = CornerRadius(size.minDimension * 0.06f),
            style = Stroke(sw),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.20f, size.height * 0.36f),
            size = Size(size.width * 0.60f, size.height * 0.46f),
            cornerRadius = CornerRadius(size.minDimension * 0.08f),
            style = Stroke(sw),
        )
        drawLine(tint, Offset(size.width * 0.40f, size.height * 0.56f), Offset(size.width * 0.60f, size.height * 0.56f), sw, StrokeCap.Round)
    }
}

@Composable
internal fun HapiWarningIcon(tint: Color, modifier: Modifier = Modifier.size(15.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.11f
        val tri = Path().apply {
            moveTo(size.width * 0.50f, size.height * 0.16f)
            lineTo(size.width * 0.88f, size.height * 0.82f)
            lineTo(size.width * 0.12f, size.height * 0.82f)
            close()
        }
        drawPath(tri, tint, style = Stroke(sw, join = StrokeJoin.Round))
        drawLine(tint, Offset(size.width * 0.50f, size.height * 0.42f), Offset(size.width * 0.50f, size.height * 0.60f), sw, StrokeCap.Round)
        drawCircle(tint, size.minDimension * 0.055f, Offset(size.width * 0.50f, size.height * 0.71f))
    }
}

@Composable
internal fun HapiToolKindIcon(canonicalName: String, tint: Color, modifier: Modifier = Modifier.size(15.dp)) {
    when (canonicalName.lowercase()) {
        "bash", "shell", "exec", "run_command" -> HapiTerminalIcon(tint = tint, modifier = modifier)
        "read", "view_file", "read_file" -> HapiFileIcon(tint = tint, modifier = modifier)
        "edit", "write", "replace_file_content", "write_to_file" -> HapiEditIcon(tint = tint, modifier = modifier)
        "grep", "search", "glob" -> HapiSearchIcon(tint = tint, modifier = modifier)
        "ls", "list_dir" -> HapiFolderIcon(tint = tint, modifier = modifier)
        else -> HapiGearIcon(tint = tint, modifier = modifier)
    }
}

@Composable
internal fun HapiFlavorIcon(flavor: String, modifier: Modifier = Modifier.size(16.dp)) {
    when (flavor.lowercase()) {
        "claude" -> {
            val coral = Color(0xFFD97757)
            Canvas(modifier = modifier) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val sw = size.minDimension * 0.12f
                val r = size.minDimension * 0.42f
                for (i in 0 until 8) {
                    val a = i * (PI / 4.0)
                    drawLine(
                        coral,
                        Offset(cx, cy),
                        Offset(cx + (cos(a) * r).toFloat(), cy + (sin(a) * r).toFloat()),
                        strokeWidth = sw,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
        "codex", "openai" -> {
            val blue = Color(0xFF5B7FFF)
            Canvas(modifier = modifier) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                drawCircle(blue, size.minDimension * 0.46f, Offset(cx, cy))
                val sw = size.minDimension * 0.12f
                val p = Path().apply {
                    moveTo(size.width * 0.34f, size.height * 0.36f)
                    lineTo(size.width * 0.50f, size.height * 0.50f)
                    lineTo(size.width * 0.34f, size.height * 0.64f)
                }
                drawPath(p, Color.White, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawLine(Color.White, Offset(size.width * 0.54f, size.height * 0.64f), Offset(size.width * 0.68f, size.height * 0.64f), sw, StrokeCap.Round)
            }
        }
        "gemini" -> {
            val blue = Color(0xFF4C8DF6)
            Canvas(modifier = modifier) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val p = Path().apply {
                    moveTo(cx, size.height * 0.08f)
                    quadraticTo(cx, cy, size.width * 0.92f, cy)
                    quadraticTo(cx, cy, cx, size.height * 0.92f)
                    quadraticTo(cx, cy, size.width * 0.08f, cy)
                    quadraticTo(cx, cy, cx, size.height * 0.08f)
                    close()
                }
                drawPath(p, blue)
            }
        }
        "agy", "antigravity" -> {
            val violet = Color(0xFF7C5CFF)
            Canvas(modifier = modifier) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                drawCircle(violet.copy(alpha = 0.18f), size.minDimension * 0.48f, Offset(cx, cy))
                val p = Path().apply {
                    moveTo(cx, size.height * 0.18f)
                    lineTo(size.width * 0.78f, size.height * 0.80f)
                    lineTo(cx, size.height * 0.64f)
                    lineTo(size.width * 0.22f, size.height * 0.80f)
                    close()
                }
                drawPath(p, violet)
            }
        }
        else -> {
            val label = flavor.take(1).uppercase().ifBlank { "H" }
            val tint = when (flavor.lowercase()) {
                "cursor" -> Color(0xFF22A06B)
                "copilot" -> Color(0xFF0E7490)
                "kimi" -> Color(0xFFEC4899)
                "grok" -> Color(0xFF334155)
                else -> Color(0xFF64748B)
            }
            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(tint.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = tint,
                )
            }
        }
    }
}

internal fun thetaCardColor(isDark: Boolean, surfaceContainerLow: Color, surfaceContainerLowest: Color): Color =
    if (isDark) surfaceContainerLow else surfaceContainerLowest

internal fun thetaGlassColor(isDark: Boolean, surfaceContainerHigh: Color): Color =
    if (isDark) surfaceContainerHigh.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.90f)

internal val ThetaHairline: Dp = 0.5.dp
