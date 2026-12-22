package br.dev.ultron

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Entity
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, val body: String, val at: Long = System.currentTimeMillis()
)

@Dao
interface Entries {
    @Insert suspend fun insert(entry: Entry)
    @Query("SELECT * FROM Entry WHERE kind IN ('user','assistant','local') ORDER BY id DESC LIMIT 80")
    fun chat(): Flow<List<Entry>>
    @Query("SELECT * FROM Entry WHERE kind = 'audit' ORDER BY id DESC LIMIT 100")
    fun actions(): Flow<List<Entry>>
    @Query("SELECT * FROM Entry WHERE kind = 'memory' ORDER BY id DESC")
    fun memories(): Flow<List<Entry>>
    @Query("DELETE FROM Entry WHERE kind != 'audit'")
    suspend fun clearPersonal()
}

@Database(entities = [Entry::class], version = 1)
abstract class UltronDb : RoomDatabase() {
    abstract fun entries(): Entries
}

data class Preferences(
    val origin: String = "", val token: String = "", val provider: String = "nvidia",
    val personality: String = "Seja direto, calmo e preciso.", val speak: Boolean = true,
    val fish: Boolean = false
)

class Store private constructor(context: Context) {
    val dao = Room.databaseBuilder(context, UltronDb::class.java, "ultron.db").build().entries()
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val key by lazy {
        val alias = "ultron.local.v1"
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        keys.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    fun seal(kind: String, value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(kind.toByteArray())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }

    fun unseal(kind: String, value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(kind.toByteArray())
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    suspend fun log(kind: String, text: String) = dao.insert(Entry(kind = kind, body = seal(kind, text)))
    fun read(entry: Entry) = unseal(entry.kind, entry.body)

    fun settings(): Preferences {
        val raw = prefs.getString("config", null) ?: return Preferences()
        val p = JSONObject(unseal("config", raw))
        return Preferences(p.getString("origin"), p.getString("token"), p.getString("provider"),
            p.getString("personality"), p.getBoolean("speak"), p.optBoolean("fish", false))
    }

    fun save(p: Preferences) {
        val json = JSONObject().put("origin", p.origin).put("token", p.token).put("provider", p.provider)
            .put("personality", p.personality).put("speak", p.speak).put("fish", p.fish)
        check(prefs.edit().putString("config", seal("config", json.toString())).commit())
    }

    fun weatherCity(): String = prefs.getString("weatherCity",null)?.let { unseal("weatherCity",it) }.orEmpty()
    fun saveCity(city: String) {
        prefs.edit().putString("weatherCity",seal("weatherCity",city)).apply()
    }

    fun aliases(): Map<String,String> {
        val encrypted = prefs.getString("aliases",null) ?: return emptyMap()
        val obj = JSONObject(unseal("aliases",encrypted))
        return obj.keys().asSequence().associateWith { obj.getString(it) }
    }
    fun saveAliases(entries: Map<String,String>) {
        prefs.edit().putString("aliases",seal("aliases",JSONObject(entries).toString())).apply()
    }

    fun contacts(): Map<String, String> {
        val data = prefs.getString("contacts", null) ?: return emptyMap()
        val obj = JSONObject(unseal("contacts", data))
        return obj.keys().asSequence().associateWith { obj.getString(it) }
    }

    fun saveContacts(values: Map<String, String>) {
        val data = if (values.isEmpty()) null else seal("contacts", JSONObject(values).toString())
        check(prefs.edit().putString("contacts", data).commit())
    }

    fun wakeSamples(): List<FloatArray> = prefs.getString("wake", null)?.let { raw ->
        unseal("wake", raw).split(';').map { row -> row.split(',').map(String::toFloat).toFloatArray() }
    }.orEmpty()
    fun saveWake(samples: List<FloatArray>) {
        require(samples.size == 3 || samples.isEmpty())
        val data = if (samples.isEmpty()) null else seal("wake", samples.joinToString(";") { it.joinToString(",") })
        check(prefs.edit().putString("wake", data).commit())
    }
    fun wakeReady() = prefs.contains("wake")

    fun enrolled() = prefs.contains("owner")
    fun owner(): FloatArray? = prefs.getString("owner", null)?.let { raw ->
        unseal("owner", raw).split(',').map { it.toFloat() }.toFloatArray()
    }
    fun enroll(vector: FloatArray?) {
        val encrypted = vector?.let { seal("owner", it.joinToString(",")) }
        check(prefs.edit().putString("owner", encrypted).commit())
    }

    companion object {
        private var instance: Store? = null
        @Synchronized fun get(context: Context): Store =
            instance ?: Store(context.applicationContext).also { instance = it }
    }
}
