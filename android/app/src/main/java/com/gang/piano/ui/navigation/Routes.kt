package com.gang.piano.ui.navigation

import java.net.URLDecoder
import java.net.URLEncoder

/** 路由常量与参数编码。 */
object Routes {
    const val LIBRARY = "library"
    const val DETAIL = "detail/{scoreId}"
    const val SCORE = "score/{scoreId}"
    const val PRACTICE = "practice/{scoreId}"
    const val SETTINGS = "settings"
    const val PLAYER = "player"

    fun detail(scoreId: String): String = "detail/${encode(scoreId)}"

    fun score(scoreId: String): String = "score/${encode(scoreId)}"

    fun practice(scoreId: String): String = "practice/${encode(scoreId)}"

    fun decodeScoreId(encoded: String): String = URLDecoder.decode(encoded, "UTF-8")

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

/** 深链 scheme。 */
const val DEEP_LINK_BASE = "gangpiano://"
