package com.detta.app.util

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HashingTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun sha256MatchesKnownVector() {
        val file = temp.newFile("abc.txt")
        file.writeText("abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", file.sha256Hex())
    }

    @Test
    fun sha256MatchesEmptyFile() {
        val file = temp.newFile("empty.txt")
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", file.sha256Hex())
    }
}
