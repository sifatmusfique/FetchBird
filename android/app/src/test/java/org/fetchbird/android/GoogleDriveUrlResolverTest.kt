package org.fetchbird.android

import org.fetchbird.android.engine.GoogleDriveUrlResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class GoogleDriveUrlResolverTest {

    private val sampleId = "11KVEWqFldBnQAxkvR6SyEzas123456"

    @Test
    fun `detects google drive download urls and rejects docs editors and other hosts`() {
        assertTrue(GoogleDriveUrlResolver.isGoogleDriveUrl("https://drive.usercontent.google.com/download?id=$sampleId&export=download"))
        assertTrue(GoogleDriveUrlResolver.isGoogleDriveUrl("https://drive.google.com/file/d/$sampleId/view?usp=sharing"))
        assertTrue(GoogleDriveUrlResolver.isGoogleDriveUrl("https://drive.google.com/uc?export=download&id=$sampleId"))
        assertTrue(GoogleDriveUrlResolver.isGoogleDriveUrl("https://drive.google.com/open?id=$sampleId"))
        assertTrue(GoogleDriveUrlResolver.isGoogleDriveUrl("https://docs.google.com/uc?id=$sampleId&export=download"))

        assertFalse(GoogleDriveUrlResolver.isGoogleDriveUrl("https://docs.google.com/document/d/$sampleId/edit"))
        assertFalse(GoogleDriveUrlResolver.isGoogleDriveUrl("https://docs.google.com/spreadsheets/d/$sampleId/edit"))
        assertFalse(GoogleDriveUrlResolver.isGoogleDriveUrl("https://docs.google.com/presentation/d/$sampleId/edit"))
        assertFalse(GoogleDriveUrlResolver.isGoogleDriveUrl("https://docs.google.com/forms/d/$sampleId/viewform"))
        assertFalse(GoogleDriveUrlResolver.isGoogleDriveUrl("https://example.com/download?id=$sampleId"))
    }

    @Test
    fun `extracts file ids and builds confirmed direct download urls preserving safe params`() {
        assertEquals(sampleId, GoogleDriveUrlResolver.extractFileId("https://drive.google.com/file/d/$sampleId/view?usp=sharing"))
        assertEquals(sampleId, GoogleDriveUrlResolver.extractFileId("https://drive.usercontent.google.com/download?id=$sampleId&export=download"))
        assertEquals(sampleId, GoogleDriveUrlResolver.extractFileId("https://drive.google.com/open?id=$sampleId"))

        val direct = GoogleDriveUrlResolver.buildDirectDownloadUrl(
            "https://drive.google.com/uc?export=download&id=$sampleId&resourcekey=0-AbCd&authuser=1&foo=drop"
        )
        assertNotNull(direct)
        val uri = URI(direct!!)
        assertEquals("drive.usercontent.google.com", uri.host)
        assertEquals("/download", uri.path)
        assertTrue(uri.query.contains("id=$sampleId"))
        assertTrue(uri.query.contains("export=download"))
        assertTrue(uri.query.contains("confirm=t"))
        assertTrue(uri.query.contains("resourcekey=0-AbCd"))
        assertTrue(uri.query.contains("authuser=1"))
        assertFalse(uri.query.contains("foo=drop"))

        assertNull(GoogleDriveUrlResolver.buildDirectDownloadUrl("https://docs.google.com/document/d/$sampleId/edit"))
    }

    @Test
    fun `parses google drive virus scan confirmation form html with varied quotes and attribute order`() {
        val htmlDouble = """
            <!DOCTYPE html><html><body>
            <p>Google Drive can't scan this file for viruses.</p>
            <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
              <input type="submit" id="uc-download-link" value="Download anyway"/>
              <input type="hidden" name="id" value="$sampleId">
              <input name="export" type="hidden" value="download">
              <input value="t" name="confirm" type="hidden">
              <input type="hidden" name="uuid" value="a1b2c3d4-e5f6-7890-abcd-ef1234567890">
            </form>
            </body></html>
        """.trimIndent()

        val resolvedDouble = GoogleDriveUrlResolver.extractConfirmDownloadUrl(
            htmlDouble,
            "https://drive.usercontent.google.com/download?id=$sampleId"
        )
        assertNotNull(resolvedDouble)
        assertTrue(resolvedDouble!!.startsWith("https://drive.usercontent.google.com/download?"))
        assertTrue(resolvedDouble.contains("id=$sampleId"))
        assertTrue(resolvedDouble.contains("export=download"))
        assertTrue(resolvedDouble.contains("confirm=t"))
        assertTrue(resolvedDouble.contains("uuid=a1b2c3d4-e5f6-7890-abcd-ef1234567890"))
        assertFalse(resolvedDouble.contains("Download+anyway"))

        val htmlSingle = """
            <form action='https://drive.usercontent.google.com/download?authuser=0' method='get' id='download-form'>
              <input value='$sampleId' name='id' type='hidden' />
              <input name='export' value='download' type='hidden' />
              <input name='uuid' value='uuid-val-123&amp;ok' type='hidden' />
            </form>
        """.trimIndent()

        val resolvedSingle = GoogleDriveUrlResolver.extractConfirmDownloadUrl(
            htmlSingle,
            "https://drive.google.com/uc?id=$sampleId"
        )
        assertNotNull(resolvedSingle)
        assertTrue(resolvedSingle!!.contains("authuser=0"))
        assertTrue(resolvedSingle.contains("confirm=t"))
        assertTrue(resolvedSingle.contains("uuid=uuid-val-123%26ok"))
    }

    @Test
    fun `falls back to legacy confirm link and parses Set-Cookie headers`() {
        val legacyHtml = """
            <a href="/uc?export=download&amp;confirm=9f8e7d&amp;id=$sampleId">Download anyway</a>
        """.trimIndent()
        val legacyUrl = GoogleDriveUrlResolver.extractConfirmDownloadUrl(
            legacyHtml,
            "https://drive.google.com/uc?export=download&id=$sampleId"
        )
        assertEquals(
            "https://drive.google.com/uc?export=download&confirm=9f8e7d&id=$sampleId",
            legacyUrl
        )

        val tokenOnlyHtml = """<script>var x = 'confirm=abc_123';</script>"""
        val tokenOnlyUrl = GoogleDriveUrlResolver.extractConfirmDownloadUrl(
            tokenOnlyHtml,
            "https://drive.usercontent.google.com/download?id=$sampleId"
        )
        assertEquals(
            "https://drive.usercontent.google.com/download?id=$sampleId&export=download&confirm=abc_123",
            tokenOnlyUrl
        )

        val cookies = GoogleDriveUrlResolver.parseSetCookiePairs(
            listOf(
                "download_warning_1234=t; Domain=.google.com; Path=/; Secure",
                "NID=abc=def; HttpOnly",
                "empty=; Path=/"
            )
        )
        assertEquals(mapOf("download_warning_1234" to "t", "NID" to "abc=def"), cookies)
    }
}
