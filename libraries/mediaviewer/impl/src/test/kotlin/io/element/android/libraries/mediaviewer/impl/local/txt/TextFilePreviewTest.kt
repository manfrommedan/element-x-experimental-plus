/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.mediaviewer.impl.local.txt

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class TextFilePreviewTest {
    @Test
    fun `preview supports mixed line endings and empty lines`() {
        val result = readTextFilePreview(BufferedReader(StringReader("first\rsecond\r\n\nthird\r")))

        assertThat(result).containsExactly("first", "second", "", "third").inOrder()
    }

    @Test
    fun `CRLF at the line limit is not marked as truncated unless content follows`() {
        val complete = readTextFilePreview(BufferedReader(StringReader("first\r\n")), maxLines = 1)
        val truncated = readTextFilePreview(BufferedReader(StringReader("first\r\nsecond")), maxLines = 1)

        assertThat(complete).containsExactly("first")
        assertThat(truncated).containsExactly("first", "…").inOrder()
    }

    @Test
    fun `small file is read completely`() {
        val result = readTextFilePreview(BufferedReader(StringReader("first\nsecond\nthird")))

        assertThat(result).containsExactly("first", "second", "third").inOrder()
    }

    @Test
    fun `preview stops at the line limit`() {
        val result = readTextFilePreview(
            reader = BufferedReader(StringReader("first\nsecond\nthird\nfourth")),
            maxLines = 2,
            maxChars = 100,
        )

        assertThat(result).containsExactly("first", "second", "…").inOrder()
    }

    @Test
    fun `preview stops at the character limit`() {
        val result = readTextFilePreview(
            reader = BufferedReader(StringReader("1234567890\nnext")),
            maxLines = 10,
            maxChars = 5,
        )

        assertThat(result).containsExactly("12345", "…").inOrder()
    }

    @Test
    fun `file exactly at the line limit is not marked as truncated`() {
        val result = readTextFilePreview(
            reader = BufferedReader(StringReader("first\nsecond")),
            maxLines = 2,
            maxChars = 100,
        )

        assertThat(result).containsExactly("first", "second").inOrder()
    }

    @Test
    fun `file exactly at the character limit is not marked as truncated`() {
        val result = readTextFilePreview(
            reader = BufferedReader(StringReader("12345")),
            maxLines = 10,
            maxChars = 5,
        )

        assertThat(result).containsExactly("12345").inOrder()
    }

    @Test
    fun `long line is read without readLine`() {
        val reader = object : BufferedReader(StringReader("1234567890")) {
            override fun readLine(): String = error("readLine must not be used")
        }

        val result = readTextFilePreview(
            reader = reader,
            maxLines = 1,
            maxChars = 5,
        )

        assertThat(result).containsExactly("12345", "…").inOrder()
    }
}
