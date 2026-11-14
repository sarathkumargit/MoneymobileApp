package com.moneymobile.installment.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.moneymobile.installment.api.ApiClient
import com.moneymobile.installment.model.AttestRequest
import com.moneymobile.installment.util.OfflineLockGuard
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Hardware device key (anti-unlock plan, app 1.11.0).
 *
 * A signing key lives in this phone's secure chip (StrongBox if the phone has one, else the TEE). It can't be
 * read out or copied, and a factory reset or a firmware flash destroys it for good. The server registers it once
 * (Android key attestation, checked against Google's roots — /api/devices/attest) and from then on every check-in
 * is signed with it (CheckinSigner). A wiped phone can therefore never pass as the same enrolled phone again.
 *
 * Nothing here ever affects locking: if the chip refuses, the check-in simply goes out unsigned and the shop sees
 * an alert. Keep in sync with src/lib/devices/device-keys.ts on the server.
 */
object DeviceKey {
    private const val TAG = "DeviceKey"
    private const val ALIAS = "mm_device_key_v1"
    private const val PREFS = "mm_security"
    private const val K_REGISTERED = "key_registered"
    private const val K_LAST_ATTEMPT = "attest_last_attempt"
    private const val K_LAST_TS = "sig_last_ts"
    /** After a failed registration, wait this long before trying again (the server keeps offering a challenge). */
    private const val RETRY_MS = 6 * 60 * 60 * 1000L

    @Volatile private var attesting = false

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun exists(): Boolean = try { keyStore().containsAlias(ALIAS) } catch (e: Exception) { false }

    /** What the phone reports in each check-in: "ok" (signing), "lost" (registered key is gone), "none". */
    fun state(context: Context): String {
        val registered = prefs(context).getBoolean(K_REGISTERED, false)
        val present = exists()
        return when {
            registered && present -> "ok"
            registered && !present -> "lost"
            else -> "none"
        }
    }

    /** Signature (base64 DER, ECDSA-SHA256) over [data], or null if the chip refused. */
    fun sign(data: ByteArray): String? = try {
        val entry = keyStore().getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry
        if (entry == null) null else {
            val s = Signature.getInstance("SHA256withECDSA")
            s.initSign(entry.privateKey)
            s.update(data)
            Base64.encodeToString(s.sign(), Base64.NO_WRAP)
        }
    } catch (e: Exception) {
        Log.w(TAG, "sign failed: ${e.message}")
        null
    }

    /** Check-in timestamp: the phone's trusted clock, but always larger than the last one sent (replay guard). */
    @Synchronized
    fun nextTimestamp(context: Context): Long {
        val p = prefs(context)
        val ts = maxOf(OfflineLockGuard.trustedNow(context), p.getLong(K_LAST_TS, 0L) + 1)
        p.edit().putLong(K_LAST_TS, ts).apply()
        return ts
    }

    /**
     * Creates a new key bound to the server's [challengeB64] and registers it. Runs on a background thread
     * (StrongBox key generation can take a few seconds). Safe to call on every check-in: it does nothing while
     * a registration is running or for 6 hours after a failed one.
     */
    suspend fun registerIfAsked(context: Context, challengeB64: String, deviceId: String, deviceToken: String) {
        if (attesting) return
        val p = prefs(context)
        if (System.currentTimeMillis() - p.getLong(K_LAST_ATTEMPT, 0L) < RETRY_MS && state(context) != "lost") return
        attesting = true
        try {
            p.edit().putLong(K_LAST_ATTEMPT, System.currentTimeMillis()).apply()
            val challenge = Base64.decode(challengeB64, Base64.DEFAULT)
            val chain = create(challenge) ?: run { Log.w(TAG, "key could not be created"); return }
            val resp = ApiClient.service.attest(AttestRequest(deviceId = deviceId, deviceToken = deviceToken, challenge = challengeB64, chain = chain))
            if (resp.isSuccessful && resp.body()?.success == true) {
                p.edit().putBoolean(K_REGISTERED, true).putLong(K_LAST_ATTEMPT, 0L).apply()
                Log.i(TAG, "hardware key registered (${resp.body()?.securityLevel})")
            } else {
                // Not accepted: don't sign with a key the server doesn't know.
                p.edit().putBoolean(K_REGISTERED, false).apply()
                Log.w(TAG, "key registration refused: ${resp.code()}")
            }
        } catch (e: Exception) {
            Log.w(TAG, "key registration failed: ${e.message}")
        } finally {
            attesting = false
        }
    }

    /** New EC P-256 key in StrongBox (if available) or the TEE, with attestation; returns the chain, leaf first. */
    private fun create(challenge: ByteArray): List<String>? {
        try { keyStore().deleteEntry(ALIAS) } catch (e: Exception) { }
        val tryStrongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        for (strong in if (tryStrongBox) listOf(true, false) else listOf(false)) {
            try {
                val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setAttestationChallenge(challenge)
                if (strong && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) b.setIsStrongBoxBacked(true)
                val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
                kpg.initialize(b.build())
                kpg.generateKeyPair()
                val chain = keyStore().getCertificateChain(ALIAS) ?: return null
                return chain.map { Base64.encodeToString(it.encoded, Base64.NO_WRAP) }
            } catch (e: Exception) {
                // No StrongBox on this phone (or it refused): fall back to the TEE.
                try { keyStore().deleteEntry(ALIAS) } catch (x: Exception) { }
                if (!strong) { Log.w(TAG, "key generation failed: ${e.message}"); return null }
            }
        }
        return null
    }
}
