package com.alpharail.seekerpulse.solana

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SolanaTxBuilderTest {

    @Test
    fun `serializes valid legacy Solana Memo transaction layout`() {
        val feePayer = ByteArray(32) { (it + 1).toByte() }
        val blockhash = Base58.encode(ByteArray(32) { (0xAA - it).toByte() })
        val memo = SolanaTxBuilder.buildMemoPayload(78, "RUGZ", "So11111111111111111111111111111111111111112")

        val tx = SolanaTxBuilder.buildMemoTransaction(feePayer, blockhash, memo)

        // Offset 0: compact-u16(1) = 0x01, followed by 64 zero signature bytes
        assertEquals(0x01.toByte(), tx[0])
        assertArrayEquals(ByteArray(64), tx.copyOfRange(1, 65))

        // Message header at offset 65: [1, 0, 1]
        assertEquals(1.toByte(), tx[65])
        assertEquals(0.toByte(), tx[66])
        assertEquals(1.toByte(), tx[67])

        // Account keys count = 2 at offset 68, followed by feePayer (32B) and MemoSq4... (32B)
        assertEquals(2.toByte(), tx[68])
        assertArrayEquals(feePayer, tx.copyOfRange(69, 101))
        assertArrayEquals(Base58.decode(SolanaTxBuilder.MEMO_PROGRAM_ID), tx.copyOfRange(101, 133))

        // Recent blockhash (32B) at 133..165
        assertArrayEquals(Base58.decode(blockhash), tx.copyOfRange(133, 165))

        // Instructions: count=1, programIdIndex=1, accountCount=1, accountIndex=0
        assertEquals(1.toByte(), tx[165])
        assertEquals(1.toByte(), tx[166])
        assertEquals(1.toByte(), tx[167])
        assertEquals(0.toByte(), tx[168])

        // Memo length & payload bytes
        val memoBytes = memo.toByteArray(Charsets.UTF_8)
        assertEquals(memoBytes.size.toByte(), tx[169])
        assertArrayEquals(memoBytes, tx.copyOfRange(170, 170 + memoBytes.size))
        assertEquals(170 + memoBytes.size, tx.size)
    }

    @Test
    fun `encodes compactU16 single and multi byte values`() {
        assertArrayEquals(byteArrayOf(0x01), SolanaTxBuilder.encodeCompactU16(1))
        assertArrayEquals(byteArrayOf(0x7F), SolanaTxBuilder.encodeCompactU16(127))
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0x01), SolanaTxBuilder.encodeCompactU16(128))
    }

    @Test
    fun `builds sanitized memo payload and Solscan devnet URL`() {
        val memo = SolanaTxBuilder.buildMemoPayload(142, "\u202EBAD|SYM", "Mint123456789")
        assertTrue(memo.startsWith("SeekerPulse|RISK:100|BAD/SYM|Mint123456789"))
        assertEquals(
            "https://solscan.io/tx/5abcSig?cluster=devnet",
            SolanaTxBuilder.solscanDevnetTxUrl("5abcSig")
        )
    }

    @Test
    fun `uses canonical Seeker Genesis Token collection address`() {
        assertEquals("GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te", SolanaTxBuilder.SGT_COLLECTION_HINT)
        assertEquals("SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3", SolanaTxBuilder.SKR_MINT_MAINNET)
    }
}
