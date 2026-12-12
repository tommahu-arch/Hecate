/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Adapted from Epicormick (https://github.com/tommahu-arch/Epicormick). */

package io.hecate.auth.sync

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** An account access: the API host of the account's region and an OAuth token. */
data class PCloudAccess(val host: String, val token: String) {
    fun serialize() = "$host\n$token"

    fun valid() = host in HOSTS && token.isNotEmpty() && token.all { it.isLetterOrDigit() || it in "-_.~" }

    // Never print the token
    override fun toString() = "PCloudAccess(host=$host)"

    companion object {
        /** United States and Europe. The token is never sent anywhere else. */
        val HOSTS = setOf("api.pcloud.com", "eapi.pcloud.com")

        fun parse(text: String): PCloudAccess? {
            val parts = text.split('\n')
            if (parts.size != 2) return null
            return PCloudAccess(parts[0], parts[1]).takeIf { it.valid() }
        }
    }
}

/**
 * OAuth implicit grant: the token comes back in the fragment of [redirectUri], which the app catches before
 * it is loaded. No client secret is involved.
 */
class PCloudAuth(private val clientId: String, private val redirectUri: String) {

    fun authorizeUrl(state: String): String =
        "https://my.pcloud.com/oauth2/authorize?client_id=${encode(clientId)}&response_type=token" +
            "&redirect_uri=${encode(redirectUri)}&state=${encode(state)}"

    fun isRedirect(uri: String): Boolean =
        uri == redirectUri || uri.startsWith("$redirectUri#") || uri.startsWith("$redirectUri?")

    sealed class Answer {
        class Granted(val access: PCloudAccess) : Answer()
        class Refused(val reason: String) : Answer()
    }

    /** What the redirect [uri] says, checked against the [state] sent. */
    fun answer(uri: String, state: String): Answer {
        val fragment = runCatching { URI(uri).rawFragment }.getOrNull() ?: uri.substringAfter('#', "")
        val fields = fragment.split('&').filter { '=' in it }
            .associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=')) }
        if (fields.isEmpty()) return Answer.Refused("pCloud did not give access")
        if (fields["state"] != state) return Answer.Refused("The pCloud answer did not match the request")
        val access = PCloudAccess(fields["hostname"].orEmpty(), fields["access_token"].orEmpty())
        return if (access.valid()) Answer.Granted(access) else Answer.Refused("Unexpected answer from pCloud")
    }

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault("")
}
