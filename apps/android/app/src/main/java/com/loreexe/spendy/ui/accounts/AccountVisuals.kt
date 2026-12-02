package com.loreexe.spendy.ui.accounts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loreexe.spendy.R
import com.loreexe.spendy.ui.theme.Inter
import com.loreexe.spendy.data.model.AccountData
import com.loreexe.spendy.ui.theme.SpendyAuraBlue
import com.loreexe.spendy.ui.theme.SpendyAuraClay
import com.loreexe.spendy.ui.theme.SpendyAuraGreen
import com.loreexe.spendy.ui.theme.SpendyAuraPlum
import com.loreexe.spendy.ui.theme.SpendyChip1
import com.loreexe.spendy.ui.theme.SpendyChip2
import com.loreexe.spendy.ui.theme.SpendyChip3
import com.loreexe.spendy.ui.theme.SpendyMatBlue1
import com.loreexe.spendy.ui.theme.SpendyMatBlue2
import com.loreexe.spendy.ui.theme.SpendyMatBlue3
import com.loreexe.spendy.ui.theme.SpendyMatGreen1
import com.loreexe.spendy.ui.theme.SpendyMatGreen2
import com.loreexe.spendy.ui.theme.SpendyMatGreen3
import com.loreexe.spendy.ui.theme.SpendyMatPlum1
import com.loreexe.spendy.ui.theme.SpendyMatPlum2
import com.loreexe.spendy.ui.theme.SpendyMatPlum3
import com.loreexe.spendy.ui.theme.SpendyObjectInk
import com.loreexe.spendy.ui.theme.SpendyObjectInkWarm
import com.loreexe.spendy.ui.theme.SpendyWalletCognac1
import com.loreexe.spendy.ui.theme.SpendyWalletCognac2
import com.loreexe.spendy.ui.theme.SpendyWalletCognac3
import com.loreexe.spendy.ui.theme.SpendyWalletForest1
import com.loreexe.spendy.ui.theme.SpendyWalletForest2
import com.loreexe.spendy.ui.theme.SpendyWalletForest3
import java.util.Locale

/** Materiale decorativo di una carta (verde, blu o prugna). */
internal enum class CardMaterial {
    GREEN,
    BLUE,
    PLUM,
}

/** Aspetto stabile del conto nel mazzo: portafoglio oppure carta. */
internal sealed interface AccountVisual {
    val aura: Color

    data class Wallet(val forest: Boolean) : AccountVisual {
        override val aura: Color
            get() = if (forest) SpendyAuraGreen else SpendyAuraClay
    }

    data class Card(val material: CardMaterial) : AccountVisual {
        override val aura: Color
            get() = when (material) {
                CardMaterial.GREEN -> SpendyAuraGreen
                CardMaterial.BLUE -> SpendyAuraBlue
                CardMaterial.PLUM -> SpendyAuraPlum
            }
    }
}


private val CARD_MATERIALS = listOf(
    CardMaterial.GREEN,
    CardMaterial.BLUE,
    CardMaterial.PLUM,
)

/**
 * I contanti sono portafogli, gli altri conti carte (DC-128). Il colore scelto
 * dal conto è condiviso con il web; per gli archivi vecchi senza colore resta
 * il fallback per ordine (verde, blu, prugna).
 */
internal fun accountVisuals(accounts: List<AccountData>): List<AccountVisual> {
    var cardIndex = 0
    return accounts.map { account ->
        if (account.type == "cash") {
            AccountVisual.Wallet(forest = account.color == "forest")
        } else {
            val material = when (account.color) {
                "green" -> CardMaterial.GREEN
                "blue" -> CardMaterial.BLUE
                "plum" -> CardMaterial.PLUM
                else -> CARD_MATERIALS[cardIndex % CARD_MATERIALS.size]
            }
            cardIndex += 1
            AccountVisual.Card(material)
        }
    }
}

/** Colore selezionabile in creazione/modifica (DC-128). */
internal data class AccountColorChoice(val value: String, val labelRes: Int)

private val CARD_COLOR_CHOICES = listOf(
    AccountColorChoice("green", R.string.account_color_green),
    AccountColorChoice("blue", R.string.account_color_blue),
    AccountColorChoice("plum", R.string.account_color_plum),
)
private val CASH_COLOR_CHOICES = listOf(
    AccountColorChoice("clay", R.string.account_color_clay),
    AccountColorChoice("forest", R.string.account_color_forest),
)

internal fun accountColorChoices(type: String): List<AccountColorChoice> =
    if (type == "cash") CASH_COLOR_CHOICES else CARD_COLOR_CHOICES

internal fun defaultAccountColor(type: String): String =
    if (type == "cash") "clay" else "green"

internal fun accountColorPreview(value: String): Color = when (value) {
    "clay" -> SpendyAuraClay
    "forest" -> SpendyAuraGreen
    "blue" -> SpendyAuraBlue
    "plum" -> SpendyAuraPlum
    else -> SpendyAuraGreen
}

/** Etichetta del tipo di conto, allineata ai tipi del backend. */
internal fun accountTypeLabelRes(type: String): Int = when (type) {
    "cash" -> R.string.account_type_cash
    "checking", "bank" -> R.string.account_type_checking
    "card" -> R.string.account_type_card
    else -> R.string.account_type_other
}

/** Altezza dell'oggetto, banconote comprese per il portafoglio. */
internal fun accountObjectHeight(width: Dp, visual: AccountVisual): Dp = when (visual) {
    is AccountVisual.Wallet -> width / 1.78f
    is AccountVisual.Card -> width / 1.586f
}

/**
 * Carta o portafoglio disegnati interamente in Compose Canvas: pelle, carte,
 * chip, cuciture, banconote e watermark Spendy. I testi sono disegnati con il
 * `TextMeasurer` per restare dentro le proporzioni dell'oggetto.
 */
@Composable
internal fun AccountObject(
    account: AccountData,
    visual: AccountVisual,
    modifier: Modifier = Modifier,
    dim: Float = 0f,
) {
    val label = stringResource(accountTypeLabelRes(account.type)).uppercase(Locale.ITALY)
    val textMeasurer = rememberTextMeasurer()
    val walletLabelStyle = TextStyle(
        fontFamily = Inter,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.4.sp,
        color = SpendyObjectInkWarm.copy(alpha = 0.90f),
    )
    val brandStyle = TextStyle(
        fontFamily = Inter,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.45.sp,
        color = SpendyObjectInk.copy(alpha = 0.55f),
    )
    val walletNameStyle = TextStyle(
        fontFamily = Inter,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
        color = SpendyObjectInkWarm.copy(alpha = 0.95f),
    )
    val cardNameStyle = TextStyle(
        fontFamily = Inter,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.15).sp,
        color = SpendyObjectInk.copy(alpha = 0.95f),
    )
    val logoDim = 1f - dim.coerceIn(0f, 0.4f)
    BoxWithConstraints(modifier.clearAndSetSemantics { }) {
        val logoUnit = maxWidth / DeckMotion.ReferenceWidth
        Canvas(Modifier.matchParentSize()) {
            val unit = size.width / DeckMotion.ReferenceWidth
            when (visual) {
                is AccountVisual.Wallet -> drawWallet(
                    visual = visual,
                    label = label,
                    name = account.name,
                    unit = unit,
                    textMeasurer = textMeasurer,
                    labelStyle = walletLabelStyle,
                    nameStyle = walletNameStyle,
                    dim = dim,
                )
                is AccountVisual.Card -> drawBankCard(
                    visual = visual,
                    type = account.type,
                    label = label,
                    name = account.name,
                    unit = unit,
                    textMeasurer = textMeasurer,
                    labelStyle = brandStyle.copy(color = SpendyObjectInk.copy(alpha = 0.90f)),
                    nameStyle = cardNameStyle,
                    brandStyle = brandStyle,
                    dim = dim,
                )
            }
        }
        when (visual) {
            is AccountVisual.Wallet -> {
                Image(
                    painter = painterResource(R.drawable.ic_spendy_symbol),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(SpendyObjectInkWarm),
                    alpha = 0.62f * logoDim,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = logoUnit * 14f, bottom = logoUnit * 12f)
                        .width(logoUnit * 19f)
                        .height(logoUnit * 29f),
                )
            }
            is AccountVisual.Card -> {
                Image(
                    painter = painterResource(R.drawable.ic_spendy_symbol),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(SpendyObjectInk),
                    alpha = 0.055f * logoDim,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = logoUnit * 20f, bottom = logoUnit * 46f)
                        .width(logoUnit * 64f)
                        .height(logoUnit * 97f),
                )
                Image(
                    painter = painterResource(R.drawable.ic_spendy_symbol),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(SpendyObjectInk),
                    alpha = 0.5f * logoDim,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = logoUnit * 16f, bottom = logoUnit * 18f)
                        .width(logoUnit * 17f)
                        .height(logoUnit * 26f),
                )
            }
        }
    }
}

private fun DrawScope.drawWallet(
    visual: AccountVisual.Wallet,
    label: String,
    name: String,
    unit: Float,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    nameStyle: TextStyle,
    dim: Float,
) {
    val width = size.width
    val walletTop = 0f
    val walletHeight = width / 1.78f
    val radius = 22f * unit
    val colors = if (visual.forest) {
        listOf(SpendyWalletForest1, SpendyWalletForest2, SpendyWalletForest3)
    } else {
        listOf(SpendyWalletCognac1, SpendyWalletCognac2, SpendyWalletCognac3)
    }
    val stitch = if (visual.forest) {
        SpendyChip1.copy(alpha = 0.2f)
    } else {
        SpendyChip1.copy(alpha = 0.23f)
    }

    drawObjectShadow(
        left = 0f,
        top = walletTop,
        width = width,
        height = walletHeight,
        radius = radius,
        unit = unit,
    )

    drawRoundRect(
        brush = Brush.linearGradient(
            colors = colors,
            start = Offset(width * 0.15f, 0f),
            end = Offset(width * 0.95f, walletTop + walletHeight),
        ),
        topLeft = Offset(0f, walletTop),
        size = Size(width, walletHeight),
        cornerRadius = CornerRadius(radius, radius),
    )
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = 0.12f), Color.Transparent),
            center = Offset(width * 0.18f, walletTop),
            radius = width * 0.9f,
        ),
        topLeft = Offset(0f, walletTop),
        size = Size(width, walletHeight),
        cornerRadius = CornerRadius(radius, radius),
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.09f),
        topLeft = Offset(1f, walletTop + 1f),
        size = Size(width - 2f, walletHeight - 2f),
        cornerRadius = CornerRadius(radius - unit, radius - unit),
        style = Stroke(width = unit),
    )
    drawRoundRect(
        color = stitch,
        topLeft = Offset(9f * unit, walletTop + 9f * unit),
        size = Size(width - 18f * unit, walletHeight - 18f * unit),
        cornerRadius = CornerRadius(15f * unit, 15f * unit),
        style = Stroke(
            width = unit,
            pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(4.5f * unit, 3.5f * unit),
            ),
        ),
    )

    val pocketLeft = 11f * unit
    val pocketTop = walletTop + 11f * unit
    val pocketWidth = width * 0.58f
    val pocketHeight = walletHeight - 22f * unit
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(Color.White.copy(alpha = 0.06f), Color.Black.copy(alpha = 0.1f)),
            start = Offset(pocketLeft, pocketTop),
            end = Offset(pocketLeft + pocketWidth, pocketTop + pocketHeight),
        ),
        topLeft = Offset(pocketLeft, pocketTop),
        size = Size(pocketWidth, pocketHeight),
        cornerRadius = CornerRadius(14f * unit, 14f * unit),
    )
    drawRoundRect(
        color = stitch,
        topLeft = Offset(pocketLeft, pocketTop),
        size = Size(pocketWidth, pocketHeight),
        cornerRadius = CornerRadius(14f * unit, 14f * unit),
        style = Stroke(width = unit),
    )
    drawLine(
        color = Color.Black.copy(alpha = 0.38f),
        start = Offset(width * 0.58f, walletTop + 10f * unit),
        end = Offset(width * 0.58f, walletTop + walletHeight - 10f * unit),
        strokeWidth = unit,
    )
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(colors[1], colors[2]),
            start = Offset(width * 0.66f, walletTop),
            end = Offset(width * 0.66f, walletTop + 47f * unit),
        ),
        topLeft = Offset(width * 0.66f, walletTop - 2f * unit),
        size = Size(60f * unit, 47f * unit),
        cornerRadius = CornerRadius(13f * unit, 13f * unit),
    )
    val snapCenter = Offset(width * 0.66f + 23f * unit, walletTop + 33f * unit)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(SpendyChip1, SpendyChip2, SpendyChip3),
            center = Offset(snapCenter.x - 2f * unit, snapCenter.y - 2f * unit),
            radius = 8f * unit,
        ),
        radius = 7f * unit,
        center = snapCenter,
    )

    drawText(
        textMeasurer = textMeasurer,
        text = label,
        topLeft = Offset(pocketLeft + 11f * unit, pocketTop + 10f * unit),
        style = labelStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        size = Size(pocketWidth - 22f * unit, 14f * unit),
    )
    drawText(
        textMeasurer = textMeasurer,
        text = name,
        topLeft = Offset(pocketLeft + 11f * unit, pocketTop + 23f * unit),
        style = nameStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        size = Size(pocketWidth - 22f * unit, 18f * unit),
    )
    drawLine(
        brush = Brush.horizontalGradient(
            colors = listOf(SpendyChip1.copy(alpha = 0.22f), Color.Transparent),
            startX = pocketLeft + 12f * unit,
            endX = pocketLeft + pocketWidth - 12f * unit,
        ),
        start = Offset(pocketLeft + 12f * unit, walletTop + walletHeight - 22f * unit),
        end = Offset(pocketLeft + pocketWidth - 12f * unit, walletTop + walletHeight - 22f * unit),
        strokeWidth = unit,
    )
    if (dim > 0f) {
        drawRoundRect(
            color = Color.Black.copy(alpha = dim.coerceIn(0f, 0.4f)),
            topLeft = Offset(0f, walletTop),
            size = Size(width, walletHeight),
            cornerRadius = CornerRadius(radius, radius),
        )
    }
}

private fun DrawScope.drawBankCard(
    visual: AccountVisual.Card,
    type: String,
    label: String,
    name: String,
    unit: Float,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    nameStyle: TextStyle,
    brandStyle: TextStyle,
    dim: Float,
) {
    val width = size.width
    val height = size.height
    val radius = 20f * unit
    val material = when (visual.material) {
        CardMaterial.GREEN -> Triple(SpendyMatGreen1, SpendyMatGreen2, SpendyMatGreen3)
        CardMaterial.BLUE -> Triple(SpendyMatBlue1, SpendyMatBlue2, SpendyMatBlue3)
        CardMaterial.PLUM -> Triple(SpendyMatPlum1, SpendyMatPlum2, SpendyMatPlum3)
    }
    val (m1, m2, m3) = material

    drawObjectShadow(
        left = 0f,
        top = 0f,
        width = width,
        height = height,
        radius = radius,
        unit = unit,
    )
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(m1, m2),
            start = Offset(width, 0f),
            end = Offset(0f, height),
        ),
        size = Size(width, height),
        cornerRadius = CornerRadius(radius, radius),
    )
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = 0.17f), Color.Transparent),
            center = Offset(width, 0f),
            radius = width * 0.82f,
        ),
        size = Size(width, height),
        cornerRadius = CornerRadius(radius, radius),
    )
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(m3.copy(alpha = 0.2f), Color.Transparent),
            center = Offset(width, 0f),
            radius = width * 0.58f,
        ),
        size = Size(width, height),
        cornerRadius = CornerRadius(radius, radius),
    )

    // Trama geometrica discreta: cerchi concentrici e righe diagonali.
    for (index in 0..8) {
        drawCircle(
            color = Color.White.copy(alpha = 0.035f),
            radius = (28f + index * 21f) * unit,
            center = Offset(width * 1.04f, -height * 0.08f),
            style = Stroke(width = unit),
        )
    }
    var diagonal = -height
    while (diagonal < width) {
        drawLine(
            color = Color.White.copy(alpha = 0.022f),
            start = Offset(diagonal, 0f),
            end = Offset(diagonal + height, height),
            strokeWidth = unit,
        )
        diagonal += 17f * unit
    }
    drawRoundRect(
        color = Color.White.copy(alpha = 0.12f),
        topLeft = Offset(0.5f, 0.5f),
        size = Size(width - 1f, height - 1f),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = unit),
    )

    if (type == "checking" || type == "bank") {
        drawRoundRect(
            color = m3.copy(alpha = 0.88f),
            topLeft = Offset(0f, 14f * unit),
            size = Size(2f * unit, height - 28f * unit),
            cornerRadius = CornerRadius(2f * unit, 2f * unit),
        )
    }

    drawText(
        textMeasurer = textMeasurer,
        text = label,
        topLeft = Offset(15f * unit, 14f * unit),
        style = labelStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        size = Size(width * 0.58f, 14f * unit),
    )
    drawText(
        textMeasurer = textMeasurer,
        text = name,
        topLeft = Offset(15f * unit, 30f * unit),
        style = nameStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        size = Size(width * 0.72f, 18f * unit),
    )
    val brand = textMeasurer.measure(
        text = "SPENDY",
        style = brandStyle,
        maxLines = 1,
    )
    drawText(
        textLayoutResult = brand,
        topLeft = Offset(width - 15f * unit - brand.size.width, 14f * unit),
    )

    // Chip dorato e contactless.
    val chipWidth = 29f * unit
    val chipHeight = 21f * unit
    val chipLeft = 15f * unit
    val chipTop = height - 35f * unit
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(SpendyChip1, SpendyChip2, SpendyChip3),
            start = Offset(chipLeft, chipTop),
            end = Offset(chipLeft + chipWidth, chipTop + chipHeight),
        ),
        topLeft = Offset(chipLeft, chipTop),
        size = Size(chipWidth, chipHeight),
        cornerRadius = CornerRadius(6f * unit, 6f * unit),
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.4f),
        topLeft = Offset(chipLeft, chipTop),
        size = Size(chipWidth, chipHeight),
        cornerRadius = CornerRadius(6f * unit, 6f * unit),
        style = Stroke(width = unit),
    )
    drawLine(
        color = SpendyChip3.copy(alpha = 0.55f),
        start = Offset(chipLeft + 8f * unit, chipTop),
        end = Offset(chipLeft + 8f * unit, chipTop + chipHeight),
        strokeWidth = unit,
    )
    drawLine(
        color = SpendyChip3.copy(alpha = 0.55f),
        start = Offset(chipLeft + chipWidth - 8f * unit, chipTop),
        end = Offset(chipLeft + chipWidth - 8f * unit, chipTop + chipHeight),
        strokeWidth = unit,
    )
    drawLine(
        color = SpendyChip3.copy(alpha = 0.55f),
        start = Offset(chipLeft, chipTop + 6f * unit),
        end = Offset(chipLeft + chipWidth, chipTop + 6f * unit),
        strokeWidth = unit,
    )
    drawLine(
        color = SpendyChip3.copy(alpha = 0.55f),
        start = Offset(chipLeft, chipTop + chipHeight - 6f * unit),
        end = Offset(chipLeft + chipWidth, chipTop + chipHeight - 6f * unit),
        strokeWidth = unit,
    )

    val contactlessCenter = Offset(chipLeft + chipWidth + 20f * unit, chipTop + chipHeight / 2f)
    for (index in 0..2) {
        val arcRadius = (5f + index * 4f) * unit
        drawArc(
            color = SpendyObjectInk.copy(alpha = 0.78f),
            startAngle = -52f,
            sweepAngle = 104f,
            useCenter = false,
            topLeft = Offset(contactlessCenter.x - arcRadius, contactlessCenter.y - arcRadius),
            size = Size(arcRadius * 2f, arcRadius * 2f),
            style = Stroke(width = 1.5f * unit, cap = StrokeCap.Round),
        )
    }

    if (dim > 0f) {
        drawRoundRect(
            color = Color.Black.copy(alpha = dim.coerceIn(0f, 0.4f)),
            size = Size(width, height),
            cornerRadius = CornerRadius(radius, radius),
        )
    }
}

private fun DrawScope.drawObjectShadow(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    radius: Float,
    unit: Float,
) {
    for (layer in 1..5) {
        val spread = layer * 2.4f * unit
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.045f),
            topLeft = Offset(left - spread, top + 5f * unit + spread * 0.35f),
            size = Size(width + spread * 2f, height + spread),
            cornerRadius = CornerRadius(radius + spread, radius + spread),
        )
    }
}


