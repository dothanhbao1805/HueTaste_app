package com.example.huetaste.feature.search

import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.base.common.base.LsBottomSheet
import com.base.common.extension.clicks
import com.example.huetaste.R
import com.example.huetaste.common.extension.applySheetHeight
import com.example.huetaste.common.ui.bindChips
import com.example.huetaste.databinding.SheetSearchFiltersBinding
import com.example.huetaste.domain.model.DishSort
import com.example.huetaste.domain.model.PlaceArea
import com.google.android.material.slider.Slider
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * The filters of the tab on screen. Changes go to the search ViewModel's draft, so they survive rotation, and only
 * "Áp dụng" runs the search.
 */
@AndroidEntryPoint
class SearchFilterSheet : LsBottomSheet<SheetSearchFiltersBinding>(SheetSearchFiltersBinding::inflate) {
    // The search tab's ViewModel: the sheet is always shown on that fragment's child fragment manager.
    private val viewModel by lazy { ViewModelProvider(requireParentFragment())[SearchViewModel::class.java] }

    private val radiusListener = Slider.OnChangeListener { _, value, fromUser ->
        if (fromUser) viewModel.editDraft { it.copy(radiusKm = value.toInt()) }
    }

    override fun isFull(): Boolean = false

    override fun isAdjustResize(): Boolean = false

    override fun onViewCreated() {
        with(binding) {
            root.applySheetHeight()
            radiusSlider.valueTo = SearchFilters.MAX_RADIUS_KM.toFloat()
            radiusSlider.addOnChangeListener(radiusListener)
            filterClose.clicks { dismiss() }
            ingredientButton.clicks {
                IngredientFilterSheet.show(childFragmentManager, viewModel.uiState.value.draftFilters.ingredients)
            }
            nearMeChip.clicks { viewModel.editDraft { it.copy(nearMe = !it.nearMe) } }
            filterReset.clicks { viewModel.resetDraft() }
            filterApply.clicks {
                viewModel.applyDraft()
                dismiss()
            }
        }
        childFragmentManager.setFragmentResultListener(IngredientFilterSheet.RESULT_KEY, viewLifecycleOwner) { _, result ->
            val names = result.getStringArrayList(IngredientFilterSheet.RESULT_INGREDIENTS).orEmpty()
            viewModel.editDraft { it.copy(ingredients = names) }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
    }

    private fun render(state: SearchUiState) = with(binding) {
        val draft = state.draftFilters
        val onDishes = state.tab == SearchTab.DISHES
        dishSection.isVisible = onDishes
        placeSection.isVisible = !onDishes

        val categories = listOf(null to getString(R.string.search_filter_all)) + state.categories.map { it.id to it.name }
        categoryGroup.bindChips(categories, { it.first ?: ALL_KEY }, { it.second }, { it.first == draft.categoryId }) {
            viewModel.editDraft { filters -> filters.copy(categoryId = it.first) }
        }
        ingredientButton.text = if (draft.ingredients.isEmpty()) {
            getString(R.string.search_ingredient_pick)
        } else {
            getString(R.string.search_ingredient_selected, draft.ingredients.size, draft.ingredients.joinToString(", "))
        }
        sortGroup.bindChips(DishSort.entries, { it.name }, { getString(it.label) }, { it == draft.sort }) {
            viewModel.editDraft { filters -> filters.copy(sort = it) }
        }

        nearMeChip.isSelected = draft.nearMe
        radiusBlock.isVisible = draft.nearMe
        val radius = draft.radiusKm.coerceIn(1, SearchFilters.MAX_RADIUS_KM)
        if (radiusSlider.value.toInt() != radius) radiusSlider.value = radius.toFloat()
        radiusValue.text = getString(R.string.search_radius_value, radius)
        val areas = listOf<PlaceArea?>(null) + PlaceArea.entries
        areaGroup.bindChips(areas, { it?.name ?: ALL_KEY }, { getString(it.label) }, { it == draft.area }) {
            viewModel.editDraft { filters -> filters.copy(area = it) }
        }
    }

    @get:StringRes
    private val DishSort.label
        get() = when (this) {
            DishSort.POPULAR -> R.string.search_sort_popular
            DishSort.NAME -> R.string.search_sort_name
            DishSort.PRICE_LOW -> R.string.search_sort_price
        }

    @get:StringRes
    private val PlaceArea?.label
        get() = when (this) {
            null -> R.string.search_filter_all
            PlaceArea.CO_DO -> R.string.search_area_co_do
            PlaceArea.BO_BAC -> R.string.search_area_bo_bac
            PlaceArea.BO_NAM -> R.string.search_area_bo_nam
        }

    override fun onDestroyView() {
        binding.radiusSlider.removeOnChangeListener(radiusListener)
        super.onDestroyView()
    }

    companion object {
        private const val TAG = "SearchFilterSheet"
        private const val ALL_KEY = "all"

        fun show(manager: FragmentManager) {
            if (manager.findFragmentByTag(TAG) == null) SearchFilterSheet().show(manager, TAG)
        }
    }
}
