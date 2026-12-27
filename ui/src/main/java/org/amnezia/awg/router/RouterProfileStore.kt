package org.amnezia.awg.router

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.amnezia.awg.router.core.RouterProfile
import org.json.JSONArray
import org.json.JSONObject

/** Хранилище профилей роутеров: шифрованные prefs, как и токен аккаунта. */
object RouterProfileStore {
    private const val SECURE_PREFS = "goloai_routers_secure"
    private const val FALLBACK_PREFS = "goloai_routers"
    private const val KEY_PROFILES = "profiles"

    private var cached: SharedPreferences? = null

    private fun prefs(context: Context): SharedPreferences {
        val app = context.applicationContext
        cached?.let { return it }
        val store = try {
            val masterKey = MasterKey.Builder(app)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                app,
                SECURE_PREFS,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Throwable) {
            app.getSharedPreferences(FALLBACK_PREFS, Context.MODE_PRIVATE)
        }
        cached = store
        return store
    }

    fun load(context: Context): List<RouterProfile> {
        val raw = prefs(context).getString(KEY_PROFILES, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val result = ArrayList<RouterProfile>(array.length())
        for (i in 0 until array.length()) {
            RouterProfile.fromJson(array.optJSONObject(i))?.let { result.add(it) }
        }
        return result.sortedByDescending { it.createdAt }
    }

    fun find(context: Context, id: String): RouterProfile? = load(context).firstOrNull { it.id == id }

    fun save(context: Context, profile: RouterProfile) {
        val profiles = load(context).filter { it.id != profile.id } + profile
        write(context, profiles)
    }

    fun delete(context: Context, id: String) {
        write(context, load(context).filter { it.id != id })
    }

    private fun write(context: Context, profiles: List<RouterProfile>) {
        val array = JSONArray()
        for (profile in profiles) array.put(profile.toJson())
        prefs(context).edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    fun newId(): String = "r-" + System.currentTimeMillis().toString(36) + "-" + (1000..9999).random()

    fun asJson(profile: RouterProfile): JSONObject = profile.toJson()
}
