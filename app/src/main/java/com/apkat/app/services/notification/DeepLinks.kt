package com.apkat.app.services.notification

import android.content.Intent
import android.net.Uri
import com.apkat.app.domain.models.Contract

/** In-app deep links: apkat://open/<section> and apkat://command/<commandId>. */
sealed interface DeepLink {
    data class Open(val section: Section) : DeepLink
    data class CommandLink(val commandId: String) : DeepLink

    enum class Section(val path: String) {
        HOME("home"), SETTINGS("settings"), PERMISSIONS("permissions"), DATA_SHARING("data_sharing"),
        DEVICE_INFO("device_info"), SYNC("sync"), ACTIVITY("activity"), APP_INFO("app_info"), UPDATE("update"),
    }

    companion object {
        const val SCHEME = "apkat"

        fun uriFor(section: Section): Uri = Uri.parse("$SCHEME://open/${section.path}")
        fun uriForCommand(commandId: String): Uri = Uri.parse("$SCHEME://command/$commandId")

        /** Parses and validates a link; anything unexpected is ignored. */
        fun parse(intent: Intent?): DeepLink? {
            val uri = intent?.data ?: return null
            if (uri.scheme != SCHEME) return null
            val segment = uri.pathSegments.firstOrNull() ?: return null
            return when (uri.host) {
                "open" -> Section.entries.firstOrNull { it.path == segment }?.let { Open(it) }
                "command" -> segment.takeIf { Contract.PUSH_KEY_PATTERN.matches(it) }?.let { CommandLink(it) }
                else -> null
            }
        }
    }
}
