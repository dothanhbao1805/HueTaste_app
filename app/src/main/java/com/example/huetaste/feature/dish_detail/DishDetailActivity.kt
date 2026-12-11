package com.example.huetaste.feature.dish_detail

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.activity.viewModels
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.viewpager2.widget.ViewPager2
import com.base.common.base.LsActivity
import com.base.common.extension.clicks
import com.base.common.extension.makeToast
import com.example.huetaste.R
import com.example.huetaste.common.extension.googleMapsShareUrl
import com.example.huetaste.common.extension.loadWithShimmer
import com.example.huetaste.common.extension.openMap
import com.example.huetaste.common.extension.startAiChatWithDraft
import com.example.huetaste.common.extension.startDishDetailActivity
import com.example.huetaste.common.extension.startPlaceDetailActivity
import com.example.huetaste.common.ui.SharePreviewSheet
import com.example.huetaste.common.ui.gallery.GalleryPagerAdapter
import com.example.huetaste.common.ui.gallery.ImageViewerDialog
import com.example.huetaste.databinding.ActivityDishDetailBinding
import com.example.huetaste.databinding.ItemDishIngredientBinding
import com.example.huetaste.databinding.ItemDishNutrientBinding
import com.example.huetaste.databinding.ItemDishPillBinding
import com.example.huetaste.databinding.ItemDishPlaceBinding
import com.example.huetaste.databinding.ItemDishSimilarBinding
import com.example.huetaste.domain.model.DishNutrition
import com.example.huetaste.domain.model.ScanStatus
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

@AndroidEntryPoint
class DishDetailActivity : LsActivity<ActivityDishDetailBinding>(ActivityDishDetailBinding::inflate) {
    private val viewModel: DishDetailViewModel by viewModels()

    private var content: DishDetailContent? = null
    // Hero page to return to after recreation; applied once the gallery has been submitted.
    private var pendingHeroPage: Int? = null
    private val heroAdapter = GalleryPagerAdapter(
        pressTarget = { binding.heroCard },
        onImageClick = ::openImageViewer,
        onImageBroken = { viewModel.reportBrokenImage(it) },
        onImageRemoved = ::showHeroState,
    )
    private val heroPageCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) = showHeroCounter(position)
    }
    private val priceFormat = NumberFormat.getIntegerInstance(Locale("vi", "VN"))
    private val nutritionFormat by lazy {
        NumberFormat.getNumberInstance(resources.configuration.locales[0]).apply {
            maximumFractionDigits = 3
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        pendingHeroPage = savedInstanceState?.getInt(KEY_HERO_PAGE)
        // viewCreated() runs inside LsActivity.onCreate, so restored state must be read first.
        super.onCreate(savedInstanceState)
    }

    override fun viewCreated() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding.backButton.clicks { handleBackPressed() }
        binding.shareButton.clicks { shareDish() }
        binding.shareButton.isEnabled = false
        binding.retryButton.clicks { viewModel.load() }
        binding.aiChatButton.clicks { startAiChatWithDraft(binding.aiQuestion.text.toString()) }

        // The header and hero hearts show the same favorite state.
        showFavorite(favorite = false, enabled = false)
        binding.headerFavoriteButton.clicks { viewModel.toggleFavorite() }
        binding.heroFavoriteButton.clicks { viewModel.toggleFavorite() }

        binding.heroPager.adapter = heroAdapter
        binding.heroPager.registerOnPageChangeCallback(heroPageCallback)
        // The viewer reports the page it was closed on so the hero follows what the user last looked at.
        supportFragmentManager.setFragmentResultListener(ImageViewerDialog.RESULT_KEY, this) { _, result ->
            val page = result.getInt(ImageViewerDialog.RESULT_PAGE)
            if (page in 0 until heroAdapter.itemCount) binding.heroPager.setCurrentItem(page, false)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect(::render) }
                launch {
                    viewModel.favoriteEvents.collect(::showFavoriteEvent)
                }
            }
        }
    }

    private fun render(state: DishDetailUiState) {
        val loaded = state as? DishDetailUiState.Content
        showFavorite(
            favorite = loaded?.isFavorite == true,
            enabled = loaded != null && loaded.content.dishId != null && !loaded.isSavingFavorite,
        )
        binding.shareButton.isEnabled = state is DishDetailUiState.Content
        binding.stateOverlay.isVisible = state is DishDetailUiState.Loading || state is DishDetailUiState.Error
        binding.loadingIndicator.isVisible = state is DishDetailUiState.Loading
        binding.retryButton.isVisible = state is DishDetailUiState.Error
        when (state) {
            DishDetailUiState.Sample -> Unit
            DishDetailUiState.Loading -> binding.stateMessage.setText(R.string.dish_loading)
            is DishDetailUiState.Error -> binding.stateMessage.text =
                state.error.message?.takeIf { it.isNotBlank() } ?: getString(R.string.dish_load_error)
            is DishDetailUiState.Content -> if (content != state.content) showContent(state.content)
        }
    }

    private fun showContent(dish: DishDetailContent) {
        content = dish

        // Hero
        showHeroImages(dish)
        binding.heroBadge.isVisible = dish.categoryName != null
        binding.heroBadgeText.text = dish.categoryName
        binding.heroTagTime.isVisible = dish.mealTimes.isNotEmpty()
        binding.heroTagTimeText.text = dish.mealTimes.joinToString(", ")
        val firstTag = dish.tags.firstOrNull()
        binding.heroTagSpicy.isVisible = firstTag != null
        binding.heroTagSpicyText.text = firstTag
        binding.heroTagHeritage.isVisible = dish.isCatalogDish

        binding.statusBanner.isVisible = !dish.isCatalogDish
        binding.statusBannerText.setText(
            if (dish.scanStatus == ScanStatus.NOT_SAVED) R.string.dish_status_not_hue else R.string.dish_status_unverified,
        )

        // Show the original name alongside the translated name when they differ.
        val dishName = if (dish.name == dish.originalName || dish.originalName.isBlank()) {
            dish.name
        } else {
            getString(R.string.dish_detail_localized_name, dish.name, dish.originalName)
        }
        binding.dishNameText.text = dishName
        binding.authenticBadge.isVisible = dish.isCatalogDish
        binding.englishNameText.visibility = View.GONE
        val price = formatPrice(dish.priceFrom, dish.priceTo)
        binding.priceBox.isVisible = price != null
        binding.priceText.text = price
        showPills(dish.tags.drop(1))

        binding.storyCard.isVisible = !dish.description.isNullOrBlank()
        binding.storyText.text = dish.description
        binding.storyTipBox.visibility = View.GONE

        showIngredients(dish)
        showNutrition(dish.nutrition)
        showPlaces(dish)
        showSimilarDishes(dish)

        binding.aiCard.isVisible = dishName.isNotBlank()
        binding.aiQuestion.text = getString(R.string.dish_ai_body, dishName)
        val firstPlace = dish.places.firstOrNull()?.place
        binding.directionsButton.isVisible = firstPlace != null
        binding.directionsButton.clicks { firstPlace?.let { openMap(it) } }
        binding.viewMapButton.clicks { firstPlace?.let { openMap(it) } }
    }

    private fun showHeroImages(dish: DishDetailContent) {
        val images = dish.images
        Log.d("HueImage", "dish '${dish.name}': ${images.size} images, first=${images.firstOrNull()?.url}")
        // Every page loads right away, so broken photos leave the list before the user swipes to them.
        binding.heroPager.offscreenPageLimit = images.size.coerceAtLeast(1)
        binding.heroImage.contentDescription = dish.name
        heroAdapter.submitImages(images) {
            pendingHeroPage?.takeIf { it in 0 until heroAdapter.itemCount }
                ?.let { binding.heroPager.setCurrentItem(it, false) }
            pendingHeroPage = null
            showHeroState()
        }
    }

    private fun showHeroState() {
        val empty = heroAdapter.itemCount == 0
        // The sample photo only stays while the screen is opened without a dish.
        binding.heroPager.isVisible = !empty
        binding.heroImage.isVisible = empty
        if (empty) binding.heroImage.setImageDrawable(null)
        showHeroCounter(binding.heroPager.currentItem)
    }

    private fun showHeroCounter(position: Int) {
        val total = heroAdapter.itemCount
        binding.heroCounter.isVisible = total > 1
        binding.heroCounter.text = getString(R.string.dish_image_counter, minOf(position + 1, total), total)
    }

    private fun openImageViewer(position: Int) {
        val urls = heroAdapter.shownUrls
        if (urls.isNotEmpty()) ImageViewerDialog.show(supportFragmentManager, urls, position)
    }

    private fun showPills(tags: List<String>) {
        val container = binding.pillsContainer
        // Keep the Flow helper; replace the sample pills it arranged.
        for (index in container.childCount - 1 downTo 0) {
            val child = container.getChildAt(index)
            if (child.id != R.id.pillsFlow) container.removeViewAt(index)
        }
        val ids = tags.map { tag ->
            val pill = ItemDishPillBinding.inflate(layoutInflater, container, false).root
            pill.id = View.generateViewId()
            pill.text = tag
            container.addView(pill)
            pill.id
        }
        binding.pillsFlow.referencedIds = ids.toIntArray()
        container.isVisible = ids.isNotEmpty()
    }

    private fun showIngredients(dish: DishDetailContent) {
        binding.ingredientsCard.isVisible = dish.ingredients.isNotEmpty()
        binding.ingredientsList.removeAllViews()
        dish.ingredients.sortedByDescending { it.isMain }.forEach { ingredient ->
            val item = ItemDishIngredientBinding.inflate(layoutInflater, binding.ingredientsList, true)
            item.ingredientName.text = ingredient.name
            item.ingredientGroup.isVisible = !ingredient.group.isNullOrBlank()
            item.ingredientGroup.text = ingredient.group
            if (ingredient.isMain) {
                item.ingredientRole.setText(R.string.dish_role_main)
            } else {
                item.ingredientIcon.setImageResource(R.drawable.ic_eco)
                item.ingredientIcon.imageTintList = colorList(R.color.hue_on_surface_variant)
                item.ingredientIconBackground.backgroundTintList = colorList(R.color.hue_surface_container_high)
                item.ingredientRole.setText(R.string.dish_role_side)
                item.ingredientRole.backgroundTintList = colorList(R.color.hue_surface_container_highest)
                item.ingredientRole.setTextColor(ContextCompat.getColor(this, R.color.hue_on_surface))
            }
        }
    }

    private fun showNutrition(nutrition: DishNutrition?) {
        val energy = nutrition?.energyKcal
        binding.nutritionEnergy.isVisible = energy != null
        binding.nutritionEnergyValue.text = energy?.let {
            getString(R.string.dish_nutrition_kcal_value, nutritionFormat.format(it))
        }

        val macros = listOf(
            R.string.dish_nutrition_protein to nutrition?.proteinGrams,
            R.string.dish_nutrition_carbohydrate to nutrition?.carbohydrateGrams,
            R.string.dish_nutrition_fat to nutrition?.fatGrams,
        ).mapNotNull { (label, value) ->
            value?.let { label to it }
        }
        binding.nutritionMacros.removeAllViews()
        for ((label, grams) in macros) {
            val row = ItemDishNutrientBinding.inflate(layoutInflater, binding.nutritionMacros, true)
            row.nutrientLabel.setText(label)
            row.nutrientValue.text = getString(R.string.dish_nutrition_gram_value, nutritionFormat.format(grams))
        }
        binding.nutritionMacros.isVisible = macros.isNotEmpty()
        binding.nutritionCard.isVisible = energy != null || macros.isNotEmpty()
        binding.nutritionEstimate.isVisible = nutrition?.isAiEstimate == true
    }

    private fun showPlaces(dish: DishDetailContent) {
        binding.placesCard.isVisible = dish.places.isNotEmpty()
        binding.placesList.removeAllViews()
        dish.places.forEach { dishPlace ->
            val place = dishPlace.place
            val item = ItemDishPlaceBinding.inflate(layoutInflater, binding.placesList, true)
            item.placeImage.loadWithShimmer(place.imageUrl)
            item.placeName.text = place.name
            item.placeRatingIcon.isVisible = place.rating != null
            item.placeRating.isVisible = place.rating != null
            item.placeRating.text = place.rating?.let { String.format(Locale.US, "%.1f", it) }
            item.placeAddress.isVisible = !place.address.isNullOrBlank()
            item.placeAddress.text = place.address
            val price = (dishPlace.price ?: place.priceLevel)?.let { formatPrice(it, null) }
            item.placePrice.isVisible = price != null
            item.placePrice.text = price
            item.placeHours.text = place.openingHours.joinToString(", ")
            item.placeSignature.isVisible = dishPlace.isSignature
            item.root.clicks { startPlaceDetailActivity(place.id) }
        }
    }

    private fun showSimilarDishes(dish: DishDetailContent) {
        binding.similarCard.isVisible = dish.similarDishes.isNotEmpty()
        binding.similarList.removeAllViews()
        dish.similarDishes.forEach { similar ->
            val item = ItemDishSimilarBinding.inflate(layoutInflater, binding.similarList, true)
            item.similarImage.loadWithShimmer(similar.imageUrl)
            item.similarName.text = similar.name
            item.similarDescription.isVisible = !similar.description.isNullOrBlank()
            item.similarDescription.text = similar.description
            item.root.clicks { startDishDetailActivity(similar.id) }
        }
    }

    private fun formatPrice(from: Int?, to: Int?): String? = when {
        from != null && to != null && from != to ->
            getString(R.string.dish_price_range, priceFormat.format(from), priceFormat.format(to))
        from != null -> getString(R.string.dish_price_value, priceFormat.format(from))
        to != null -> getString(R.string.dish_price_value, priceFormat.format(to))
        else -> null
    }

    private fun colorList(@ColorRes color: Int) = ColorStateList.valueOf(ContextCompat.getColor(this, color))

    private fun showFavorite(favorite: Boolean, enabled: Boolean) {
        binding.headerFavoriteButton.isSelected = favorite
        binding.heroFavoriteButton.isSelected = favorite
        binding.headerFavoriteButton.isEnabled = enabled
        binding.heroFavoriteButton.isEnabled = enabled
    }

    private fun showFavoriteEvent(event: DishFavoriteEvent) {
        val message = when (event) {
            DishFavoriteEvent.SIGN_IN_REQUIRED -> R.string.favorites_guest_title
            DishFavoriteEvent.SAVE_FAILED -> R.string.home_favorite_failed
        }
        makeToast(message)
    }

    private fun shareDish() {
        val dish = content ?: return
        val places = dish.places.asSequence()
            .map { it.place }
            .filter { it.name.isNotBlank() }
            .distinctBy { it.id }
            .take(2)
            .toList()
        val text = buildList {
            add(dish.name)
            formatPrice(dish.priceFrom, dish.priceTo)?.let { add(getString(R.string.share_price_line, it)) }
            dish.description?.trim()?.takeIf { it.isNotEmpty() }?.let { description ->
                val summary = description.replace(SHARE_WHITESPACE, " ")
                val shortened = if (summary.length <= SHARE_DESCRIPTION_LIMIT) {
                    summary
                } else {
                    summary.take(SHARE_DESCRIPTION_LIMIT).trimEnd { it.isWhitespace() || it.isHighSurrogate() } + "…"
                }
                add(shortened)
            }
            if (places.isNotEmpty()) {
                add("")
                add(getString(R.string.share_dish_places))
                for (place in places) {
                    add(listOfNotNull(place.name, place.address?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" · "))
                    place.googleMapsShareUrl()?.let { add(getString(R.string.share_map_line, it)) }
                }
            }
            add("")
            add(getString(R.string.share_from_huetaste))
        }.joinToString("\n")
        SharePreviewSheet.show(supportFragmentManager, getString(R.string.dish_share_chooser), text)
    }

    override fun onDestroy() {
        binding.heroPager.unregisterOnPageChangeCallback(heroPageCallback)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_HERO_PAGE, binding.heroPager.currentItem)
    }

    companion object {
        const val EXTRA_SCAN_ID = "scan_id"
        const val EXTRA_DISH_ID = "dish_id"
        private const val KEY_HERO_PAGE = "dish_hero_page"
        private const val SHARE_DESCRIPTION_LIMIT = 240
        private val SHARE_WHITESPACE = Regex("\\s+")

        /** Opens the sample dish shown by the static context suggestion screen. */
        fun newIntent(context: Context): Intent = Intent(context, DishDetailActivity::class.java)

        fun newIntent(context: Context, dishId: String): Intent =
            newIntent(context).putExtra(EXTRA_DISH_ID, dishId)

        fun newScanIntent(context: Context, scanId: String): Intent =
            newIntent(context).putExtra(EXTRA_SCAN_ID, scanId)
    }
}
