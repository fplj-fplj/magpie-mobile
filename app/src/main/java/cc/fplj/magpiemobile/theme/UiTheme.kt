package cc.fplj.magpiemobile.theme

import android.content.Context
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.fonts.Font as NativeFont
import android.graphics.fonts.FontFamily as NativeFontFamily
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.fplj.magpiemobile.R

/**
 * Anthropic 风格设计令牌（anthropic-style-frontend-cn 技能 · Compose 适配）。
 *
 * 设计语言：技术性 × 人文温度 —— 暖米色基底、陶土橙强调色和清晰的操作层级。
 * 管理标题与控件使用 Poppins；聊天正文和长文本使用 Lora，中文后备到霞鹜文楷。
 * 字体：Lora 标题与正文、Poppins 操作文字、霞鹜文楷中文字形，全部离线提供。
 * 许可文本随包分发在 assets/licenses/。全应用零硬编码颜色，统一经 MaterialTheme 取用。
 */

// —— 字体族 ——
internal val Reader = FontFamily.Default
internal val BrandFont = FontFamily(
    Font(R.font.poppins, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_semibold, FontWeight.SemiBold),
    Font(R.font.poppins_bold, FontWeight.Bold),
)

// —— 亮色令牌 ——
private val LightColors = lightColorScheme(
    primary = Color(0xFF9C432D),              // 深陶土色：在暖纸表面上保持至少 4.5:1
    onPrimary = Color(0xFFFFF8F2),             // 深陶土底上的浅暖白字
    primaryContainer = Color(0xFFEBD3C5),
    onPrimaryContainer = Color(0xFF3E2418),
    secondary = Color(0xFF7A6F5D),            // 暖灰褐：次级动作
    onSecondary = Color(0xFFFCFAF5),
    secondaryContainer = Color(0xFFE7E0D2),
    onSecondaryContainer = Color(0xFF2A261E),
    tertiary = Color(0xFF5C7265),             // 鼠尾草绿：图表/次强调
    onTertiary = Color(0xFFF5F3EC),
    error = Color(0xFFA83A30),                // 深砖红：正文与边框均满足对比度要求
    onError = Color(0xFFFFF8F2),
    errorContainer = Color(0xFFF1D4CF),
    onErrorContainer = Color(0xFF3B1210),
    background = Color(0xFFECE9E0),           // 页面基底：暖米色，不用纯白
    onBackground = Color(0xFF141413),
    surface = Color(0xFFECE9E0),
    onSurface = Color(0xFF141413),
    surfaceVariant = Color(0xFFE1DDD1),
    onSurfaceVariant = Color(0xFF6B6860),
    surfaceContainerLowest = Color(0xFFF7F5EE),
    surfaceContainerLow = Color(0xFFF5F3EC),  // 卡片/面板抬升色
    surfaceContainer = Color(0xFFF0EDE3),
    surfaceContainerHigh = Color(0xFFECE8DD),
    surfaceContainerHighest = Color(0xFFE6E2D6),
    inverseSurface = Color(0xFF141413),       // 深色反相区块
    inverseOnSurface = Color(0xFFECE9E0),
    inversePrimary = Color(0xFFE08A69),
    outline = Color(0xFFBFB9AC),
    outlineVariant = Color(0xFFD8D4C8),
    scrim = Color(0xFF141413),
)

// —— 暗色令牌 ——
private val DarkColors = darkColorScheme(
    primary = Color(0xFFE08A69),
    onPrimary = Color(0xFF3B1F12),
    primaryContainer = Color(0xFF6E3B26),
    onPrimaryContainer = Color(0xFFF2D9CC),
    secondary = Color(0xFFB5AE9D),
    onSecondary = Color(0xFF2A261E),
    secondaryContainer = Color(0xFF3E3A31),
    onSecondaryContainer = Color(0xFFE7E0D2),
    tertiary = Color(0xFFA4BCAE),
    onTertiary = Color(0xFF1C2822),
    error = Color(0xFFE0645A),
    onError = Color(0xFF2A1210),
    errorContainer = Color(0xFF5E2420),
    onErrorContainer = Color(0xFFF1D4CF),
    background = Color(0xFF141413),
    onBackground = Color(0xFFECE9E0),
    surface = Color(0xFF141413),
    onSurface = Color(0xFFECE9E0),
    surfaceVariant = Color(0xFF2A2825),
    onSurfaceVariant = Color(0xFFA9A398),
    surfaceContainerLowest = Color(0xFF191816),
    surfaceContainerLow = Color(0xFF1E1C1A),
    surfaceContainer = Color(0xFF23211E),
    surfaceContainerHigh = Color(0xFF292722),
    surfaceContainerHighest = Color(0xFF302D27),
    inverseSurface = Color(0xFFECE9E0),
    inverseOnSurface = Color(0xFF141413),
    inversePrimary = Color(0xFFD97757),
    outline = Color(0xFF57534A),
    outlineVariant = Color(0xFF3A3731),
    scrim = Color(0xFF0A0A09),
)

// —— 排版 ——
internal fun readerTypography(
    readingFamily: FontFamily = Reader,
    controlFamily: FontFamily = Reader,
) = Typography(
    displayLarge = readerStyle(controlFamily, 46, 64),
    displayMedium = readerStyle(controlFamily, 38, 54),
    displaySmall = readerStyle(controlFamily, 32, 46),
    headlineLarge = readerStyle(controlFamily, 30, 42),
    headlineMedium = readerStyle(controlFamily, 26, 38),
    headlineSmall = readerStyle(controlFamily, 22, 32),
    titleLarge = readerStyle(controlFamily, 20, 30),
    titleMedium = readerStyle(controlFamily, 17, 28),
    titleSmall = readerStyle(controlFamily, 15, 24),
    bodyLarge = readerStyle(readingFamily, 17, 30),
    bodyMedium = readerStyle(readingFamily, 16, 28),
    bodySmall = readerStyle(readingFamily, 15, 26),
    labelLarge = readerStyle(controlFamily, 15, 24, FontWeight.Medium),
    labelMedium = readerStyle(controlFamily, 13, 20, FontWeight.Medium),
    labelSmall = readerStyle(controlFamily, 12, 20),
)

private fun readerStyle(
    family: FontFamily,
    size: Int,
    height: Int,
    weight: FontWeight = FontWeight.Normal,
) = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSynthesis = FontSynthesis.None,
    fontSize = size.sp,
    lineHeight = height.sp,
    letterSpacing = 0.sp,
)

private fun offlineTypography(context: Context): Typography = runCatching {
    val chineseFontFile = File(context.cacheDir, "lxgw-wenkai-lite.ttf")
    if (!chineseFontFile.isFile || chineseFontFile.length() != LXGW_WENKAI_LITE_SIZE) {
        val temporaryFontFile = File(context.cacheDir, "lxgw-wenkai-lite.ttf.tmp")
        context.assets.open("fonts/lxgw_wenkai_lite.ttf").use { input ->
            FileOutputStream(temporaryFontFile).use { output -> input.copyTo(output, 64 * 1024) }
        }
        check(temporaryFontFile.length() == LXGW_WENKAI_LITE_SIZE)
        check(temporaryFontFile.renameTo(chineseFontFile))
    }
    val chineseFamily = ParcelFileDescriptor.open(
        chineseFontFile,
        ParcelFileDescriptor.MODE_READ_ONLY,
    ).use { descriptor ->
        NativeFontFamily.Builder(
            NativeFont.Builder(descriptor).build(),
        ).build()
    }
    val resources = context.resources
    val readingTypeface = offlineTypeface(
        resources,
        chineseFamily,
        R.font.lora,
        R.font.lora_italic,
    )
    val controlTypeface = offlineTypeface(
        resources,
        chineseFamily,
        R.font.poppins,
        R.font.poppins_medium,
        R.font.poppins_semibold,
        R.font.poppins_bold,
        R.font.poppins_italic,
    )
    readerTypography(
        readingFamily = offlineFontFamily(readingTypeface),
        controlFamily = offlineFontFamily(controlTypeface),
    )
}.getOrElse { readerTypography() }

private fun offlineTypeface(
    resources: Resources,
    chineseFamily: NativeFontFamily,
    vararg resourceIds: Int,
): Typeface {
    val familyBuilder = NativeFontFamily.Builder(
        NativeFont.Builder(resources, resourceIds.first()).build(),
    )
    resourceIds.drop(1).forEach { resourceId ->
        familyBuilder.addFont(NativeFont.Builder(resources, resourceId).build())
    }
    return Typeface.CustomFallbackBuilder(familyBuilder.build())
        .addCustomFallback(chineseFamily)
        .setSystemFallback("sans-serif")
        .build()
}

private fun offlineFontFamily(typeface: Typeface): FontFamily = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).flatMap { weight ->
        listOf(FontStyle.Normal, FontStyle.Italic).map { style ->
            OfflineFont(typeface, weight, style)
        }
    },
)

private class OfflineFont(
    val typeface: Typeface,
    override val weight: FontWeight,
    override val style: FontStyle,
) : AndroidFont(
    loadingStrategy = FontLoadingStrategy.Blocking,
    typefaceLoader = OfflineTypefaceLoader,
    variationSettings = FontVariation.Settings(),
)

private object OfflineTypefaceLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface {
        val offlineFont = font as OfflineFont
        return Typeface.create(
            offlineFont.typeface,
            font.weight.weight,
            font.style == FontStyle.Italic,
        )
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface =
        loadBlocking(context, font)
}

private const val LXGW_WENKAI_LITE_SIZE = 13_949_472L

// —— 圆角：克制的中等圆角，管理界面保持信息密度 ——
private val AnthropicShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** 应用统一主题入口：Anthropic 风格令牌 + 明暗双模式。 */
@Composable
fun MagpieTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val typography = remember(context) { offlineTypography(context) }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = typography,
        shapes = AnthropicShapes,
        content = content,
    )
}
