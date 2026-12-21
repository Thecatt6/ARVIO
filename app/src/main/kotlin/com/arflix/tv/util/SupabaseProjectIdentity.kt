package com.arflix.tv.util

import java.security.MessageDigest

/** Different project origins must not share persisted access or refresh tokens. */
internal fun supabaseAuthStoreName(personalProject: Boolean, projectUrl: String): String {
    if (!personalProject) return "auth_prefs"
    val hash = MessageDigest.getInstance("SHA-256")
        .digest(projectUrl.trim().trimEnd('/').toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return "auth_prefs_${hash.take(32)}"
}
