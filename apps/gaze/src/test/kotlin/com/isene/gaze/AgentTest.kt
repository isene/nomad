package com.isene.gaze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AgentTest {
    private val webView = "Mozilla/5.0 (Linux; Android 16; Pixel 9 Build/BP2A.250605.015; wv) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/143.0.7499.40 Mobile Safari/537.36"

    @Test
    fun the_name_reads_as_chrome_for_android() {
        assertEquals(
            "Mozilla/5.0 (Linux; Android 16; Pixel 9 Build/BP2A.250605.015) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.7499.40 Mobile Safari/537.36",
            asChrome(webView),
        )
    }

    @Test
    fun the_tax_site_test_for_file_upload_passes() {
        // Skatteetaten's Modernizr build says "no file upload" to this pattern.
        val refuses = Regex("""\swv\).+(chrome)/([\w.]+)""", RegexOption.IGNORE_CASE)
        assert(refuses.containsMatchIn(webView))
        assertFalse(refuses.containsMatchIn(asChrome(webView)))
    }
}
