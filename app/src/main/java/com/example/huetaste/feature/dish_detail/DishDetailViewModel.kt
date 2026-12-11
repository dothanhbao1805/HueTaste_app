package com.example.huetaste.feature.dish_detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.huetaste.domain.model.AppError
import com.example.huetaste.domain.model.AuthState
import com.example.huetaste.domain.model.Dish
import com.example.huetaste.domain.model.DishDetail
import com.example.huetaste.domain.model.DishIngredient
import com.example.huetaste.domain.model.DishNutrition
import com.example.huetaste.domain.model.DishPlace
import com.example.huetaste.domain.model.GalleryImage
import com.example.huetaste.domain.model.ScanResult
import com.example.huetaste.domain.model.ScanStatus
import com.example.huetaste.domain.usecase.GetAuthStateUseCase
import com.example.huetaste.domain.usecase.GetDishDetailUseCase
import com.example.huetaste.domain.usecase.GetScanResultUseCase
import com.example.huetaste.domain.usecase.ReportBrokenImageUseCase
import com.example.huetaste.domain.usecase.SetDishFavoriteUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the dish screen shows; [scanStatus] is null when the dish was opened directly from the catalog. */
data class DishDetailContent(
    val dishId: String?,
    val name: String,
    val images: List<GalleryImage>,
    val categoryName: String?,
    val mealTimes: List<String>,
    val tags: List<String>,
    val priceFrom: Int?,
    val priceTo: Int?,
    val description: String?,
    val ingredients: List<DishIngredient>,
    val places: List<DishPlace>,
    val similarDishes: List<Dish>,
    val scanStatus: ScanStatus?,
    val originalName: String = name,
    val nutrition: DishNutrition? = null,
) {
    val isCatalogDish get() = scanStatus == null || scanStatus == ScanStatus.IN_CATALOG
}

sealed interface DishDetailUiState {
    /** Opened without a dish or scan id: the screen keeps its sample content. */
    data object Sample : DishDetailUiState
    data object Loading : DishDetailUiState
    data class Content(
        val content: DishDetailContent,
        val isFavorite: Boolean = false,
        val isSavingFavorite: Boolean = false,
    ) : DishDetailUiState
    data class Error(val error: AppError) : DishDetailUiState
}

enum class DishFavoriteEvent { SIGN_IN_REQUIRED, SAVE_FAILED }

@HiltViewModel
class DishDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val getScanResult: GetScanResultUseCase,
    private val getDishDetail: GetDishDetailUseCase,
    private val reportBrokenImageUseCase: ReportBrokenImageUseCase,
    private val getAuthState: GetAuthStateUseCase,
    private val setDishFavorite: SetDishFavoriteUseCase,
) : ViewModel() {

    // Intent extras arrive as the Activity's default arguments.
    private val scanId: String? = savedState[DishDetailActivity.EXTRA_SCAN_ID]
    private val dishId: String? = savedState[DishDetailActivity.EXTRA_DISH_ID]

    private val _uiState = MutableStateFlow<DishDetailUiState>(
        if (scanId == null && dishId == null) DishDetailUiState.Sample else DishDetailUiState.Loading,
    )
    val uiState: StateFlow<DishDetailUiState> = _uiState.asStateFlow()
    private val _favoriteEvents = Channel<DishFavoriteEvent>(Channel.BUFFERED)
    val favoriteEvents = _favoriteEvents.receiveAsFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    /** Best effort: if the report is lost, the photo is reported again the next time it fails. */
    fun reportBrokenImage(url: String) {
        viewModelScope.launch {
            try {
                reportBrokenImageUseCase(url)
            } catch (e: AppError) {
                // Nothing to show: the photo is already gone from the screen.
            }
        }
    }

    fun load() {
        if (_uiState.value !is DishDetailUiState.Loading && _uiState.value !is DishDetailUiState.Error) return
        if (loadJob?.isActive == true) return
        _uiState.value = DishDetailUiState.Loading
        loadJob = viewModelScope.launch {
            _uiState.value = try {
                if (scanId != null) getScanResult(scanId).toUiState()
                else getDishDetail(requireNotNull(dishId)).toUiState()
            } catch (e: AppError) {
                DishDetailUiState.Error(e)
            }
        }
    }

    fun toggleFavorite() {
        val state = _uiState.value as? DishDetailUiState.Content ?: return
        val id = state.content.dishId ?: return
        if (state.isSavingFavorite) return

        val updated = state.copy(isFavorite = !state.isFavorite)
        _uiState.value = state.copy(isSavingFavorite = true)
        viewModelScope.launch {
            try {
                if (getAuthState() != AuthState.SIGNED_IN) {
                    _uiState.value = state
                    _favoriteEvents.send(DishFavoriteEvent.SIGN_IN_REQUIRED)
                    return@launch
                }
                _uiState.value = updated.copy(isSavingFavorite = true)
                setDishFavorite(id, updated.isFavorite)
                _uiState.value = updated
            } catch (e: AppError) {
                if (!updated.isFavorite && e.code == AppError.FAVORITE_NOT_FOUND) {
                    _uiState.value = updated
                    return@launch
                }
                _uiState.value = state
                _favoriteEvents.send(DishFavoriteEvent.SAVE_FAILED)
            }
        }
    }

    private fun ScanResult.toUiState(): DishDetailUiState.Content {
        val detail = dish
        return if (status == ScanStatus.IN_CATALOG && detail != null) {
            detail.toUiState(fallbackImage = imageUrl, scanStatus = status)
        } else {
            // Only the recognition result is known; the photo the user took stands in for the dish image.
            DishDetailUiState.Content(
                content = DishDetailContent(
                    dishId = null,
                    name = recognizedName,
                    images = listOf(GalleryImage(url = imageUrl, thumbnailUrl = null, source = null)),
                    categoryName = null,
                    mealTimes = emptyList(),
                    tags = emptyList(),
                    priceFrom = null,
                    priceTo = null,
                    description = shortDescription,
                    ingredients = emptyList(),
                    places = emptyList(),
                    similarDishes = similarDishes,
                    scanStatus = status,
                ),
            )
        }
    }

    private fun DishDetail.toUiState(
        fallbackImage: String? = null,
        scanStatus: ScanStatus? = null,
    ) = DishDetailUiState.Content(
        content = DishDetailContent(
            dishId = dish.id,
            name = dish.name,
            originalName = dish.originalName,
            // The photo the user took stands in when the catalog has no picture of the dish.
            images = images.ifEmpty {
                listOfNotNull((dish.imageUrl ?: fallbackImage)?.let { GalleryImage(url = it, thumbnailUrl = null, source = null) })
            },
            categoryName = categoryName,
            mealTimes = dish.mealTimes,
            tags = tastes + diets,
            priceFrom = dish.priceFrom,
            priceTo = dish.priceTo,
            description = dish.description,
            ingredients = ingredients,
            nutrition = nutrition,
            places = places,
            similarDishes = emptyList(),
            scanStatus = scanStatus,
        ),
        isFavorite = isFavorite,
    )
}
