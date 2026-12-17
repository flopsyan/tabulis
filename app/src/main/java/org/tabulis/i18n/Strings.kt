package org.tabulis.i18n

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.tabulis.data.AppJson
import java.util.Locale

/**
 * The UI text, one JSON file per BookStack language code in assets/lang. Keys like
 * `entities.books` are BookStack's own (its translations are reused); `app.*` are the app's.
 * Android's resource qualifiers cannot express de_informal, hence no strings.xml.
 */
class Strings(val code: String, private val map: Map<String, String>, private val fallback: Map<String, String>) {
    val rtl: Boolean get() = code.substringBefore('_') in RTL

    operator fun get(key: String): String = map[key] ?: fallback[key] ?: key

    /** Laravel style placeholders: `:name`. */
    fun f(key: String, vararg args: Pair<String, Any>): String {
        var s = get(key)
        // Longest names first, so :count does not eat part of :countAll.
        for ((k, v) in args.sortedByDescending { it.first.length }) s = s.replace(":$k", v.toString())
        return s
    }

    /** Laravel's `one|many` choice, ignoring the `{0}` and `[2,*]` range prefixes. */
    fun count(key: String, n: Int, vararg args: Pair<String, Any>): String {
        val forms = f(key, "count" to n, *args).split('|').map { it.replace(Regex("""^\s*(\{\d+\}|\[\d+,(\d+|\*)\])\s*"""), "") }
        return if (n == 1 || forms.size == 1) forms[0] else forms[1]
    }

    companion object {
        val RTL = setOf("ar", "fa", "he")

        /** Every BookStack language with its own name, in BookStack's order. */
        val LANGUAGES = listOf(
            "en", "ar", "bg", "bn", "bs", "ca", "cs", "cy", "da", "de", "de_informal", "el", "es", "es_AR", "et", "eu", "fa", "fi", "fr", "he", "hr", "hu",
            "id", "is", "it", "ja", "ka", "ko", "ku", "lt", "lv", "nb", "ne", "nl", "nn", "pl", "pt", "pt_BR", "ro", "ru", "sk", "sl", "sq", "sr", "sv",
            "th", "tk", "tr", "uk", "uz", "vi", "zh_CN", "zh_TW",
        )

        private val cache = HashMap<String, Map<String, String>>()

        private fun read(context: Context, code: String): Map<String, String> = synchronized(cache) {
            cache.getOrPut(code) {
                runCatching {
                    context.assets.open("lang/$code.json").bufferedReader().use {
                        AppJson.decodeFromString(MapSerializer(String.serializer(), String.serializer()), it.readText())
                    }
                }.getOrDefault(emptyMap())
            }
        }

        fun load(context: Context, setting: String): Strings {
            val code = if (setting == "system" || setting !in LANGUAGES) systemCode() else setting
            val base = code.substringBefore('_')
            // de_informal falls back to de, pt_BR to pt, then everything to English.
            val parent = if (base != code && base in LANGUAGES) read(context, base) else emptyMap()
            return Strings(code, read(context, code), parent + read(context, "en").filterKeys { it !in parent })
        }

        /** The device language as a BookStack code; English when BookStack has no such language. */
        fun systemCode(locale: Locale = Locale.getDefault()): String {
            val lang = when (locale.language) {
                "iw" -> "he"
                "in" -> "id"
                "no" -> "nb"
                // BookStack's Kurdish is Sorani (Central Kurdish), whose Android code is ckb.
                "ckb" -> "ku"
                else -> locale.language
            }
            val full = when {
                lang == "zh" && (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")) -> "zh_TW"
                lang == "zh" -> "zh_CN"
                lang == "pt" && locale.country == "BR" -> "pt_BR"
                lang == "es" && locale.country == "AR" -> "es_AR"
                else -> lang
            }
            return if (full in LANGUAGES) full else "en"
        }
    }
}

val LocalStrings = staticCompositionLocalOf<Strings> { error("No strings") }

@Composable
fun t(key: String): String = LocalStrings.current[key]
