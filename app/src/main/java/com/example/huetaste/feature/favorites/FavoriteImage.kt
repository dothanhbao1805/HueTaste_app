package com.example.huetaste.feature.favorites

import android.widget.ImageView
import coil.load
import com.example.huetaste.R

/** Keeps scrolling cards static while Coil loads their photos. */
internal fun ImageView.loadFavoriteImage(url: String?) {
    load(url) {
        placeholder(R.drawable.bg_home_image_placeholder)
        error(R.drawable.ic_food_placeholder)
        fallback(R.drawable.ic_food_placeholder)
    }
}
