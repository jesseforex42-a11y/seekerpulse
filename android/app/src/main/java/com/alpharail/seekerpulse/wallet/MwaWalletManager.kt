package com.alpharail.seekerpulse.wallet

import android.net.Uri
import com.alpharail.seekerpulse.solana.Base58
import com.alpharail.seekerpulse.solana.SolanaTxBuilder
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import com.solana.mobilewalletadapter.clientlib.ConnectionIdentity
import com.solana.mobilewalletadapter.clientlib.MobileWalletAdapter
import com.solana.mobilewalletadapter.clientlib.Solana
import com.solana.mobilewalletadapter.clientlib.TransactionResult

sealed interface MwaConnectOutcome {
    data class Connected(
        val publicKeyBase58: String,
        val authToken: String,
        val accountLabel: String?
    ) : MwaConnectOutcome

    data class NoWallet(val message: String) : MwaConnectOutcome
    data class Failed(val message: String) : MwaConnectOutcome
}

sealed interface MwaAttestOutcome {
    data class Sent(
        val signatureBase58: String,
        val publicKeyBase58: String,
        val authToken: String
    ) : MwaAttestOutcome

    data class NoWallet(val message: String) : MwaAttestOutcome
    data class Failed(val message: String) : MwaAttestOutcome
}

class MwaWalletManager {
    private val walletAdapter = MobileWalletAdapter(
        connectionIdentity = ConnectionIdentity(
            identityUri = Uri.parse("https://seekerpulse.alpharail.xyz"),
            iconUri = Uri.parse("favicon.ico"),
            identityName = "SeekerPulse"
        )
    ).apply {
        blockchain = Solana.Devnet
    }

    fun restoreAuthToken(token: String?) {
        walletAdapter.authToken = token
    }

    suspend fun connect(sender: ActivityResultSender): MwaConnectOutcome {
        return when (val result = walletAdapter.transact(sender) { authResult -> authResult }) {
            is TransactionResult.Success -> {
                val auth = result.payload
                val account = auth.accounts.firstOrNull()
                    ?: return@connect MwaConnectOutcome.Failed("Wallet returned zero accounts")
                val pubkeyBase58 = Base58.encode(account.publicKey)
                MwaConnectOutcome.Connected(
                    publicKeyBase58 = pubkeyBase58,
                    authToken = auth.authToken,
                    accountLabel = account.accountLabel ?: "Seeker / MWA Wallet"
                )
            }
            is TransactionResult.NoWalletFound -> {
                MwaConnectOutcome.NoWallet(
                    "No MWA-compatible wallet installed. Install Solana Mobile Fake Wallet, Phantom, or Solflare, or preview with Read-Only Demo."
                )
            }
            is TransactionResult.Failure -> {
                MwaConnectOutcome.Failed(result.message.ifBlank { result.e.localizedMessage ?: "Wallet connection cancelled" })
            }
        }
    }

    suspend fun disconnect(sender: ActivityResultSender) {
        runCatching { walletAdapter.disconnect(sender) }
        walletAdapter.authToken = null
    }

    suspend fun signAndSendRiskAttestation(
        sender: ActivityResultSender,
        recentBlockhashBase58: String,
        riskScore: Int,
        symbol: String,
        mintAddress: String
    ): MwaAttestOutcome {
        val memoText = SolanaTxBuilder.buildMemoPayload(riskScore, symbol, mintAddress)

        return when (
            val result = walletAdapter.transact(sender) { authResult ->
                val account = authResult.accounts.firstOrNull()
                    ?: error("No authorized Solana account")
                val txBytes = SolanaTxBuilder.buildMemoTransaction(
                    feePayerPubkey = account.publicKey,
                    recentBlockhashBase58 = recentBlockhashBase58,
                    memoText = memoText
                )
                val sendRes = signAndSendTransactions(arrayOf(txBytes))
                val sigBytes = sendRes.signatures.firstOrNull()
                    ?: error("Wallet did not return a transaction signature")
                Triple(Base58.encode(sigBytes), Base58.encode(account.publicKey), authResult.authToken)
            }
        ) {
            is TransactionResult.Success -> {
                val (sig, pubkey, token) = result.payload
                MwaAttestOutcome.Sent(
                    signatureBase58 = sig,
                    publicKeyBase58 = pubkey,
                    authToken = token
                )
            }
            is TransactionResult.NoWalletFound -> {
                MwaAttestOutcome.NoWallet("No MWA wallet found on device to sign Devnet transaction.")
            }
            is TransactionResult.Failure -> {
                MwaAttestOutcome.Failed(result.message.ifBlank { result.e.localizedMessage ?: "Transaction rejected" })
            }
        }
    }
}
