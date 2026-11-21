package com.yourapp.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.yourapp.audiobook.R

/**
 * Точные значения экрана настроек Anixart 11 Beta 3: цвета, размеры и
 * геометрия сегментированных карточек. Значения взяты из preference.xml,
 * preference_regular.xml, fragment_preference.xml и dimens.xml/reference.
 */
data class AnixartSettingsColors(
    val screen: Color,
    val card: Color,
    val title: Color,
    val summary: Color,
    val iconTint: Color,
    val iconBackground: Color,
    val iconGlyph: Color,
)

@Composable
fun AnixartSettingsColors(dark: Boolean): AnixartSettingsColors = if (dark) {
    AnixartSettingsColors(
        screen = Color(0xFF121212),
        card = Color(0xFF252525),
        title = Color(0xFFE0E0E0),
        summary = Color(0xFF757575),
        iconTint = Color(0xFF757575),
        iconBackground = Color(0xFF4A4458),
        iconGlyph = Color(0xFFE8DEF8),
    )
} else {
    AnixartSettingsColors(
        screen = Color(0xFFF2F2F2),
        card = Color(0xFFFFFFFF),
        title = Color(0xFF212121),
        summary = Color(0xFF9E9E9E),
        iconTint = Color(0xFF757575),
        iconBackground = Color(0xFFD2D8E8),
        iconGlyph = Color(0xFF000000),
    )
}

private val AnixartTitleFont = FontFamily(Font(R.font.proxima_nova_bold))

/** Верхняя панель: 64.dp, кнопка 56.dp, заголовок 20.sp. */
@Composable
fun AnixartSettingsHeader(
    title: String,
    colors: AnixartSettingsColors,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(colors.screen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack)
                .tvFocus(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_anix_back),
                contentDescription = "Назад",
                tint = colors.title,
            )
        }
        Text(
            text = title,
            color = colors.title,
            fontSize = 20.sp,
            fontFamily = AnixartTitleFont,
            maxLines = 1,
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp),
        )
    }
}

/** Верхняя панель вкладки без кнопки «Назад»: 64.dp, заголовок 20.sp. */
@Composable
fun AnixartTabHeader(
    title: String,
    colors: AnixartSettingsColors,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(colors.screen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = colors.title,
            fontSize = 20.sp,
            fontFamily = AnixartTitleFont,
            maxLines = 1,
            modifier = Modifier.padding(start = 24.dp),
        )
    }
}

/** Заголовок группы настроек: 14.sp, отступы 24/16/8.dp. */
@Composable
fun AnixartCategoryLabel(
    title: String,
    colors: AnixartSettingsColors,
) {
    Text(
        text = title,
        color = colors.title,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
    )
}

/** Группа сегментов: внешние поля 16.dp, зазор между строками 2.dp. */
@Composable
fun AnixartPreferenceGroup(
    count: Int,
    content: @Composable (index: Int) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        repeat(count) { index ->
            if (index > 0) Spacer(Modifier.height(2.dp))
            content(index)
        }
    }
}

fun anixartPreferenceSegmentShape(index: Int, count: Int): Shape {
    val outer = 20.dp
    val inner = 4.dp
    return when {
        count == 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(
            topStart = outer,
            topEnd = outer,
            bottomStart = inner,
            bottomEnd = inner,
        )
        index == count - 1 -> RoundedCornerShape(
            topStart = inner,
            topEnd = inner,
            bottomStart = outer,
            bottomEnd = outer,
        )
        else -> RoundedCornerShape(inner)
    }
}

/**
 * Иконка настройки в стиле Anixart: круглый контейнер 40.dp и символ 24.dp,
 * окрашенный в цвет символа иконки Anixart для текущей темы.
 */
@Composable
fun AnixartPreferenceIcon(
    imageVector: ImageVector,
    colors: AnixartSettingsColors,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(colors.iconBackground, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            tint = colors.iconGlyph,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Строка настройки с иконкой-контейнером 40.dp и текстом 16/14.sp. */
@Composable
fun AnixartPreferenceRow(
    icon: @Composable () -> Unit,
    title: String,
    summary: String?,
    index: Int,
    count: Int,
    colors: AnixartSettingsColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .background(colors.card, anixartPreferenceSegmentShape(index, count))
            .clickable(enabled = enabled, onClick = onClick)
            .tvFocus()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.title,
                fontSize = 16.sp,
                maxLines = 2,
                style = androidx.compose.ui.text.TextStyle(
                    lineHeight = 22.sp,
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.None,
                    ),
                ),
            )
            if (summary != null) {
                Text(
                    text = summary,
                    color = colors.summary,
                    fontSize = 14.sp,
                    letterSpacing = 0.02.em,
                    maxLines = 10,
                    style = androidx.compose.ui.text.TextStyle(
                        lineHeight = 20.sp,
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.None,
                        ),
                    ),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(16.dp))
            if (trailing != null) trailing() else AnixartChevron(colors)
        }
    }
}

@Composable
fun AnixartChevron(colors: AnixartSettingsColors) {
    Icon(
        painter = painterResource(R.drawable.ic_anix_chevron),
        contentDescription = null,
        tint = colors.iconTint,
        modifier = Modifier.size(18.dp),
    )
}

/**
 * Свитч в палитре иконок настроек: трек — цвет подложки иконки,
 * ползунок — цвет символа иконки.
 */
@Composable
fun AnixartSwitch(
    checked: Boolean,
    colors: AnixartSettingsColors,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.iconGlyph,
            checkedTrackColor = colors.iconBackground,
            checkedBorderColor = colors.iconBackground,
            checkedIconColor = colors.iconGlyph,
            uncheckedThumbColor = colors.iconGlyph,
            uncheckedTrackColor = colors.iconBackground,
            uncheckedBorderColor = colors.iconBackground,
            uncheckedIconColor = colors.iconGlyph,
            disabledCheckedThumbColor = colors.iconGlyph,
            disabledCheckedTrackColor = colors.iconBackground,
            disabledCheckedBorderColor = colors.iconBackground,
            disabledCheckedIconColor = colors.iconGlyph,
            disabledUncheckedThumbColor = colors.iconGlyph,
            disabledUncheckedTrackColor = colors.iconBackground,
            disabledUncheckedBorderColor = colors.iconBackground,
            disabledUncheckedIconColor = colors.iconGlyph,
        ),
    )
}

/** Чекбокс в той же палитре: заливка — подложка иконки, галочка — символ. */
@Composable
fun AnixartCheckbox(
    checked: Boolean,
    colors: AnixartSettingsColors,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
) {
    Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = CheckboxDefaults.colors(
            checkedColor = colors.iconBackground,
            uncheckedColor = colors.iconGlyph,
            checkmarkColor = colors.iconGlyph,
            disabledCheckedColor = colors.iconBackground,
            disabledUncheckedColor = colors.iconGlyph,
        ),
    )
}
