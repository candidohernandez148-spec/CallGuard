package com.callguard

internal data class Profile(val name: String, val label: String, val prefix: String) {
    companion object {
        val HOME = Profile("HOME", "Casa", "")
        val WORK = Profile("WORK", "Trabajo", "work_")
        val REST = Profile("REST", "Descanso", "rest_")
        val entries = listOf(HOME, WORK, REST)
        private const val ENCODING = android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        fun custom(label: String): Profile {
            require(label.isNotBlank() && label.length <= 32 && label.none(Char::isISOControl))
            val id = "custom_" + android.util.Base64.encodeToString(label.toByteArray(), ENCODING)
            return Profile(id, label, id + "_")
        }
        fun valueOf(name: String): Profile = entries.find { it.name == name } ?: run {
            require(name.startsWith("custom_") && name.length <= 180)
            custom(String(android.util.Base64.decode(name.removePrefix("custom_"), ENCODING), Charsets.UTF_8))
                .also { require(it.name == name) }
        }
        fun read(name: String?) = runCatching { valueOf(name.orEmpty()) }.getOrDefault(HOME)
        fun all(prefs: android.content.SharedPreferences) = entries +
            prefs.getString("custom_profiles", "").orEmpty().lines().filter(String::isNotEmpty).sorted().map(::read)
    }
}

internal object NumberRule {
    private val mask = Regex("[+][1-9][0-9?]{6,14}")
    private val full = Regex("[+][1-9][0-9]{6,14}")
    fun valid(rule: String): Boolean {
        if (mask.matches(rule)) return rule.count(Char::isDigit) >= 4
        val ends = rule.split('-')
        return ends.size == 2 && ends.all(full::matches) && ends[0].length == ends[1].length &&
            ends[0] <= ends[1] && ends[0].take(4) == ends[1].take(4)
    }

    fun matches(rule: String, number: String): Boolean {
        val split = rule.indexOf('-')
        if (split > 0) return number.length == split && number >= rule.substring(0,split) &&
            number <= rule.substring(split+1)
        return rule.length == number.length && rule.indices.all { rule[it] == '?' || rule[it] == number[it] }
    }
}
