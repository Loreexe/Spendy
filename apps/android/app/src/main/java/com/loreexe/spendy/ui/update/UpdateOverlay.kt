package com.loreexe.spendy.ui.update

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.loreexe.spendy.R
import com.loreexe.spendy.data.update.AppRelease
import com.loreexe.spendy.data.update.ReleaseNoteBlock
import com.loreexe.spendy.data.update.ReleaseNotes

/**
 * Avviso di aggiornamento in sovraimpressione: una card modale sopra l'app,
 * non una schermata intera. Titolo = nuova versione, sotto la prima parte
 * delle note in Markdown, poi «Ignora» e «Scarica».
 */
@Composable
fun UpdateOverlay(
    release: AppRelease,
    onDownload: () -> Unit,
    onIgnore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = stringResource(R.string.update_eyebrow)
    Dialog(
        // Indietro/tocco fuori chiude solo per questa sessione (AND-SYS-12);
        // «Ignora» resta l'azione esplicita che salva la versione.
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Card(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .semantics { paneTitle = title },
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                ),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = release.version,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                    ReleaseNotesPreview(
                        markdown = release.notes,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onIgnore) {
                            Text(stringResource(R.string.update_ignore))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onDownload,
                            enabled = release.url.isNotBlank(),
                        ) {
                            Text(stringResource(R.string.update_download))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseNotesPreview(markdown: String, modifier: Modifier = Modifier) {
    val preview = remember(markdown) { ReleaseNotes.preview(markdown) }
    val blocks = remember(preview) { ReleaseNotes.blocks(preview) }
    if (blocks.isEmpty()) {
        Text(
            text = stringResource(R.string.update_no_notes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        return
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is ReleaseNoteBlock.Heading -> Text(
                    text = inlineMarkdown(block.text),
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.titleMedium
                        2 -> MaterialTheme.typography.titleSmall
                        else -> MaterialTheme.typography.bodyMedium
                    },
                    fontWeight = FontWeight.SemiBold,
                )

                is ReleaseNoteBlock.Bullet -> Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = inlineMarkdown(block.text),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                }

                is ReleaseNoteBlock.Numbered -> Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${block.number}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = inlineMarkdown(block.text),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                }

                is ReleaseNoteBlock.Code -> Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = block.text,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                is ReleaseNoteBlock.Paragraph -> Text(
                    text = inlineMarkdown(block.text),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private val inlineToken = Regex(
    """(\*\*[^*]+\*\*|\*[^*]+\*|`[^`]+`|\[[^\]]+\]\([^)]+\))""",
)
private val linkToken = Regex("""\[([^\]]+)\]\(([^)]+)\)""")

@Composable
private fun inlineMarkdown(text: String): AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    return remember(text, linkColor) { buildInlineMarkdown(text, linkColor) }
}

private fun buildInlineMarkdown(text: String, linkColor: Color): AnnotatedString =
    buildAnnotatedString {
        var last = 0
        for (match in inlineToken.findAll(text)) {
            append(text.substring(last, match.range.first))
            val token = match.value
            when {
                token.startsWith("**") -> withStyle(
                    SpanStyle(fontWeight = FontWeight.Bold),
                ) {
                    append(token.substring(2, token.length - 2))
                }

                token.startsWith("`") -> withStyle(
                    SpanStyle(fontFamily = FontFamily.Monospace),
                ) {
                    append(token.substring(1, token.length - 1))
                }

                token.startsWith("[") -> {
                    val label = linkToken.matchEntire(token)
                        ?.groupValues
                        ?.getOrNull(1)
                        ?: token
                    withStyle(
                        SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ) {
                        append(label)
                    }
                }

                token.startsWith("*") -> withStyle(
                    SpanStyle(fontStyle = FontStyle.Italic),
                ) {
                    append(token.substring(1, token.length - 1))
                }

                else -> append(token)
            }
            last = match.range.last + 1
        }
        append(text.substring(last))
    }
