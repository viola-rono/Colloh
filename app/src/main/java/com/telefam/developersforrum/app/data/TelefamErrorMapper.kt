package com.telefam.developersforrum.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.telefam.developersforrum.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

sealed class TelefamOutcome<out T> {
    data class Success<T>(val data: T) : TelefamOutcome<T>()
    data class RateLimited(val retryAfterSeconds: Long) : TelefamOutcome<Nothing>()
    data object StepUpPhoneRequired : TelefamOutcome<Nothing>()
    data object NoInternet : TelefamOutcome<Nothing>()
    data object MaskedError : TelefamOutcome<Nothing>()
}

enum class ReachabilityStatus {
    SERVER_REACHABLE,
    SERVER_ERROR_ONLINE,
    NO_INTERNET
}

object TelefamErrorMapper {

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    fun isNetworkReachable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun hasValidatedInternet(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Never hardcodes "No internet": actively probes the backend /v1/health endpoint in background
     * before deciding whether connectivity is absent vs server unavailable.
     */
    suspend fun verifyServerReachability(
        context: Context,
        client: OkHttpClient = probeClient,
        baseUrl: String = BuildConfig.TELEFAM_API_BASE_URL.trimEnd('/')
    ): ReachabilityStatus = withContext(Dispatchers.IO) {
        if (!isNetworkReachable(context)) {
            return@withContext ReachabilityStatus.NO_INTERNET
        }
        try {
            val req = Request.Builder().url("$baseUrl/v1/health").get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful || resp.code in 400..599) {
                    ReachabilityStatus.SERVER_REACHABLE
                } else {
                    ReachabilityStatus.SERVER_ERROR_ONLINE
                }
            }
        } catch (t: Throwable) {
            when {
                !isNetworkReachable(context) -> ReachabilityStatus.NO_INTERNET
                hasValidatedInternet(context) -> ReachabilityStatus.SERVER_ERROR_ONLINE
                t is UnknownHostException || t is ConnectException || t is NoRouteToHostException -> ReachabilityStatus.NO_INTERNET
                else -> ReachabilityStatus.SERVER_ERROR_ONLINE
            }
        }
    }

    suspend fun classifyNetworkExceptionVerified(
        context: Context,
        error: Throwable,
        client: OkHttpClient = probeClient
    ): TelefamOutcome<Nothing> {
        val status = verifyServerReachability(context, client)
        return when (status) {
            ReachabilityStatus.NO_INTERNET -> TelefamOutcome.NoInternet
            ReachabilityStatus.SERVER_REACHABLE, ReachabilityStatus.SERVER_ERROR_ONLINE -> TelefamOutcome.MaskedError
        }
    }

    fun classifyNetworkException(context: Context, error: Throwable): TelefamOutcome<Nothing> {
        val networkDown = !isNetworkReachable(context)
        val validatedUp = hasValidatedInternet(context)
        val unreachableCause = error is UnknownHostException ||
            error is ConnectException ||
            error is NoRouteToHostException ||
            (error is SocketTimeoutException && networkDown) ||
            (error is IOException && networkDown)
        return if (networkDown || (unreachableCause && !validatedUp)) {
            TelefamOutcome.NoInternet
        } else {
            TelefamOutcome.MaskedError
        }
    }
}

class ServerReachabilityMonitor(private val context: Context) {
    private val _isOnline = MutableStateFlow(TelefamErrorMapper.isNetworkReachable(context))
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _serverReachable = MutableStateFlow(true)
    val serverReachable: StateFlow<Boolean> = _serverReachable.asStateFlow()

    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start(onBecameAvailable: () -> Unit) {
        if (callback != null) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _isOnline.value = true
                onBecameAvailable()
            }

            override fun onLost(network: Network) {
                _isOnline.value = TelefamErrorMapper.isNetworkReachable(context)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                _isOnline.value = hasInternet
                if (hasInternet) onBecameAvailable()
            }
        }
        callback = cb
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(req, cb) }
    }

    suspend fun probeNow(): ReachabilityStatus {
        val status = TelefamErrorMapper.verifyServerReachability(context)
        _isOnline.value = status != ReachabilityStatus.NO_INTERNET
        _serverReachable.value = status == ReachabilityStatus.SERVER_REACHABLE
        return status
    }

    fun stop() {
        val cb = callback ?: return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
        callback = null
    }
}
