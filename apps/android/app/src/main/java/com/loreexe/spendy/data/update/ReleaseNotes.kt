package com.loreexe.spendy.data.update

/** Blocco minimale di Markdown reso dall'avviso di aggiornamento. */
sealed interface ReleaseNoteBlock {
    data class Heading(val level: Int, val text: String) : ReleaseNoteBlock
    data class Bullet(val text: String) : ReleaseNoteBlock
    data class Numbered(val number: Int, val text: String) : ReleaseNoteBlock
    data class Paragraph(val text: String) : ReleaseNoteBlock
    data class Code(val text: String) : ReleaseNoteBlock
}

/**
 * Estrae la prima parte delle note di rilascio e le suddivide nei blocchi
 * Markdown supportati dall'avviso (titoli, elenchi puntati e numerati,
 * paragrafi, codice). Le righe di continuazione vengono unite come farebbe
 * il rendering Markdown.
 */
object ReleaseNotes {
    const val PREVIEW_LIMIT = 600

    fun preview(markdown: String, limit: Int = PREVIEW_LIMIT): String {
        val text = markdown.trim()
        if (text.length <= limit) return text
        val hardCut = text.take(limit)
        val lineCut = hardCut.lastIndexOf('\n').takeIf { it >= limit / 2 }
        val spaceCut = hardCut.lastIndexOf(' ').takeIf { it >= limit / 2 }
        val cut = lineCut ?: spaceCut ?: limit
        return text.take(cut).trimEnd().trimEnd(',', ';', ':') + "…"
    }

    private val heading = Regex("""^(#{1,3})\s+(.+)$""")
    private val numbered = Regex("""^(\d+)\.\s+(.+)$""")

    fun blocks(markdown: String): List<ReleaseNoteBlock> {
        val result = mutableListOf<ReleaseNoteBlock>()
        var code: StringBuilder? = null
        var pendingKind = 0 // 1 = paragrafo, 2 = punto elenco, 3 = elenco numerato
        var pendingNumber: Int? = null
        val pendingText = StringBuilder()

        fun flush() {
            val text = pendingText.toString().trim()
            if (text.isNotEmpty()) {
                result += when (pendingKind) {
                    2 -> ReleaseNoteBlock.Bullet(text)
                    3 -> ReleaseNoteBlock.Numbered(pendingNumber ?: 1, text)
                    else -> ReleaseNoteBlock.Paragraph(text)
                }
            }
            pendingText.setLength(0)
            pendingKind = 0
            pendingNumber = null
        }

        for (raw in markdown.lines()) {
            val line = raw.trimEnd()
            val trimmed = line.trim()

            if (trimmed.startsWith("```")) {
                flush()
                val current = code
                if (current == null) {
                    code = StringBuilder()
                } else {
                    if (current.isNotBlank()) {
                        result += ReleaseNoteBlock.Code(current.toString().trimEnd())
                    }
                    code = null
                }
                continue
            }
            if (code != null) {
                code?.appendLine(line)
                continue
            }
            if (trimmed.isEmpty()) {
                flush()
                continue
            }

            val title = heading.matchEntire(trimmed)
            if (title != null) {
                flush()
                result += ReleaseNoteBlock.Heading(
                    level = title.groupValues[1].length,
                    text = title.groupValues[2].trim(),
                )
                continue
            }

            val isBullet = trimmed.startsWith("- ") ||
                trimmed.startsWith("* ") ||
                trimmed.startsWith("• ")
            if (isBullet) {
                flush()
                pendingKind = 2
                pendingText.append(trimmed.drop(2).trim())
                continue
            }

            val numberedLine = numbered.matchEntire(trimmed)
            if (numberedLine != null) {
                flush()
                pendingKind = 3
                pendingNumber = numberedLine.groupValues[1].toIntOrNull() ?: 1
                pendingText.append(numberedLine.groupValues[2].trim())
                continue
            }

            if (pendingKind == 0) pendingKind = 1
            if (pendingText.isNotEmpty()) pendingText.append(' ')
            pendingText.append(trimmed)
        }

        flush()
        code?.let {
            if (it.isNotBlank()) {
                result += ReleaseNoteBlock.Code(it.toString().trimEnd())
            }
        }
        return result
    }
}
