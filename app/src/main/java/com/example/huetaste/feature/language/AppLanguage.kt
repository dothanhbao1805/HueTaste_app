package com.example.huetaste.feature.language

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.example.huetaste.R
import com.example.huetaste.common.extension.ENGLISH_LANGUAGE_CODE
import com.example.huetaste.common.extension.VIETNAMESE_LANGUAGE_CODE

/** The languages the app can be switched to; [languageCode] is the BCP 47 tag given to the app locale. */
enum class AppLanguage(
    @param:StringRes val titleRes: Int,
    @param:DrawableRes val flagRes: Int,
    val languageCode: String,
) {
    VIETNAMESE(R.string.language_vietnamese, R.drawable.ic_vietnam, VIETNAMESE_LANGUAGE_CODE),
    ENGLISH(R.string.language_english, R.drawable.ic_england, ENGLISH_LANGUAGE_CODE);

    companion object {
        /** The app is written in Vietnamese, so an unknown code falls back to it. */
        fun fromCode(code: String?): AppLanguage = entries.firstOrNull { it.languageCode == code } ?: VIETNAMESE
    }
}
