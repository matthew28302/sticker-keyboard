package org.json

/**
 * Stub tối thiểu org.json cho harness JVM thật: KlipyClient
 * dùng JSONObject(String)/optJSONArray/optJSONObject/optString
 * và JSONArray.length/optJSONObject trong parseResults (đường
 * search thật chạy org.json của Android). Harness R2 gọi thẳng
 * prepareForSend nên stub chỉ cần đủ chữ ký biên dịch.
 */
class JSONObject {
    constructor()
    constructor(@Suppress("UNUSED_PARAMETER") source: String)

    fun optJSONArray(@Suppress("UNUSED_PARAMETER") name: String): JSONArray? =
        null

    fun optJSONObject(@Suppress("UNUSED_PARAMETER") name: String): JSONObject? =
        null

    fun optString(
        @Suppress("UNUSED_PARAMETER") name: String,
        fallback: String = "",
    ): String = fallback
}

class JSONArray {
    fun length(): Int = 0

    fun optJSONObject(@Suppress("UNUSED_PARAMETER") index: Int): JSONObject? =
        null
}
