package com.example.huetaste.feature.search

import android.view.LayoutInflater
import android.view.inputmethod.EditorInfo
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.base.common.base.LsFragment
import com.base.common.extension.clicks
import com.base.common.extension.hideKeyboard
import com.base.common.extension.makeToast
import com.example.huetaste.R
import com.example.huetaste.common.extension.openMap
import com.example.huetaste.common.extension.startDishDetailActivity
import com.example.huetaste.common.extension.startPlaceDetailActivity
import com.example.huetaste.common.ui.ListSpacingDecoration
import com.example.huetaste.common.ui.bindNotificationBell
import com.example.huetaste.common.ui.bindProfileAvatar
import com.example.huetaste.common.ui.LocationAccess
import com.example.huetaste.common.ui.showArea
import com.example.huetaste.common.ui.showAvatar
import com.example.huetaste.databinding.FragmentSearchBinding
import com.example.huetaste.databinding.ItemSearchRecentBinding
import com.example.huetaste.domain.model.AppError
import com.example.huetaste.domain.model.UserProfile
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * The search tab: a search box with one filter button, dishes from `GET /mon-an` and places from `GET /dia-diem`.
 * Every filter lives in [SearchFilterSheet]. The ViewModel owns every query and filter, so switching tabs or rotating
 * keeps them.
 */
@AndroidEntryPoint
class SearchFragment : LsFragment<FragmentSearchBinding>(FragmentSearchBinding::inflate) {
    private val viewModel by lazy { ViewModelProvider(this)[SearchViewModel::class.java] }

    private val resultAdapter = SearchResultAdapter(
        onDishClick = { item ->
            viewModel.onResultOpened()
            requireActivity().startDishDetailActivity(item.dish.id)
        },
        onDishFavorite = { item -> viewModel.toggleDishFavorite(item.dish.id) },
        onPlaceClick = { item ->
            viewModel.onResultOpened()
            requireActivity().startPlaceDetailActivity(item.place.id)
        },
        onPlaceFavorite = { item -> viewModel.togglePlaceFavorite(item.place.id) },
        onDirections = { item -> requireContext().openMap(item.place) },
    )

    private val locationAccess = LocationAccess(
        fragment = this,
        onPermissionResult = { granted -> viewModel.refreshLocation(openSettingsIfOff = granted) },
        onSettingsClosed = { viewModel.refreshLocation() },
        onChangedElsewhere = { viewModel.refreshLocation() },
    )

    private val loadMoreListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            val layout = recyclerView.layoutManager as? LinearLayoutManager ?: return
            if (dy > 0 && layout.findLastVisibleItemPosition() >= resultAdapter.itemCount - LOAD_MORE_AHEAD) {
                viewModel.loadMore()
            }
        }
    }

    /** What the empty or error block's button does right now. */
    private var primaryAction: (() -> Unit)? = null

    private var shownUser: UserProfile? = null
    private var shownRecent: List<String>? = null

    override fun onViewCreated() {
        with(binding) {
            resultList.layoutManager = LinearLayoutManager(requireContext())
            resultList.adapter = resultAdapter
            resultList.addItemDecoration(ListSpacingDecoration(1, resources.getDimensionPixelSize(R.dimen._12dp)))
            resultList.addOnScrollListener(loadMoreListener)

            header.locationGroup.clicks {
                locationAccess.onAreaClicked(viewModel.uiState.value.location) { viewModel.refreshLocation() }
            }
            bindNotificationBell(header)
            bindProfileAvatar(header)

            searchInput.doAfterTextChanged { viewModel.setQuery(it?.toString().orEmpty()) }
            searchInput.setOnEditorActionListener { view, actionId, _ ->
                if (actionId != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
                view.clearFocus()
                hideKeyboard()
                viewModel.submit()
                true
            }
            searchClear.clicks { searchInput.setText("") }
            filterButton.clicks {
                viewModel.openFilters()
                SearchFilterSheet.show(childFragmentManager)
            }

            tabDishes.clicks { viewModel.selectTab(SearchTab.DISHES) }
            tabPlaces.clicks { viewModel.selectTab(SearchTab.PLACES) }

            recentClear.clicks { viewModel.clearRecentSearches() }
            messagePrimary.clicks { primaryAction?.invoke() }
        }

        // Kept by the fragment manager until this tab can take it, so a category tapped before it is ready still lands.
        parentFragmentManager.setFragmentResultListener(REQUEST_CATEGORY, viewLifecycleOwner) { _, result ->
            result.getString(RESULT_CATEGORY_ID)?.let(viewModel::showCategory)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect(::render) }
                launch { viewModel.events.collect(::onEvent) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            // Hearts change on other screens, so every return to this tab reads them again.
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refreshFavorites() }
        }
    }

    private fun searchFor(term: String) {
        binding.searchInput.clearFocus()
        hideKeyboard()
        viewModel.searchFor(term)
    }

    private fun onEvent(event: SearchEvent) {
        when (event) {
            SearchEvent.AskLocationPermission -> locationAccess.requestPermission()
            SearchEvent.OpenLocationSettings -> locationAccess.openLocationSettings()
            SearchEvent.LocationUnavailable -> requireContext().makeToast(R.string.search_location_unavailable)
            SearchEvent.LoadMoreFailed -> requireContext().makeToast(R.string.search_load_more_failed)
            SearchEvent.FavoriteFailed -> requireContext().makeToast(R.string.search_favorite_failed)
        }
    }

    private fun render(state: SearchUiState) = with(binding) {
        header.showArea(state.location, R.string.search_header_subtitle)
        if (state.user != null && state.user != shownUser) {
            shownUser = state.user
            header.showAvatar(state.user.avatarUrl)
        }

        // Typing changes the state first, so only an outside change (a recent search, a restore) rewrites the box.
        if (searchInput.text?.toString() != state.query) {
            searchInput.setText(state.query)
            searchInput.setSelection(state.query.length)
        }
        searchClear.isVisible = state.query.isNotEmpty()

        val activeFilters = state.filters.activeCount(state.tab)
        filterButton.isSelected = activeFilters > 0
        filterButton.text = if (activeFilters > 0) {
            getString(R.string.search_filter_button_count, activeFilters)
        } else {
            getString(R.string.search_filter_button)
        }

        val onDishes = state.tab == SearchTab.DISHES
        tabDishes.isSelected = onDishes
        tabPlaces.isSelected = !onDishes

        val content = state.content
        resultBar.isVisible = content == SearchContent.Results
        resultCount.text = getString(R.string.search_result_count, state.total)

        resultList.isVisible = content == SearchContent.Results
        stateScroll.isVisible = content != SearchContent.Results
        initialBlock.isVisible = content == SearchContent.Initial
        skeletonBlock.isVisible = content == SearchContent.Loading
        // With no recent searches the start screen would be blank, so it shows a hint instead.
        val showHint = content == SearchContent.Initial && state.recent.isEmpty()
        messageBlock.isVisible = content == SearchContent.Empty || content is SearchContent.Error || showHint
        when (content) {
            SearchContent.Initial -> {
                showRecent(state.recent)
                if (showHint) {
                    showMessage(
                        icon = R.drawable.ic_search,
                        title = R.string.search_initial_title,
                        message = getString(R.string.search_initial_message),
                        action = null,
                    )
                }
            }
            SearchContent.Empty -> showMessage(
                icon = R.drawable.ic_soup_kitchen,
                title = R.string.search_empty_title,
                message = state.query.trim().takeIf { it.isNotEmpty() }
                    ?.let { getString(R.string.search_empty_query_message, it) }
                    ?: getString(R.string.search_empty_message),
                action = null,
            )
            is SearchContent.Error -> showError(content.error)
            else -> Unit
        }

        resultAdapter.submitList(resultItems(state))
    }

    /** The recent searches are rebuilt only when the list changes; the card hides when there are none. */
    private fun showRecent(recent: List<String>) = with(binding) {
        recentCard.isVisible = recent.isNotEmpty()
        if (recent == shownRecent) return@with
        shownRecent = recent
        recentList.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())
        recent.forEach { term ->
            val row = ItemSearchRecentBinding.inflate(inflater, recentList, false)
            row.recentTerm.text = term
            row.recentTerm.clicks { searchFor(term) }
            row.recentRemove.contentDescription = getString(R.string.search_recent_remove_cd, term)
            row.recentRemove.clicks { viewModel.removeRecentSearch(term) }
            recentList.addView(row.root)
        }
    }

    private fun showError(error: AppError) {
        showMessage(
            icon = R.drawable.ic_cloud_off,
            title = R.string.search_error_title,
            message = getString(
                if (error.code == AppError.NETWORK) R.string.ai_chat_error_network else R.string.search_error_message,
            ),
            action = getString(R.string.search_retry),
            actionIcon = R.drawable.ic_refresh,
            onAction = { viewModel.retry() },
        )
    }

    private fun showMessage(
        @DrawableRes icon: Int,
        @StringRes title: Int,
        message: String,
        action: String?,
        @DrawableRes actionIcon: Int = 0,
        onAction: (() -> Unit)? = null,
    ) = with(binding) {
        messageIcon.setImageResource(icon)
        messageTitle.setText(title)
        messageText.text = message
        messagePrimary.isVisible = action != null
        messagePrimary.text = action
        messagePrimary.setCompoundDrawablesRelativeWithIntrinsicBounds(actionIcon, 0, 0, 0)
        primaryAction = onAction
    }

    private fun resultItems(state: SearchUiState): List<SearchResultItem> {
        if (state.content != SearchContent.Results) return emptyList()
        val rows: List<SearchResultItem> = when (state.tab) {
            SearchTab.DISHES -> state.dishes.map {
                SearchResultItem.Dish(it, it.dish.id in state.favoriteDishIds, state.isSignedIn)
            }
            SearchTab.PLACES -> state.places.map {
                SearchResultItem.Place(it, it.place.id in state.favoritePlaceIds, state.isSignedIn)
            }
        }
        return if (state.isLoadingMore) rows + SearchResultItem.LoadingMore else rows
    }

    override fun onDestroyView() {
        binding.resultList.removeOnScrollListener(loadMoreListener)
        binding.resultList.adapter = null
        primaryAction = null
        shownUser = null
        shownRecent = null
        super.onDestroyView()
    }

    companion object {
        /** Sent by the main screen with [RESULT_CATEGORY_ID]: show the dishes of that category. */
        const val REQUEST_CATEGORY = "search_show_category"
        const val RESULT_CATEGORY_ID = "category_id"
        private const val LOAD_MORE_AHEAD = 4
    }
}
