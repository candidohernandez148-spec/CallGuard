package com.callguard.data

import android.content.SharedPreferences
import com.callguard.domain.settings.Profile
import com.callguard.domain.settings.WindowRule
import com.callguard.domain.settings.scheduledProfile
import java.time.LocalDateTime

internal fun SharedPreferences.profiles() = Profile.entries +
    getString("custom_profiles", "").orEmpty().lines().filter(String::isNotEmpty).sorted().map(Profile::read)

internal fun SharedPreferences.windows() = getString("windows", "").orEmpty().lines().filter(String::isNotEmpty)
    .mapNotNull { runCatching { WindowRule.parse(it) }.getOrNull() }

internal fun SharedPreferences.activeProfile(now: LocalDateTime = LocalDateTime.now()): Profile =
    windows().scheduledProfile(now) ?: Profile.read(getString("profile", null))
