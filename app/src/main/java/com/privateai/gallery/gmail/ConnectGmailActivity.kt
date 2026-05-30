package com.privateai.gallery.gmail

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dagger.hilt.android.AndroidEntryPoint
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject

/**
 * Hosts the AppAuth OAuth flow. Launched by Settings → "Connect Gmail".
 *
 * Flow:
 *  1. onCreate builds an AuthorizationRequest and launches Custom Tabs.
 *  2. User signs in / consents in the browser tab.
 *  3. Google redirects to our reversed-client-id scheme → AppAuth's
 *     RedirectUriReceiverActivity → back to this activity's launcher.
 *  4. We exchange the code for tokens, fetch the email, save via [GmailAuth],
 *     finish.
 */
@AndroidEntryPoint
class ConnectGmailActivity : ComponentActivity() {

    @Inject lateinit var auth: GmailAuth
    @Inject lateinit var config: GmailConfig

    private lateinit var authService: AuthorizationService

    private val authLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (data == null) {
            toast("Sign-in cancelled")
            finish(); return@registerForActivityResult
        }
        val resp = AuthorizationResponse.fromIntent(data)
        val err = AuthorizationException.fromIntent(data)
        if (resp == null) {
            Log.w(TAG, "Auth failed", err)
            toast("Sign-in failed: ${err?.errorDescription ?: "no response"}")
            finish(); return@registerForActivityResult
        }
        exchangeCode(resp)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Block sign-in if the user hasn't configured their Client ID yet —
        // AppAuth would throw a cryptic IllegalArgumentException otherwise.
        val clientId = config.clientId.value
        if (clientId.isEmpty()) {
            toast("Paste your OAuth Client ID in Settings → Gmail first.")
            finish(); return
        }

        // Wrap the whole AppAuth setup so a missing browser, busted PKCE init,
        // or odd device state degrades to a toast rather than a process crash.
        try {
            authService = AuthorizationService(this)

            val serviceConfig = AuthorizationServiceConfiguration(
                Uri.parse(GmailConfig.AUTH_ENDPOINT),
                Uri.parse(GmailConfig.TOKEN_ENDPOINT),
            )
            val request = AuthorizationRequest.Builder(
                serviceConfig,
                clientId,
                ResponseTypeValues.CODE,
                Uri.parse(GmailConfig.REDIRECT_URI),
            )
                .setScopes(GmailConfig.SCOPES)
                // `prompt` is a reserved OAuth parameter in AppAuth — it has its
                // own setter; passing it via setAdditionalParameters throws
                // IllegalArgumentException. access_type=offline (Google-specific)
                // is fine as an additional param.
                .setPrompt("consent")
                .setAdditionalParameters(mapOf("access_type" to "offline"))
                .build()

            val intent = authService.getAuthorizationRequestIntent(request)
            authLauncher.launch(intent)
        } catch (t: Throwable) {
            Log.e(TAG, "AppAuth setup failed", t)
            toast("Can't start sign-in: ${t.javaClass.simpleName} — ${t.message}")
            finish()
        }
    }

    private fun exchangeCode(resp: AuthorizationResponse) {
        // PKCE code verifier + redirect + client_id → access_token + refresh_token.
        authService.performTokenRequest(resp.createTokenExchangeRequest()) { tokenResp, ex ->
            if (tokenResp == null) {
                Log.w(TAG, "Token exchange failed", ex)
                toast("Token exchange failed")
                finish(); return@performTokenRequest
            }
            val access = tokenResp.accessToken ?: ""
            val refresh = tokenResp.refreshToken
            val expiresIn = tokenResp.accessTokenExpirationTime?.let {
                (it - System.currentTimeMillis()) / 1000
            } ?: 3600L
            if (access.isEmpty()) {
                toast("No access token returned")
                finish(); return@performTokenRequest
            }
            // Fetch the user's email so we can show "Connected as ..." in
            // Settings. Off-main-thread because it's network I/O.
            Thread {
                val email = fetchEmail(access)
                runOnUiThread {
                    auth.saveTokens(access, refresh, expiresIn, email)
                    toast(if (email != null) "Connected as $email" else "Connected")
                    setResult(Activity.RESULT_OK)
                    finish()
                }
            }.start()
        }
    }

    private fun fetchEmail(accessToken: String): String? {
        val conn = (URL("https://openidconnect.googleapis.com/v1/userinfo").openConnection() as HttpURLConnection).apply {
            setRequestProperty("Authorization", "Bearer $accessToken")
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) return null
            val text = conn.inputStream.bufferedReader().use(BufferedReader::readText)
            JSONObject(text).optString("email").takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.w(TAG, "userinfo fetch failed", e)
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (this::authService.isInitialized) authService.dispose()
    }

    private companion object {
        const val TAG = "ConnectGmailActivity"
    }
}
