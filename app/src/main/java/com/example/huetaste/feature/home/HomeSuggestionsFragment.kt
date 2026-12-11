package com.example.huetaste.feature.home

import android.content.Context
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.base.common.base.LsFragment
import com.base.common.extension.clicks
import com.example.huetaste.R
import com.example.huetaste.common.extension.startDishDetailActivity
import com.example.huetaste.common.extension.weatherText
import com.example.huetaste.common.ui.ListSpacingDecoration
import com.example.huetaste.databinding.FragmentHomeSuggestionsBinding
import com.example.huetaste.domain.model.AppError
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class HomeSuggestionsFragment :
    LsFragment<FragmentHomeSuggestionsBinding>(FragmentHomeSuggestionsBinding::inflate) {

    private val viewModel by lazy { ViewModelProvider(requireActivity())[HomeViewModel::class.java] }
    private val dishAdapter = HomeDishAdapter(
        onDishClick = { item -> requireActivity().startDishDetailActivity(item.dish.id) },
        onFavoriteClick = { item -> viewModel.toggleFavorite(item.dish.id) },
        fullWidth = true,
    ).apply {
        stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun onViewCreated() {
        binding.backButton.clicks { requireActivity().onBackPressedDispatcher.onBackPressed() }
        binding.retryButton.clicks { viewModel.retry() }
        binding.dishList.adapter = dishAdapter
        binding.dishList.addItemDecoration(
            ListSpacingDecoration(spanCount = 1, gap = resources.getDimensionPixelSize(R.dimen._12dp)),
        )

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
    }

    private fun render(state: HomeUiState) = with(binding) {
        screenTitle.setText(if (state.isSignedIn) R.string.home_suggested_title else R.string.home_suggested_guest_title)
        screenSubtitle.isVisible = state.isSignedIn
        screenSubtitle.text = state.suggestionsSubtitle(requireContext())

        val dishes = state.dishes
        dishList.isVisible = dishes is HomeDishesState.Content
        loadingIndicator.isVisible = dishes is HomeDishesState.Loading
        messageGroup.isVisible = dishes is HomeDishesState.Empty || dishes is HomeDishesState.Error
        retryButton.isVisible = dishes is HomeDishesState.Error
        when (dishes) {
            HomeDishesState.Empty -> messageText.setText(R.string.home_suggestions_list_empty)
            is HomeDishesState.Error -> messageText.setText(
                if (dishes.error.code == AppError.NETWORK) R.string.ai_chat_error_network else R.string.home_suggestions_error,
            )
            else -> Unit
        }
        dishAdapter.submitList(state.dishItems)
    }

    override fun onDestroyView() {
        binding.dishList.adapter = null
        super.onDestroyView()
    }
}

internal fun HomeUiState.suggestionsSubtitle(context: Context): String {
    if (!isSignedIn) return context.getString(R.string.home_suggested_guest)
    val weather = context.weatherText(this.context?.weather)
    return if (weather == null) context.getString(R.string.home_suggested_taste)
    else context.getString(R.string.home_suggested_weather, weather)
}
