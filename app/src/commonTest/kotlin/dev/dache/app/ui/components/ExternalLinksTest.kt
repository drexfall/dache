package dev.dache.app.ui.components

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExternalLinksTest {
    @Test
    fun webLinksOpen() {
        assertTrue(isWebLink("https://app.netlify.com/sites/blog"))
        assertTrue(isWebLink("HTTP://192.168.1.5:8006/"))
    }

    @Test
    fun linksThatCouldRunSomethingDont() {
        listOf(
            "file:///home/me/x.desktop",
            "smb://share/x.exe",
            "javascript:alert(1)",
            "ms-settings:privacy",
            "intent://scan/#Intent;scheme=zxing;end",
            "https:evil.example",
            "https://",
            "https://example.com/\nfile:///x",
            "/relative/path",
            "",
        ).forEach { assertFalse(isWebLink(it), it) }
    }
}
