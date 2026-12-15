package app.zaptranscritor

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Configurações e controle de áudios já processados (criptografado). */
class Store(context: Context) {
    private val p: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "cfg",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var apiKey: String
        get() = p.getString("key", "") ?: ""
        set(v) = p.edit().putString("key", v).apply()

    var phone: String
        get() = p.getString("phone", "") ?: ""
        set(v) = p.edit().putString("phone", v).apply()

    var treeUri: String
        get() = p.getString("tree", "") ?: ""
        set(v) = p.edit().putString("tree", v).apply()

    /** true depois que os áudios já existentes na pasta foram marcados como "já vistos". */
    var baselined: Boolean
        get() = p.getBoolean("baselined", false)
        set(v) = p.edit().putBoolean("baselined", v).apply()

    fun doneSet(): Set<String> = HashSet(p.getStringSet("done", emptySet()) ?: emptySet())

    @Synchronized
    fun markDone(ids: Collection<String>) {
        val s = doneSet().toMutableSet()
        s.addAll(ids)
        p.edit().putStringSet("done", s).apply()
    }

    fun resetDone() = p.edit().remove("done").apply()
}
