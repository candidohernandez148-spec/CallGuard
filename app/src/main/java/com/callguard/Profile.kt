package com.callguard

internal enum class Profile(val label: String, val prefix: String) {
    HOME("Casa", ""), WORK("Trabajo", "work_"), REST("Descanso", "rest_");
    companion object {
        fun read(name: String?) = entries.firstOrNull { it.name == name } ?: HOME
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
