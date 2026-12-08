package com.alpharail.seekerpulse.solana

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Base58Test {

    @Test
    fun `roundTrips Memo program public key cleanly`() {
        val decoded = Base58.decode(SolanaTxBuilder.MEMO_PROGRAM_ID)
        assertEquals(32, decoded.size)
        assertEquals(SolanaTxBuilder.MEMO_PROGRAM_ID, Base58.encode(decoded))
    }

    @Test
    fun `preserves leading zero bytes during encode and decode`() {
        val raw = ByteArray(32) { i -> if (i < 3) 0 else i.toByte() }
        val encoded = Base58.encode(raw)
        assertEquals("111", encoded.take(3))
        assertArrayEquals(raw, Base58.decode(encoded))
    }

    @Test
    fun `rejects invalid Base58 characters`() {
        assertThrows(IllegalArgumentException::class.java) {
            Base58.decode("Invalid0OIlCharacters")
        }
    }
}
