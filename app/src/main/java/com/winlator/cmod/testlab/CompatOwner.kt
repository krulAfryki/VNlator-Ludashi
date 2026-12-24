package com.winlator.cmod.testlab

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import com.winlator.cmod.R
import com.winlator.cmod.core.VnLogSession
import com.winlator.cmod.suite.CompatResult
import java.io.File
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The owner of the compatibility list: the phone that holds a GitHub token for the list repository. The token is kept
 * encrypted with a key of the Android Keystore, in the folder Android never backs up or copies to another phone; it is
 * never logged and only CompatPublisher sends it.
 */
object CompatOwner {
    private const val ALIAS = "vnlator.compatlist"
    private const val IV = 12

    private val worker = Executors.newSingleThreadExecutor()

    /** Changes when the key or the waiting results change; the settings block reads it. */
    val revision = mutableIntStateOf(0)

    private fun keyFile(context: Context) = File(context.noBackupFilesDir, "compat_owner.key")

    private fun publisher(context: Context) =
        CompatPublisher(File(CompatDb.dir(context), "compat_queue.json"), today = ::today)

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    private fun seal(context: Context, token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        keyFile(context).writeBytes(cipher.iv + cipher.doFinal(token.toByteArray()))
    }

    private fun token(context: Context): String = try {
        val bytes = keyFile(context).readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, bytes, 0, IV))
        String(cipher.doFinal(bytes, IV, bytes.size - IV))
    } catch (e: Exception) {
        throw CompatError(CompatError.Kind.NO_KEY)
    }

    /** The build number of this app, as a run reports it. */
    fun appBuild(context: Context): String {
        val built = try {
            context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
                .metaData?.getString("com.winlator.cmod.ACTIONS_BUILD")
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
        return Regex("""build=#?(\S+)""").find(VnLogSession.buildText(built))?.groupValues?.get(1).orEmpty()
    }

    private fun words(context: Context, e: Exception): String {
        val error = e as? CompatError ?: return e.javaClass.simpleName
        return when (error.kind) {
            CompatError.Kind.NO_KEY -> context.getString(R.string.tlc_owner_no_key)
            CompatError.Kind.BAD_KEY -> context.getString(R.string.tlc_owner_bad_key)
            CompatError.Kind.NOT_ALLOWED -> context.getString(R.string.tlc_owner_not_allowed)
            CompatError.Kind.LIMIT -> context.getString(R.string.tlc_owner_limit)
            CompatError.Kind.NETWORK -> context.getString(R.string.tlc_owner_offline)
            CompatError.Kind.BAD_FILE -> context.getString(R.string.tlc_owner_bad_file)
            CompatError.Kind.CONFLICT -> context.getString(R.string.tlc_owner_conflict)
            CompatError.Kind.GONE -> context.getString(R.string.tlc_owner_gone)
            CompatError.Kind.LAST_ENTRY -> context.getString(R.string.tlc_owner_last)
            CompatError.Kind.SERVER -> context.getString(R.string.tlc_owner_server, error.code)
        }
    }

    /** Runs [work] on the worker thread and hands its value or the failure in words to [done] on the UI thread. */
    private fun <T> run(context: Context, done: (T?, String?) -> Unit, work: () -> T) {
        val app = context.applicationContext
        worker.execute {
            var value: T? = null
            var error: String? = null
            try {
                value = work()
            } catch (e: Exception) {
                // Only the class and the kind: nothing that was sent.
                Log.w("testlab", "compatibility list: ${e.javaClass.simpleName} ${(e as? CompatError)?.kind ?: ""}")
                error = words(app, e)
            }
            Handler(Looper.getMainLooper()).post {
                revision.intValue++
                done(value, error)
            }
        }
    }

    fun canPublish(context: Context): Boolean = keyFile(context).isFile

    /** Keeps the results on this phone; they show in its library. */
    fun record(context: Context, results: List<CompatResult>) = CompatDb.of(context).record(results)

    /**
     * Writes [results] to the public list, together with those still waiting. What cannot be sent now stays on disk
     * for the next time. [done] on the UI thread with null or what went wrong.
     */
    fun publish(context: Context, results: List<CompatResult>, done: (String?) -> Unit) {
        val app = context.applicationContext
        run<Unit>(app, { _, error -> done(error) }) {
            if (!canPublish(app)) throw CompatError(CompatError.Kind.NO_KEY)
            val publisher = publisher(app)
            // The owner chose this result: a newer day in the list must not make it count for nothing.
            publisher.add(results.map {
                it.copy(date = maxOf(it.date.take(10), CompatDb.of(app).statusFor(GameRef(it.title, it.vndb)).date.take(10)))
            })
            publisher.send(token(app))?.let { (sent, text) ->
                CompatDb.of(app).listWritten(text, sent.map { GameRef(it.title, it.vndb) })
            }
        }
    }

    /** Sends one result of this phone. */
    fun publish(context: Context, entry: CompatEntry, done: (String?) -> Unit) = publish(context, listOf(CompatResult(entry.title,
        entry.vndb, if (entry.status == TestStatus.NOT_TESTED) "untested" else entry.status.name.lowercase(Locale.ROOT),
        entry.movies.name.lowercase(Locale.ROOT), entry.note, entry.build, entry.date)), done)

    fun sendPending(context: Context, done: (String?) -> Unit) = publish(context, emptyList(), done)

    fun pending(context: Context): Int = publisher(context).pending().size

    /** Checks the pasted token with GitHub and keeps it only when it may write the list. */
    fun saveKey(context: Context, token: String, done: (String?) -> Unit) {
        val app = context.applicationContext
        run<Unit>(app, { _, error -> done(error) }) {
            publisher(app).check(token.trim())
            seal(app, token.trim())
        }
    }

    fun removeKey(context: Context) {
        keyFile(context).delete()
        try {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
        } catch (e: Exception) {
            Log.w("testlab", "cannot delete the keystore entry: ${e.javaClass.simpleName}")
        }
        revision.intValue++
    }

    /** The entries of the public list, read now, for the editor. */
    fun load(context: Context, done: (List<CompatList.Row>?, String?) -> Unit) {
        val app = context.applicationContext
        run(app, done) { publisher(app).load(token(app)).rows() }
    }

    fun edit(context: Context, title: String, status: String, movies: String, note: String, done: (String?) -> Unit) {
        val app = context.applicationContext
        run<Unit>(app, { _, error -> done(error) }) {
            val text = publisher(app).edit(token(app), title, status, movies, note)
            CompatDb.of(app).listWritten(text, listOf(GameRef(title)))
        }
    }

    fun delete(context: Context, title: String, done: (String?) -> Unit) {
        val app = context.applicationContext
        run<Unit>(app, { _, error -> done(error) }) {
            val text = publisher(app).delete(token(app), title)
            CompatDb.of(app).listWritten(text, listOf(GameRef(title)))
        }
    }
}
