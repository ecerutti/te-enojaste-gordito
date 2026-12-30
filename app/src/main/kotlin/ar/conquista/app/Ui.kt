package ar.conquista.app

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*

val Bg = Color(0xFF0E2233); val Panel = Color(0xFF142E43); val Panel2 = Color(0xFF1D3E58); val Ink = Color(0xFFF2EBDD); val Dim = Color(0xFFA9BCCB); val Gold = Color(0xFFE9B949); val Danger = Color(0xFFE06A5B); val Good = Color(0xFF7CC98A)
val Title = FontFamily.Serif

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(darkColorScheme(primary = Gold, onPrimary = Color(0xFF2A1E00), background = Bg, onBackground = Ink, surface = Panel, onSurface = Ink, surfaceVariant = Panel2, onSurfaceVariant = Dim)) {
    CompositionLocalProvider(LocalContentColor provides Ink, content = content)
}

@Composable
fun T(s: String, size: Int = 14, color: Color = Ink, bold: Boolean = false, modifier: Modifier = Modifier, align: TextAlign? = null, lines: Int = Int.MAX_VALUE, family: FontFamily? = null) =
    Text(s, modifier, color, size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis, fontFamily = family, lineHeight = (size * 1.28f).sp)

/** Texto de un botón: si no entra se achica un poco en vez de cortarse. */
@Composable
fun FitText(s: String, size: Int, color: Color, bold: Boolean, lines: Int, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center) =
    BasicText(s, modifier, TextStyle(color, size.sp, if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = align, lineHeight = 1.22.em), maxLines = lines, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(8.sp, size.sp, .5.sp))

/** Botón del juego. Altura mínima de 44 dp salvo que se pida compacto. */
@Composable
fun Btn(text: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, danger: Boolean = false, compact: Boolean = false, sub: String? = null, onClick: () -> Unit) {
    val part = if (primary) Part.MAIN else if (danger) Part.DANGER else Part.KEY; val fg = skin().of(part).ink
    Column(modifier.skin(part, 10.dp, on = enabled).clickable(enabled = enabled, onClick = onClick).heightIn(min = if (compact) 38.dp else 44.dp).padding(horizontal = 10.dp, vertical = if (compact) 3.dp else 5.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        FitText(text, if (compact) 13 else 15, fg, true, 2)
        if (sub != null) T(sub, 11, fg.copy(.8f), align = TextAlign.Center, lines = 2)
    }
}

@Composable
fun Choice(options: List<String>, selected: Int, modifier: Modifier = Modifier, enabled: Boolean = true, onPick: (Int) -> Unit) = Row(modifier.skin(Part.TRACK, 10.dp).padding(3.dp), Arrangement.spacedBy(3.dp)) {
    options.forEachIndexed { i, s ->
        Box(Modifier.weight(1f).then(if (i == selected) Modifier.skin(Part.MAIN, 8.dp, on = enabled) else Modifier.clip(RoundedCornerShape(8.dp))).clickable(enabled = enabled) { onPick(i) }.heightIn(min = 36.dp).padding(4.dp), Alignment.Center) {
            FitText(s, 13, if (i == selected) skin().main.ink else if (enabled) Ink else Dim, i == selected, 1)
        }
    }
}

@Composable
fun Sheet(title: String, onClose: (() -> Unit)?, width: Dp = 520.dp, tools: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val none = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(.6f)).clickable(none, null) { onClose?.invoke() }, Alignment.Center) {
        Column(Modifier.padding(12.dp).widthIn(max = width).fillMaxWidth().skin(Part.PANEL, 16.dp).clickable(none, null) {}.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                T(title, 20, Ink, true, Modifier.weight(1f), family = Title); tools()
                if (onClose != null) Btn("Cerrar", compact = true, onClick = onClose)
            }
            Spacer(Modifier.height(10.dp)); content()
        }
    }
}

@Composable fun Dot(c: Color, size: Dp = 12.dp) = Box(Modifier.size(size).clip(CircleShape).background(c).border(1.dp, Color.White.copy(.5f), CircleShape))
