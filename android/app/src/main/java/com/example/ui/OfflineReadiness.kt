package com.example.ui

internal data class OfflineReadiness(
    val recognizerInstalled: Boolean,
    val recognizerCompatible: Boolean,
    val requiredPacks: Set<String>,
    val installedPacks: Set<String>,
    val checking: Boolean
) {
    val missingPacks get() = requiredPacks - installedPacks
    val ready get() = !checking && recognizerInstalled && recognizerCompatible && missingPacks.isEmpty()
    val speechStatus get() = when {
        !recognizerInstalled -> "语音识别：未下载"
        !recognizerCompatible -> "语音识别：已安装，但不支持当前方向"
        else -> "语音识别：已安装"
    }
    val packStatus get() = if (missingPacks.isEmpty()) "翻译语言包：已就绪"
        else missingPacks.joinToString("、") { packLanguageName(it, true) } + "翻译包：未下载"

    val blockedReason get() = when {
        checking -> "正在检查离线组件，请稍候再点开始。"
        !recognizerInstalled -> "语音识别模型未下载。点下方「准备」即可。"
        !recognizerCompatible -> "当前识别模型不支持所选原声。点下方「准备」可换用支持的模型。"
        missingPacks.isNotEmpty() -> packStatus + "。点下方「准备」即可。"
        else -> null
    }
}

internal fun packLanguageName(code: String, chinese: Boolean): String = when (code) {
    "en" -> if (chinese) "英语" else "English"
    "zh" -> if (chinese) "中文" else "Chinese"
    "af" -> if (chinese) "南非荷兰语" else "Afrikaans"
    else -> code
}
