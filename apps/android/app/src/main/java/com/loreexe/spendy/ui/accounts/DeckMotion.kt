package com.loreexe.spendy.ui.accounts

import kotlin.math.sin

/**
 * Posizione di una carta nel mazzo, in unità della larghezza di riferimento
 * (300 dp come nell'anteprima `.preview/mazzo-vivo.html`).
 *
 * [x] e [y] sono traslazioni, [scale] è la scala, [rotationX]/[rotationZ] sono
 * in gradi e [z] è la profondità. La carta attiva segue [DeckMotion.poseAt];
 * le carte sotto usano [DeckMotion.underPose] con il proprio rango.
 */
internal data class DeckPose(
    val x: Float,
    val y: Float,
    val scale: Float,
    val rotationX: Float,
    val rotationZ: Float,
    val z: Float,
)

private data class DeckKey(
    val fraction: Float,
    val x: Float,
    val y: Float,
    val scale: Float,
    val rotationZ: Float,
    val rotationX: Float,
    val z: Float,
)

/**
 * Traiettoria della carta presa e messa sotto, senza attraversare le altre.
 *
 * A frazione 0 la carta è in cima; sale, si sposta di lato, scende e a 1 è
 * sotto il mazzo. I valori sono quelli approvati nella preview (DC-128).
 */
internal object DeckMotion {
    const val ReferenceWidth = 300f
    const val UnderThreshold = 0.78f

    private val keys = listOf(
        DeckKey(0f, 0f, 0f, 1f, -0.8f, 0f, 0f),
        DeckKey(0.22f, 6f, -24f, 1.025f, -4f, -5f, 28f),
        DeckKey(0.45f, 72f, -34f, 0.9f, 7f, -7f, 56f),
        DeckKey(0.65f, 78f, 72f, 0.82f, 10f, -2f, 46f),
        DeckKey(0.8f, 28f, 126f, 0.78f, 4f, 0f, 0f),
        DeckKey(1f, 0f, 78f, 0.895f, 0.85f, 12f, -66f),
    )

    fun poseAt(fraction: Float): DeckPose {
        val clamped = fraction.coerceIn(0f, 1f)
        var start = keys.first()
        var end = keys.last()
        for (index in 0 until keys.lastIndex) {
            if (clamped >= keys[index].fraction && clamped <= keys[index + 1].fraction) {
                start = keys[index]
                end = keys[index + 1]
                break
            }
        }
        val span = (end.fraction - start.fraction).takeIf { it > 0f } ?: 1f
        val t = smoothStep(((clamped - start.fraction) / span).coerceIn(0f, 1f))
        return DeckPose(
            x = lerp(start.x, end.x, t),
            y = lerp(start.y, end.y, t),
            scale = lerp(start.scale, end.scale, t),
            rotationZ = lerp(start.rotationZ, end.rotationZ, t),
            rotationX = lerp(start.rotationX, end.rotationX, t),
            z = lerp(start.z, end.z, t),
        )
    }

    /** Posizione delle carte sotto: rango 0 è la prima sotto la carta attiva. */
    fun underPose(rank: Float): DeckPose {
        val safeRank = rank.coerceAtLeast(0f)
        return DeckPose(
            x = sin(safeRank * 1.25f) * 7f,
            y = safeRank * 26f,
            scale = 1f - safeRank * 0.035f,
            rotationX = safeRank * 4f,
            rotationZ = safeRank * 0.55f - 0.8f,
            z = -safeRank * 22f,
        )
    }

    /**
     * Progresso del gesto: in avanti il dito sale (accumulato negativo), indietro
     * scende (accumulato positivo). Il secondo caso parte da 1 e deve scendere,
     * altrimenti la carta precedente non può risalire.
     */
    fun dragProgress(
        accumulated: Float,
        deckHeightPx: Float,
        forward: Boolean,
    ): Float {
        if (deckHeightPx <= 0f) return 0f
        return if (forward) {
            (-accumulated / deckHeightPx).coerceIn(0f, 1f)
        } else {
            (1f - accumulated / deckHeightPx).coerceIn(0f, 1f)
        }
    }

    /** Rango delle carte sotto dopo l'avanzamento della carta presa. */
    fun easedProgress(progress: Float): Float =
        smoothStep((progress.coerceIn(0f, 1f) / 0.85f).coerceIn(0f, 1f))

    /**
     * Conto mostrato nel dettaglio: quando la carta presa è quasi sotto, la
     * successiva ha preso la scena. Il mazzo è circolare: dopo l'ultima carta
     * la successiva è la prima e prima della prima c'è l'ultima.
     */
    fun activeIndex(baseIndex: Int, progress: Float, count: Int): Int {
        if (count <= 0) return 0
        if (count == 1) return 0
        val step = if (progress >= UnderThreshold) 1 else 0
        return ((baseIndex + step) % count + count) % count
    }

    /** Indice della carta successiva nel mazzo circolare. */
    fun nextIndex(baseIndex: Int, count: Int): Int =
        if (count <= 0) 0 else ((baseIndex + 1) % count + count) % count

    /** Indice della carta precedente nel mazzo circolare. */
    fun previousIndex(baseIndex: Int, count: Int): Int =
        if (count <= 0) 0 else ((baseIndex - 1) % count + count) % count

    private fun smoothStep(t: Float): Float = t * t * (3f - 2f * t)

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}

/** Rango della carta [index] rispetto alla base del mazzo (0 = in cima). */
internal fun deckRank(index: Int, baseIndex: Int, count: Int): Int {
    if (count <= 0) return 0
    val distance = (index - baseIndex) % count
    return if (distance < 0) distance + count else distance
}

/** Converte una misura di riferimento della preview in dp per la larghezza reale. */
internal fun DeckPose.scaledBy(widthDp: Float): DeckPose {
    val factor = widthDp / DeckMotion.ReferenceWidth
    return copy(
        x = x * factor,
        y = y * factor,
        z = z * factor,
    )
}
