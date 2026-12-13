package com.callguard

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

internal object CipherBox {
    fun seal(key: SecretKey, label: String, bytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        cipher.updateAAD(label.toByteArray())
        return cipher.iv + cipher.doFinal(bytes)
    }
    fun open(key: SecretKey, label: String, bytes: ByteArray): ByteArray {
        require(bytes.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(label.toByteArray())
        return cipher.doFinal(bytes, 12, bytes.size - 12)
    }
}

/** One authenticated SQLite snapshot per bounded collection. Never write plaintext to SQLite. */
internal class Vault private constructor(private val app: Context) :
    SQLiteOpenHelper(app, "guard.db", null, 2, android.database.DatabaseErrorHandler {
        // Preserve a damaged database for recovery rather than deleting user data.
        app.getSharedPreferences("callguard_policy",0).edit().putBoolean("storage_error",true).apply()
    }) {
    private val secret by lazy { keyProvider() }
    private var migrating = true
    private val cache = HashMap<String, Set<String>>()
    private val legacy = HashMap<String, List<String>>()
    @Synchronized fun legacyNumbers(name: String): List<String> = legacy.getOrPut(name) {
        get(name).filterNot { it.startsWith('+') && it.drop(1).all(Char::isDigit) && !it.startsWith("+521") }
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE collections (name TEXT PRIMARY KEY, payload BLOB NOT NULL)")
        onUpgrade(db,1,2)
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) {
        if (from < 2) {
            db.execSQL("CREATE TABLE mirror (name TEXT PRIMARY KEY, payload BLOB NOT NULL)")
            db.execSQL("INSERT INTO mirror SELECT name,payload FROM collections")
        }
    }

    private fun read(name: String, table: String = "collections") = readableDatabase.rawQuery(
        "SELECT payload FROM $table WHERE name=?", arrayOf(name)
    ).use { if (it.moveToFirst()) it.getBlob(0) else null }

    @Synchronized fun verify() {
        legacy.clear()
        check(readableDatabase.isDatabaseIntegrityOk)
        val names = readableDatabase.rawQuery("SELECT name FROM collections UNION SELECT name FROM mirror",null).use {
            buildList { while (it.moveToNext()) add(it.getString(0)) }
        }
        for (name in names) {
            val main = read(name)
            val other = read(name,"mirror")
            val values = main?.let { runCatching { unpack(name,it) }.getOrNull() }
            val good = values ?: unpack(name,checkNotNull(other))
            if (values == null || other == null || !other.contentEquals(main)) {
                put(name to good)
                app.getSharedPreferences("callguard_policy",0).edit().putBoolean("storage_recovered",true).apply()
            }
            cache[name] = good
        }
        app.getSharedPreferences("callguard_policy",0).edit().remove("storage_error").apply()
    }

    private fun unpack(name: String, bytes: ByteArray): Set<String> {
        val items = JSONArray(String(CipherBox.open(secret, name, bytes), Charsets.UTF_8))
        return (0 until items.length()).mapTo(linkedSetOf()) { items.getString(it) }
    }

    @Synchronized fun get(name: String): Set<String> = cache.getOrPut(name) {
        read(name)?.let { unpack(name, it) } ?: emptySet()
    }

    fun put(vararg pairs: Pair<String, Set<String>>) = commitSets(pairs.toList()) {}

    @Synchronized fun commitSets(pairs: List<Pair<String, Set<String>>>, beforeCommit: () -> Unit) {
        val data = pairs.associate { it.first to it.second.toSet() }
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((name, items) in data) {
                val bytes = CipherBox.seal(secret, name, JSONArray(items.toList()).toString().toByteArray())
                require(bytes.size < 1900000)
                db.execSQL("INSERT OR REPLACE INTO collections VALUES(?,?)", arrayOf(name, bytes))
                db.execSQL("INSERT OR REPLACE INTO mirror VALUES(?,?)", arrayOf(name, bytes))
            }
            beforeCommit()
            db.setTransactionSuccessful()
        } catch (error: Exception) {
            app.getSharedPreferences("callguard_policy",0).edit().putBoolean("storage_error",true).apply()
            throw error
        } finally { db.endTransaction() }
        data.keys.forEach { legacy.remove(it) }
        cache.putAll(data)
        if (migrating) return
        val edit = app.getSharedPreferences("callguard_policy", 0).edit()
        for (name in data.keys) edit.putLong("changed_$name", System.nanoTime())
        edit.apply()
    }

    private fun migrate() {
        for ((file, keys) in mapOf(
            "callguard_policy" to listOf("call_history","blocked_history","recent_blocked","outgoing_numbers"),
            "callguard_private" to listOf("allowed_numbers","blocked_numbers")
        )) {
            val prefs = app.getSharedPreferences(file, 0)
            for (name in keys) {
                val legacy = prefs.getStringSet(name, null) ?: continue
                if (read(name) == null) put(name to legacy)
                check(unpack(name, checkNotNull(read(name))) == legacy)
                check(prefs.edit().remove(name).commit())
            }
        }
    }

    companion object {
        private const val ALIAS = "callguard.collections.v1"
        internal var keyProvider: () -> SecretKey = {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
                generateKey()
            }
        }
        private var instance: Vault? = null
        @Synchronized fun of(context: Context): Vault {
            val app = context.applicationContext
            instance?.takeIf { it.app === app }?.let { return it }
            val next = Vault(app)
            try {
                next.verify()
                next.migrate()
                Backup.recover(app,next)
                next.migrating = false
                instance = next
                return next
            } catch (failure: Exception) {
                next.close()
                throw failure
            }
        }
    }
}
