package net.ruippeixotog.metaportalhome.core

import java.io.IOException
import kotlinx.serialization.json.JsonObject
import net.ruippeixotog.metaportalhome.core.assistant.tools.parameters
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/** A [service] refused a request, with an HTTP status [code]. */
internal class HttpProblem(service: String, val code: Int) : IOException("$service returned $code")

/** The text at [url]. Blocks. Throws an [HttpProblem] when it is refused. */
internal fun OkHttpClient.get(
    url: HttpUrl,
    service: String,
    vararg headers: Pair<String, String>,
): String {
    val request = Request.Builder().url(url)
    for ((name, value) in headers) request.header(name, value)
    return newCall(request.build()).execute().use {
        if (!it.isSuccessful) throw HttpProblem(service, it.code)
        it.body!!.string()
    }
}

internal fun HttpUrl.Builder.query(vararg parameters: Pair<String, String>) = apply {
    for ((name, value) in parameters) addQueryParameter(name, value)
}

/** A form without the fields that are null. */
internal fun form(vararg fields: Pair<String, String?>): FormBody =
    FormBody.Builder()
        .apply { for ((name, value) in fields) if (value != null) add(name, value) }
        .build()

internal fun JsonObject.toBody(): RequestBody =
    toString().toRequestBody("application/json".toMediaType())
