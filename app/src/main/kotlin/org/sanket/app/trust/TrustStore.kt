package org.sanket.app.trust

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.sanket.core.protocol.ResponderKeys
import org.sanket.core.protocol.minutesSinceEpoch
import org.sanket.core.trust.AddResult
import org.sanket.core.trust.CoordinatorSetup
import org.sanket.core.trust.Enrolment
import org.sanket.core.trust.ListChoice
import org.sanket.core.trust.ResponderCard
import org.sanket.core.trust.ResponderList
import org.sanket.core.trust.TrustRoot
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val LIST_DAYS = 7

fun nowMinutes() = minutesSinceEpoch(Instant.now())

/**
 * What this phone knows about trust.
 *
 * @property list the responder list, which may have expired
 * @property myCard this phone's own responder card, once it has a key and a name
 * @property coordinator set if this phone has been set up as a coordinator, even if its pass expired
 * @property enrolled the coordinator's responders before signing
 */
class TrustState(
    val list: ResponderList? = null,
    val myCard: ResponderCard? = null,
    val coordinator: CoordinatorSetup? = null,
    val enrolled: List<ResponderCard> = emptyList(),
) {
    fun validList(now: Int) = list?.takeIf { it.isValidAt(now) }

    /** R13: only responders in a valid list, and coordinators, may see other people's SOS details. */
    fun isResponder(now: Int) = myCard != null && validList(now)?.includes(myCard.publicKey) == true

    fun isCoordinator(now: Int) = coordinator?.isValidAt(now) == true
}

/** Keeps the trust cards. Private keys are encrypted with a key that never leaves the Android Keystore. */
class TrustStore(context: Context) {
    private val preferences = context.getSharedPreferences("trust", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<TrustState> = _state.asStateFlow()

    /** Makes this phone's responder key on first use. The private key never leaves the phone. */
    @Synchronized
    fun setMyName(name: String): ResponderCard? {
        val fitted = ResponderCard.fitName(name).ifEmpty { return null }
        val seed = mySeed() ?: ByteArray(32).also(SecureRandom()::nextBytes).also { seed ->
            preferences.edit().putString(MY_SEED, seal(seed) ?: return null).apply()
        }
        preferences.edit().putString(MY_NAME, fitted).apply()
        refresh()
        return ResponderCard(ResponderKeys.publicKey(seed), fitted)
    }

    /** For signing replies. Null if this phone has no responder key. */
    fun mySeed(): ByteArray? = preferences.getString(MY_SEED, null)?.let(::unseal)

    @Synchronized
    fun loadList(scanned: ByteArray): ListChoice {
        val scan = ResponderList.choose(scanned, _state.value.list, TrustRoot.PUBLIC_KEY, nowMinutes())
        if (scan.choice == ListChoice.LOADED) {
            preferences.edit().putString(LIST, encode(scan.list!!.encode())).apply()
            refresh()
        }
        return scan.choice
    }

    /** False if [scanned] is not a valid coordinator setup for this app's root, or has expired. */
    @Synchronized
    fun becomeCoordinator(scanned: ByteArray): Boolean {
        val setup = CoordinatorSetup.decode(scanned, TrustRoot.PUBLIC_KEY)?.takeIf { it.isValidAt(nowMinutes()) }
            ?: return false
        val sealed = seal(setup.seed) ?: return false
        preferences.edit().putString(COORDINATOR_SEED, sealed).putString(COORDINATOR_PASS, encode(setup.pass.encode())).apply()
        refresh()
        return true
    }

    @Synchronized
    fun enrol(card: ResponderCard): AddResult {
        val added = Enrolment.add(_state.value.enrolled, card)
        if (added.result == AddResult.ADDED) saveEnrolled(added.cards)
        return added.result
    }

    @Synchronized
    fun remove(card: ResponderCard) = saveEnrolled(_state.value.enrolled.filter { it.keyId != card.keyId })

    /**
     * Signs the enrolled responders for [LIST_DAYS] days, but never past the coordinator's pass, and
     * loads the list on this phone too. Null if this phone cannot sign one now.
     */
    @Synchronized
    fun signList(): ResponderList? {
        val state = _state.value
        val now = nowMinutes()
        val setup = state.coordinator?.takeIf { it.isValidAt(now) } ?: return null
        if (state.enrolled.isEmpty()) return null
        val until = minOf(now + LIST_DAYS * 24 * 60, setup.pass.validUntil)
        val list = ResponderList.sign(setup, state.enrolled, now, until)
        preferences.edit().putString(LIST, encode(list.encode())).apply()
        refresh()
        return list
    }

    private fun saveEnrolled(cards: List<ResponderCard>) {
        preferences.edit().putString(ENROLLED, cards.joinToString(",") { encode(it.encode()) }).apply()
        refresh()
    }

    private fun refresh() {
        _state.value = read()
    }

    private fun read(): TrustState {
        val list = preferences.getString(LIST, null)?.let(::decode)?.let { ResponderList.decode(it, TrustRoot.PUBLIC_KEY) }
        val myCard = preferences.getString(MY_NAME, null)?.let { name ->
            mySeed()?.let { ResponderCard(ResponderKeys.publicKey(it), name) }
        }
        val coordinator = preferences.getString(COORDINATOR_SEED, null)?.let(::unseal)?.let { seed ->
            preferences.getString(COORDINATOR_PASS, null)?.let(::decode)?.let { pass ->
                CoordinatorSetup.decode(byteArrayOf(0x54) + seed + pass, TrustRoot.PUBLIC_KEY)
            }
        }
        val enrolled = preferences.getString(ENROLLED, "").orEmpty().split(",").filter { it.isNotEmpty() }
            .mapNotNull { decode(it)?.let(ResponderCard::decode) }
        return TrustState(list, myCard, coordinator, enrolled)
    }

    private fun seal(secret: ByteArray): String? = try {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, sealingKey()) }
        encode(cipher.iv + cipher.doFinal(secret))
    } catch (e: GeneralSecurityException) {
        Log.e("Sanket", "Could not protect a key", e)
        null
    }

    /** Null if the Keystore key is gone, for example after the phone was reset. The key must then be made again. */
    private fun unseal(sealed: String): ByteArray? = try {
        val bytes = decode(sealed) ?: return null
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, sealingKey(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)
    } catch (e: GeneralSecurityException) {
        Log.e("Sanket", "Could not unlock a key", e)
        null
    }

    private fun sealingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decode(text: String): ByteArray? = try {
        Base64.decode(text, Base64.NO_WRAP)
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "sanket-seal"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val LIST = "list"
        const val MY_SEED = "mySeed"
        const val MY_NAME = "myName"
        const val COORDINATOR_SEED = "coordinatorSeed"
        const val COORDINATOR_PASS = "coordinatorPass"
        const val ENROLLED = "enrolled"
    }
}
