package com.example.huetaste.common.ui.gallery

import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import androidx.recyclerview.widget.DiffUtil
import com.base.common.base.LsListAdapter
import com.base.common.extension.clicks
import com.example.huetaste.R
import com.example.huetaste.common.extension.loadWithShimmer
import com.example.huetaste.databinding.ItemGalleryPageBinding
import com.example.huetaste.domain.model.GalleryImage

/**
 * One page per photo in a hero carousel; tapping a page asks the screen to open the viewer. While a page is held,
 * [pressTarget] (the card around the carousel) shrinks instead of the photo alone, so the card's rounded frame
 * and the photo move together and no rectangular photo edge shows inside the card.
 */
class GalleryPagerAdapter(
    private val pressTarget: () -> View?,
    private val onImageClick: (position: Int) -> Unit,
    /** A photo failed to load, thumbnail included. */
    private val onImageBroken: (url: String) -> Unit,
    /** The broken photo has left the list; the screen refreshes its counter and empty state. */
    private val onImageRemoved: () -> Unit,
) : LsListAdapter<GalleryImage, ItemGalleryPageBinding>(DiffCallback, ItemGalleryPageBinding::inflate) {
    private val brokenUrls = mutableSetOf<String>()
    // Photos whose original link failed and now show the smaller copy.
    private val thumbnailUrls = mutableSetOf<String>()

    /** The address each page is really showing, for the full-screen viewer. */
    val shownUrls: List<String> get() = currentList.map(::sourceOf)

    /** Like [submitList], leaving out the photos already found broken. */
    fun submitImages(images: List<GalleryImage>, onCommitted: () -> Unit) {
        submitList(images.filterNot { it.url in brokenUrls }, onCommitted)
    }

    override fun bindItem(item: GalleryImage, binding: ItemGalleryPageBinding, position: Int) {
        binding.galleryImage.contentDescription = binding.root.context
            .getString(R.string.dish_image_page_description, position + 1, itemCount)
        load(binding.galleryImage, item)
        // Looked up on click: removing a broken photo shifts the positions of the pages already bound.
        binding.root.clicks(withAnim = false) { onImageClick(currentList.indexOf(item).coerceAtLeast(0)) }
        binding.root.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> animatePress(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animatePress(false)
            }
            false
        }
    }

    private fun sourceOf(item: GalleryImage) =
        item.thumbnailUrl?.takeIf { item.url in thumbnailUrls } ?: item.url

    private fun load(view: ImageView, item: GalleryImage) {
        val source = sourceOf(item)
        val startedAt = SystemClock.elapsedRealtime()
        fun took() = SystemClock.elapsedRealtime() - startedAt
        view.loadWithShimmer(source) {
            crossfade(true)
            // The viewer reuses this bitmap as its placeholder while the full-size image loads.
            memoryCacheKey(source)
            // A broken photo is removed, so no default picture is shown for it.
            error(0)
            listener(
                onStart = { Log.d(LOG_TAG, "start   $source") },
                onCancel = { Log.w(LOG_TAG, "cancel  after ${took()}ms $source") },
                onSuccess = { _, result -> Log.d(LOG_TAG, "success ${took()}ms ${result.dataSource} $source") },
                onError = { _, result ->
                    Log.e(LOG_TAG, "error   after ${took()}ms $source", result.throwable)
                    // Links to other sites can die after they were collected; the smaller copy usually still loads.
                    val thumbnail = item.thumbnailUrl
                    if (thumbnail != null && thumbnail != source) {
                        thumbnailUrls += item.url
                        load(view, item)
                    } else {
                        remove(item.url)
                    }
                },
            )
        }
    }

    private fun remove(url: String) {
        if (!brokenUrls.add(url)) return
        onImageBroken(url)
        submitList(currentList.filterNot { it.url in brokenUrls }) { onImageRemoved() }
    }

    private fun animatePress(pressed: Boolean) {
        pressTarget()?.animate()
            ?.scaleX(if (pressed) PRESSED_SCALE else 1f)
            ?.scaleY(if (pressed) PRESSED_SCALE else 1f)
            ?.setDuration(if (pressed) PRESS_MS else RELEASE_MS)
            ?.setInterpolator(DecelerateInterpolator())
            ?.start()
    }

    private companion object {
        // Temporary: logcat filter for finding why a photo loads forever; remove once solved.
        const val LOG_TAG = "HueImage"
        const val PRESSED_SCALE = 0.97f
        const val PRESS_MS = 100L
        const val RELEASE_MS = 150L
    }

    private object DiffCallback : DiffUtil.ItemCallback<GalleryImage>() {
        override fun areItemsTheSame(oldItem: GalleryImage, newItem: GalleryImage) = oldItem.url == newItem.url
        override fun areContentsTheSame(oldItem: GalleryImage, newItem: GalleryImage) = oldItem == newItem
    }
}
