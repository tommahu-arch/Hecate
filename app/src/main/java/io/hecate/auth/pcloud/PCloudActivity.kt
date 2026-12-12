package io.hecate.auth.pcloud

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.MenuItem
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.appcompat.widget.Toolbar
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import io.hecate.auth.BuildConfig
import io.hecate.auth.R
import io.hecate.auth.activities.stylish.StylishActivity
import io.hecate.auth.sync.PCloudAccess
import io.hecate.auth.sync.PCloudAuth
import io.hecate.auth.sync.PCloudStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.SecureRandom

/** Signs in to pCloud and shows what the account access can reach. */
@RequiresApi(Build.VERSION_CODES.N)
class PCloudActivity : StylishActivity() {

    private val auth = PCloudAuth(BuildConfig.PCLOUD_CLIENT_ID, BuildConfig.PCLOUD_REDIRECT_URI)
    private lateinit var tokenStore: PCloudTokenStore
    private lateinit var status: TextView
    private lateinit var button: Button
    private var webView: WebView? = null
    private var state = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_pcloud)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        toolbar.title = getString(R.string.pcloud)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        tokenStore = PCloudTokenStore(this)
        status = findViewById(R.id.pcloud_status)
        button = findViewById(R.id.pcloud_button)
        show(tokenStore.load())
    }

    private fun show(access: PCloudAccess?) {
        closeSignIn()
        if (access == null) {
            status.setText(R.string.pcloud_signed_out)
            button.setText(R.string.pcloud_sign_in)
            button.setOnClickListener { signIn() }
        } else {
            status.setText(R.string.pcloud_loading)
            button.setText(R.string.pcloud_sign_out)
            button.setOnClickListener {
                // Only forgets the token here, it stays valid until revoked in the pCloud account
                tokenStore.clear()
                PCloudDocumentsProvider.forget(this)
                PCloudDocumentsProvider.rootsChanged(this)
                show(null)
            }
            list(access)
        }
    }

    private fun list(access: PCloudAccess) {
        lifecycleScope.launch {
            val text = try {
                val entries = withContext(Dispatchers.IO) {
                    val store = PCloudStore(access)
                    store.list(PCloudDocumentsProvider.vaultFolder(store))
                }
                if (entries.isEmpty()) getString(R.string.pcloud_empty)
                else entries.joinToString("\n") { if (it.isFolder) "${it.name}/" else it.name }
            } catch (e: IOException) {
                e.localizedMessage ?: e.javaClass.simpleName
            }
            // Signed out in the meantime
            if (tokenStore.load() != null) status.text = text
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun signIn() {
        state = ByteArray(18).also { SecureRandom().nextBytes(it) }
            .let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }
        webView = findViewById<WebView>(R.id.pcloud_web).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url.toString()
                    if (request.isForMainFrame && auth.isRedirect(url)) {
                        finishSignIn(url)
                        return true
                    }
                    // Nothing but HTTPS, and no jumps to other apps
                    return request.url.scheme != "https"
                }
            }
            isVisible = true
            loadUrl(auth.authorizeUrl(state))
        }
    }

    private fun finishSignIn(url: String) {
        when (val answer = auth.answer(url, state)) {
            is PCloudAuth.Answer.Granted -> {
                tokenStore.save(answer.access)
                PCloudDocumentsProvider.rootsChanged(this)
                show(answer.access)
            }
            is PCloudAuth.Answer.Refused -> {
                closeSignIn()
                status.text = answer.reason
            }
        }
    }

    /** Drops the page along with its cookies, so no web session outlives the sign in. */
    private fun closeSignIn() {
        webView?.let {
            it.stopLoading()
            it.loadUrl("about:blank")
            it.clearCache(true)
            it.clearHistory()
            it.visibility = View.GONE
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        }
        webView = null
    }

    override fun onDestroy() {
        closeSignIn()
        super.onDestroy()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) finish()
        return super.onOptionsItemSelected(item)
    }

    companion object {
        fun isAvailable() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                && BuildConfig.PCLOUD_CLIENT_ID.isNotEmpty()

        fun launch(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.startActivity(Intent(context, PCloudActivity::class.java))
            }
        }
    }
}
