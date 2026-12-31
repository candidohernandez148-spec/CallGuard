package com.callguard.domain.settings

import java.util.Base64

internal data class Profile(val name: String, val label: String, val prefix: String) {
    companion object {
        val HOME = Profile("HOME", "Casa", "")
        val WORK = Profile("WORK", "Trabajo", "work_")
        val REST = Profile("REST", "Descanso", "rest_")
        val entries = listOf(HOME, WORK, REST)

        fun custom(label: String): Profile {
            require(label.isNotBlank() && label.length <= 32 && label.none(Char::isISOControl))
            val id = "custom_" + Base64.getUrlEncoder().withoutPadding().encodeToString(label.toByteArray())
            return Profile(id, label, id + "_")
        }
        fun valueOf(name: String): Profile = entries.find { it.name == name } ?: run {
            require(name.startsWith("custom_") && name.length <= 180)
            custom(String(Base64.getUrlDecoder().decode(name.removePrefix("custom_")), Charsets.UTF_8))
                .also { require(it.name == name) }
        }
        fun read(name: String?) = runCatching { valueOf(name.orEmpty()) }.getOrDefault(HOME)
    }
}
