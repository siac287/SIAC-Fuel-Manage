package com.siac.fuel

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.io.File

private const val HOME_URL = "https://siacwastemanagement.com/fuel/"
private const val HOME_HOST = "siacwastemanagement.com"

private val SiacBlue = Color(0xFF17357D)
private val SiacOrange = Color(0xFFEE7B1B)

private class ChooserState {
    var callback: ValueCallback<Array<Uri>>? = null
    var cameraUri: Uri? = null
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val blue = 0xFF17357D.toInt()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(blue),
            navigationBarStyle = SystemBarStyle.dark(blue)
        )
        setContent { SiacFuelApp() }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SiacFuelApp() {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val chooser = remember { ChooserState() }

    var webView by remember { mutableStateOf<WebView?>(null) }
    var offline by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var canGoBack by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    val chooserLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        chooser.callback?.let { cb ->
            var uris: Array<Uri>? = null
            if (result.resultCode == Activity.RESULT_OK) {
                val data = result.data
                uris = if (data != null && (data.data != null || data.clipData != null)) {
                    WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
                } else {
                    chooser.cameraUri?.let { arrayOf(it) }
                }
            }
            cb.onReceiveValue(uris)
        }
        chooser.callback = null
    }

    fun has(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun requestPerms() {
        val need = listOf(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ).filter { !has(it) }
        if (need.isNotEmpty()) permissionLauncher.launch(need.toTypedArray())
    }

    LaunchedEffect(Unit) { requestPerms() }

    DisposableEffect(Unit) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webView?.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    CookieManager.getInstance().flush()
                    webView?.onPause()
                }
                else -> Unit
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            webView?.destroy()
        }
    }

    BackHandler(enabled = canGoBack && !offline) { webView?.goBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SiacBlue)
            .systemBarsPadding()
            .imePadding()
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.setGeolocationEnabled(true)
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    settings.allowFileAccess = false
                    settings.allowContentAccess = true

                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val uri = request?.url ?: return false
                            val scheme = uri.scheme.orEmpty()
                            val host = uri.host.orEmpty()
                            val internal = (scheme == "http" || scheme == "https") &&
                                (host == HOME_HOST || host.endsWith(".$HOME_HOST"))
                            if (internal) return false
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            } catch (_: ActivityNotFoundException) {
                            }
                            return true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            loading = false
                            CookieManager.getInstance().flush()
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            if (request?.isForMainFrame == true) {
                                offline = true
                                loading = false
                            }
                        }

                        override fun doUpdateVisitedHistory(
                            view: WebView?,
                            url: String?,
                            isReload: Boolean
                        ) {
                            canGoBack = view?.canGoBack() == true
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onGeolocationPermissionsShowPrompt(
                            origin: String?,
                            callback: GeolocationPermissions.Callback?
                        ) {
                            val granted = has(Manifest.permission.ACCESS_FINE_LOCATION) ||
                                has(Manifest.permission.ACCESS_COARSE_LOCATION)
                            callback?.invoke(origin, granted, false)
                            if (!granted) requestPerms()
                        }

                        override fun onShowFileChooser(
                            webView: WebView?,
                            filePathCallback: ValueCallback<Array<Uri>>?,
                            fileChooserParams: FileChooserParams?
                        ): Boolean {
                            if (filePathCallback == null || fileChooserParams == null) return false
                            chooser.callback?.onReceiveValue(null)
                            chooser.callback = filePathCallback
                            chooser.cameraUri = null

                            if (!has(Manifest.permission.CAMERA)) {
                                requestPerms()
                                filePathCallback.onReceiveValue(null)
                                chooser.callback = null
                                Toast.makeText(
                                    context,
                                    "Camera ki permission Allow karein, phir dobara try karein",
                                    Toast.LENGTH_LONG
                                ).show()
                                return true
                            }

                            val cameraIntent = createCameraIntent(context, chooser)
                            val launchIntent: Intent =
                                if (fileChooserParams.isCaptureEnabled && cameraIntent != null) {
                                    cameraIntent
                                } else {
                                    Intent.createChooser(fileChooserParams.createIntent(), "Select").apply {
                                        if (cameraIntent != null) {
                                            putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(cameraIntent))
                                        }
                                    }
                                }
                            return try {
                                chooserLauncher.launch(launchIntent)
                                true
                            } catch (e: Exception) {
                                chooser.callback?.onReceiveValue(null)
                                chooser.callback = null
                                false
                            }
                        }
                    }

                    webView = this
                    loadUrl(HOME_URL)
                }
            }
        )

        if (loading && !offline) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White
            )
        }

        if (offline) {
            OfflineScreen(
                onRetry = {
                    offline = false
                    loading = true
                    webView?.loadUrl(HOME_URL)
                }
            )
        }
    }
}

@Composable
private fun OfflineScreen(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiacBlue)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Internet nahi hai",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Server se connect nahi ho saka.\nInternet check kar ke dobara try karein.",
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(22.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = SiacOrange)
        ) {
            Text("Retry", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

private fun createCameraIntent(context: Context, chooser: ChooserState): Intent? {
    return try {
        val file = File.createTempFile("photo_", ".jpg", context.cacheDir)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        chooser.cameraUri = uri
        Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            clipData = ClipData.newRawUri("photo", uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } catch (e: Exception) {
        chooser.cameraUri = null
        null
    }
}
