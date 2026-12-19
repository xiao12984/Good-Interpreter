package com.example.ui

import com.example.asr.AsrModelConfig

internal fun catalogDescription(model: AsrModelConfig, zh: Boolean): String {
    if (!zh) return model.description
    return when (model.id) {
        "zipformer_multilingual_universal" -> "一个流式模型，可识别八种语言并自动切换，包含日语。鹏城实验室 Starling，2025 年。"
        "xasr_zh_en" -> "实时识别中文和英语，支持中英混说和标点。2026 年。"
        "zipformer_ko" -> "用 KsponSpeech 韩语会话训练，适合实时韩语语音识别。2024 年。"
        "vosk_ru" -> "Vosk 俄语流式识别模型，使用全精度参数。2025 年。"
        "zipformer_bn" -> "基于 Vosk 的孟加拉语流式识别模型。2026 年。"
        "sensevoice" -> "阿里巴巴 SenseVoice Small，支持中、英、日、韩及粤语语音识别，可添加标点。2024 年。"
        "parakeet_v3" -> "NVIDIA Parakeet TDT，支持 25 种欧洲语言和标点。模型较大，适合性能较好的手机。2025 年。"
        "gigaam_ru" -> "Sber GigaAM v3 俄语识别，支持标点。2025 年。"
        "whisper_base" -> "OpenAI Whisper Base，可分段识别南非荷兰语。请在首页手动选原声语言；速度取决于手机。"
        "whisper_small" -> "OpenAI Whisper Small，通常更准但明显更慢，字幕可能滞后。建议先试 Whisper Base。"
        else -> when {
            model.id.startsWith("kroko_") -> "Kroko 开源流式识别模型，用真实语音训练，支持标点。2025 年。"
            model.id.startsWith("moonshine_") -> "Useful Sensors Moonshine v2 单语识别。模型轻量、速度快，支持标点。2026 年。"
            else -> "在手机上运行的离线语音识别模型。"
        }
    }
}

internal fun catalogLanguage(name: String, zh: Boolean): String = if (!zh) name else when (name) {
    "Japanese" -> "日语"; "Chinese" -> "中文"; "English" -> "英语"; "Russian" -> "俄语"; "Arabic" -> "阿拉伯语"
    "Thai" -> "泰语"; "Vietnamese" -> "越南语"; "Indonesian" -> "印尼语"; "Korean" -> "韩语"
    "Spanish" -> "西班牙语"; "French" -> "法语"; "German" -> "德语"; "Bengali" -> "孟加拉语"
    "Cantonese" -> "粤语"; "Italian" -> "意大利语"; "Portuguese" -> "葡萄牙语"; "Ukrainian" -> "乌克兰语"
    "Polish" -> "波兰语"; "Dutch" -> "荷兰语"; "and 15 more" -> "及另外 15 种语言"
    "99 languages, incl. Hindi, Tamil, Thai, Indonesian, Turkish" -> "99 种语言，包括南非荷兰语"
    "99 languages" -> "99 种语言"; else -> name
}

internal fun catalogTitle(model: AsrModelConfig, zh: Boolean): String = if (model.id == "xasr_zh_en" && !zh)
    "Chinese–English streaming (X-ASR)" else when {
    !zh -> model.name
    model.id == "zipformer_multilingual_universal" -> "多语流式（Zipformer）"
    model.id.startsWith("moonshine_") -> "Moonshine（${catalogLanguage(model.languages.first(), true)}）"
    model.id == "parakeet_v3" -> "Parakeet v3（欧洲语言）"
    model.id == "gigaam_ru" -> "GigaAM v3（俄语）"
    else -> catalogLanguage(model.name, true)
}
