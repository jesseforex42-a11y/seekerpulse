package com.alpharail.seekerpulse.solana

import com.alpharail.seekerpulse.risk.RiskScorer
import java.io.ByteArrayOutputStream

object SolanaTxBuilder {
    const val MEMO_PROGRAM_ID = "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr"
    const val SGT_COLLECTION_HINT = "GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te"
    const val SKR_MINT_MAINNET = "SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3"

    fun buildMemoPayload(riskScore: Int, symbol: String, mintAddress: String): String {
        val safeSymbol = RiskScorer.sanitizeDisplayText(symbol).replace("|", "/").take(16).ifEmpty { "TOKEN" }
        val safeMint = RiskScorer.sanitizeDisplayText(mintAddress).take(48)
        return "SeekerPulse|RISK:${riskScore.coerceIn(0, 100)}|$safeSymbol|$safeMint"
    }

    fun solscanDevnetTxUrl(signatureBase58: String): String =
        "https://solscan.io/tx/$signatureBase58?cluster=devnet"

    fun encodeCompactU16(value: Int): ByteArray {
        require(value in 0..65535) { "compact-u16 out of range: $value" }
        val out = ByteArrayOutputStream(3)
        var rem = value
        while (true) {
            var elem = rem and 0x7F
            rem = rem ushr 7
            if (rem == 0) {
                out.write(elem)
                break
            } else {
                elem = elem or 0x80
                out.write(elem)
            }
        }
        return out.toByteArray()
    }

    /**
     * Constructs an unsigned legacy Solana transaction containing a single SPL Memo v2 instruction.
     * MWA 2.0 wallets populate the 64-byte fee-payer signature at slot 0 during signAndSendTransactions.
     */
    fun buildMemoTransaction(
        feePayerPubkey: ByteArray,
        recentBlockhashBase58: String,
        memoText: String
    ): ByteArray {
        require(feePayerPubkey.size == 32) { "feePayerPubkey must be 32 bytes" }
        val recentBlockhash = Base58.decode(recentBlockhashBase58)
        require(recentBlockhash.size == 32) { "recentBlockhash must decode to 32 bytes" }
        val memoBytes = memoText.toByteArray(Charsets.UTF_8)
        require(memoBytes.isNotEmpty() && memoBytes.size <= 566) {
            "Memo payload must be 1..566 UTF-8 bytes"
        }

        val memoProgramBytes = Base58.decode(MEMO_PROGRAM_ID)
        require(memoProgramBytes.size == 32) { "Memo program id must be 32 bytes" }

        val msg = ByteArrayOutputStream()
        // Message header: 1 required signer, 0 readonly signed, 1 readonly unsigned (Memo program)
        msg.write(1)
        msg.write(0)
        msg.write(1)

        // Account keys: [feePayer, MemoSq4...]
        msg.write(encodeCompactU16(2))
        msg.write(feePayerPubkey)
        msg.write(memoProgramBytes)

        // Recent blockhash (32 bytes)
        msg.write(recentBlockhash)

        // Instructions (1 instruction)
        msg.write(encodeCompactU16(1))
        msg.write(1) // programIdIndex -> MemoSq4...
        msg.write(encodeCompactU16(1)) // 1 account index
        msg.write(0) // account index 0 -> feePayer (signer)
        msg.write(encodeCompactU16(memoBytes.size))
        msg.write(memoBytes)

        val tx = ByteArrayOutputStream()
        // Signatures array: 1 empty 64-byte signature slot
        tx.write(encodeCompactU16(1))
        tx.write(ByteArray(64))
        tx.write(msg.toByteArray())
        return tx.toByteArray()
    }
}
