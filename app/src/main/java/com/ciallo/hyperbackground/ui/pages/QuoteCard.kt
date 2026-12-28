package com.ciallo.hyperbackground.ui.pages

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.background.config.ConfigManager
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun QuoteCard(activity: MainActivity) {
    var refresh by rememberSaveable { mutableIntStateOf(0) }
    var sayingText by remember { mutableStateOf(activity.getString(R.string.saying_loading)) }
    val config = ConfigManager.get(activity)
    val api = config.getString(BackgroundContract.UI_SAYING_API, DEFAULT_API) ?: DEFAULT_API
    val key = config.getString(BackgroundContract.UI_SAYING_KEY, DEFAULT_KEY) ?: DEFAULT_KEY
    LaunchedEffect(api, key, refresh) {
        sayingText = runCatching { fetchSaying(api, key) }.getOrElse { activity.getString(R.string.saying_failed) }
    }

    AppCard(
        modifier = Modifier.fillMaxWidth(),
        pressFeedbackType = PressFeedbackType.Tilt,
        onClick = { refresh++ },
    ) {
        // The glass press-feedback layer measures its child independently. Keep the
        // actual content width equal to the card width even for a very short quote.
        Text(
            text = sayingText,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            fontSize = 14.sp,
        )
    }
}

private suspend fun fetchSaying(api: String, key: String): String = withContext(Dispatchers.IO) {
    val connection = URL(api.trim()).openConnection() as HttpURLConnection
    connection.connectTimeout = 6000
    connection.readTimeout = 6000
    try {
        require(connection.responseCode in 200..299)
        val body = connection.inputStream.bufferedReader().use { it.readText() }.trim()
        if (key.isBlank()) return@withContext body.trim('"').take(240)
        var current: Any = JSONObject(body)
        key.split('.').filter(String::isNotBlank).forEach { part ->
            current = (current as JSONObject).get(part)
        }
        current.toString().take(240)
    } finally {
        connection.disconnect()
    }
}

private const val DEFAULT_API = "https://uapis.cn/api/v1/saying"
private const val DEFAULT_KEY = "text"
