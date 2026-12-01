package com.loreexe.spendy.data.remote

import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubReleaseDtoTest {
    @Test
    fun parsesTheFieldsUsedByTheUpdatePrompt() {
        val dto = SpendyJson.decodeFromString<GithubReleaseDto>(
            """
            {
              "tag_name": "v0.9.4",
              "html_url": "https://github.com/Loreexe/Spendy/releases/tag/v0.9.4",
              "body": "## Novità\n- Correzioni",
              "published_at": "2026-11-20T10:00:00Z",
              "draft": false,
              "prerelease": false
            }
            """.trimIndent(),
        )
        assertEquals("v0.9.4", dto.tagName)
        assertTrue(dto.htmlUrl.startsWith("https://github.com/"))
        assertEquals("## Novità\n- Correzioni", dto.body)
        assertFalse(dto.draft)
        assertFalse(dto.prerelease)
    }

    @Test
    fun toleratesAMissingBody() {
        val dto = SpendyJson.decodeFromString<GithubReleaseDto>(
            """{"tag_name":"v1.0.0","html_url":"https://github.com/Loreexe/Spendy"}""",
        )
        assertEquals(null, dto.body)
        assertEquals("v1.0.0", dto.tagName)
    }
}
