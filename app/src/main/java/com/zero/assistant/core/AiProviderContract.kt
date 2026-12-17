package com.zero.assistant.core

import java.net.URI

object AiProviderContract {
    fun validHttpsEndpoint(value: String): Boolean {
        val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() &&
            (uri.port == -1 || uri.port in 1..65_535) &&
            uri.userInfo == null &&
            uri.fragment == null
    }
}