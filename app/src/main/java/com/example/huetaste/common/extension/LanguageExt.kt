package com.example.huetaste.common.extension

import com.base.data.Prefs

const val VIETNAMESE_LANGUAGE_CODE = "vi"
const val ENGLISH_LANGUAGE_CODE = "en"

fun Prefs.appLanguageCode(): String =
    if (language.isSet && language.get() == ENGLISH_LANGUAGE_CODE) {
        ENGLISH_LANGUAGE_CODE
    } else {
        VIETNAMESE_LANGUAGE_CODE
    }
