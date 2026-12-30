package com.example.huetaste.feature.place_detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.huetaste.domain.model.AppError
import com.example.huetaste.domain.model.PlaceDetail
import com.example.huetaste.domain.model.ReviewPage
import com.example.huetaste.domain.usecase.GetPlaceDetailUseCase
import com.example.huetaste.domain.usecase.GetPlaceReviewsUseCase
import com.example.huetaste.domain.usecase.SetPlaceFavoriteUseCase
import com.example.huetaste.domain.usecase.SubmitPlaceReportUseCase
import com.example.huetaste.domain.usecase.SubmitPlaceReviewUseCase
import com.example.huetaste.domain.usecase.ReportBrokenImageUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the place screen shows once the place has loaded. */
data class PlaceDetailContent(
    val detail: PlaceDetail,
    val isFavorite: Boolean,
    /** Latest page with the reviews accumulated so far. Null indicates a failed first-page request. */
    val reviewPage: ReviewPage?,
    val isLoadingReviews: Boolean = false,
) {
    // Older servers omit the separate averages. Never average just a subset of the reviews.
    val hueTasteRating: Double?
        get() {
            val page = reviewPage ?: return null
            page.hueTasteRating?.let { return it }
            if (page.total == 0 || page.reviews.size != page.total) return null
            return page.reviews.sumOf { it.rating }.toDouble() / page.total
        }
}

sealed interface PlaceDetailUiState {
    data object Loading : PlaceDetailUiState
    data class Content(val content: PlaceDetailContent) : PlaceDetailUiState
    data class Error(val error: AppError) : PlaceDetailUiState
}

/** Progress of the review being written in the review sheet. */
sealed interface ReviewSubmitState {
    data object Idle : ReviewSubmitState
    data object Submitting : ReviewSubmitState
    data class Failed(val error: AppError) : ReviewSubmitState
    data object Submitted : ReviewSubmitState
}

/** Progress of the report being written in the report sheet. */
sealed interface ReportSubmitState {
    data object Idle : ReportSubmitState
    data object Submitting : ReportSubmitState
    data class Failed(val error: AppError) : ReportSubmitState
    data object Submitted : ReportSubmitState
}

/** One-off messages for the screen. */
sealed interface PlaceDetailEvent {
    data object FavoriteFailed : PlaceDetailEvent
    data object ReviewSubmitted : PlaceDetailEvent
    data object ReportSubmitted : PlaceDetailEvent
}

@HiltViewModel
class PlaceDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val getPlaceDetail: GetPlaceDetailUseCase,
    private val getPlaceReviews: GetPlaceReviewsUseCase,
    private val submitPlaceReview: SubmitPlaceReviewUseCase,
    private val setPlaceFavorite: SetPlaceFavoriteUseCase,
    private val submitPlaceReport: SubmitPlaceReportUseCase,
    private val reportBrokenImageUseCase: ReportBrokenImageUseCase,
) : ViewModel() {

    // Intent extras arrive as the Activity's default arguments.
    private val placeId: String = requireNotNull(savedState[PlaceDetailActivity.EXTRA_PLACE_ID]) {
        "PlaceDetailActivity needs EXTRA_PLACE_ID"
    }

    private val _uiState = MutableStateFlow<PlaceDetailUiState>(PlaceDetailUiState.Loading)
    val uiState: StateFlow<PlaceDetailUiState> = _uiState.asStateFlow()

    private val _reviewState = MutableStateFlow<ReviewSubmitState>(ReviewSubmitState.Idle)
    val reviewState: StateFlow<ReviewSubmitState> = _reviewState.asStateFlow()

    private val _reportState = MutableStateFlow<ReportSubmitState>(ReportSubmitState.Idle)
    val reportState: StateFlow<ReportSubmitState> = _reportState.asStateFlow()

    private val _events = Channel<PlaceDetailEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var loadJob: Job? = null
    private var reviewsJob: Job? = null
    private var favoriteJob: Job? = null
    private var submitJob: Job? = null
    private var reportJob: Job? = null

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
        if (loadJob?.isActive == true) return
        _uiState.value = PlaceDetailUiState.Loading
        loadJob = viewModelScope.launch {
            _uiState.value = try {
                coroutineScope {
                    val detail = async { getPlaceDetail(placeId) }
                    // The reviews are secondary: the place still shows when they cannot be loaded.
                    val reviews = async { firstReviewPage() }
                    val place = detail.await()
                    PlaceDetailUiState.Content(PlaceDetailContent(place, place.isFavorite, reviews.await()))
                }
            } catch (e: AppError) {
                PlaceDetailUiState.Error(e)
            }
        }
    }

    fun loadMoreReviews() {
        val content = currentContent() ?: return
        if (content.isLoadingReviews) return
        val previous = content.reviewPage
        if (previous == null) {
            refreshReviews()
            return
        }
        if (!previous.hasMore) return
        updateContent { it.copy(isLoadingReviews = true) }
        reviewsJob = viewModelScope.launch {
            try {
                val next = getPlaceReviews(placeId, previous.page + 1)
                val merged = (previous.reviews + next.reviews).distinctBy { it.id }
                updateContent { it.copy(reviewPage = next.copy(reviews = merged), isLoadingReviews = false) }
            } catch (e: AppError) {
                // Keep the existing page and let the user retry pagination.
                updateContent { it.copy(isLoadingReviews = false) }
            }
        }
    }

    fun toggleFavorite() {
        val content = currentContent() ?: return
        if (favoriteJob?.isActive == true) return
        val favorite = !content.isFavorite
        updateContent { it.copy(isFavorite = favorite) }
        favoriteJob = viewModelScope.launch {
            try {
                setPlaceFavorite(placeId, favorite)
            } catch (e: AppError) {
                // Removing a favorite the backend never had already gives the user the state they asked for.
                if (!favorite && e.code == AppError.FAVORITE_NOT_FOUND) return@launch
                updateContent { it.copy(isFavorite = !favorite) }
                _events.send(PlaceDetailEvent.FavoriteFailed)
            }
        }
    }

    fun submitReview(rating: Int, text: String) {
        if (submitJob?.isActive == true) return
        _reviewState.value = ReviewSubmitState.Submitting
        submitJob = viewModelScope.launch {
            try {
                submitPlaceReview(placeId, rating, text.trim().ifEmpty { null })
                _reviewState.value = ReviewSubmitState.Submitted
                refreshReviews()
            } catch (e: AppError) {
                _reviewState.value = ReviewSubmitState.Failed(e)
            }
        }
    }

    /** Called by the review sheet once it has reacted to [ReviewSubmitState.Submitted] or [ReviewSubmitState.Failed]. */
    fun acknowledgeReviewResult() {
        if (_reviewState.value is ReviewSubmitState.Submitted) _events.trySend(PlaceDetailEvent.ReviewSubmitted)
        if (_reviewState.value !is ReviewSubmitState.Submitting) _reviewState.value = ReviewSubmitState.Idle
    }

    /** Sends the report; [reason] is the label the user picked, shown as is to the admins. */
    fun submitReport(reason: String, description: String, dishIds: List<String>) {
        if (reportJob?.isActive == true) return
        _reportState.value = ReportSubmitState.Submitting
        reportJob = viewModelScope.launch {
            try {
                submitPlaceReport(placeId, reason, description.trim().ifEmpty { null }, dishIds)
                _reportState.value = ReportSubmitState.Submitted
            } catch (e: AppError) {
                _reportState.value = ReportSubmitState.Failed(e)
            }
        }
    }

    /** Called by the report sheet once it has reacted to [ReportSubmitState.Submitted] or [ReportSubmitState.Failed]. */
    fun acknowledgeReportResult() {
        if (_reportState.value is ReportSubmitState.Submitted) _events.trySend(PlaceDetailEvent.ReportSubmitted)
        if (_reportState.value !is ReportSubmitState.Submitting) _reportState.value = ReportSubmitState.Idle
    }

    private suspend fun firstReviewPage(): ReviewPage? = try {
        getPlaceReviews(placeId, FIRST_PAGE)
    } catch (e: AppError) {
        null
    }

    private fun refreshReviews() {
        // A page requested before the POST must not overwrite the new scores or reviews.
        reviewsJob?.cancel()
        updateContent { it.copy(isLoadingReviews = true) }
        reviewsJob = viewModelScope.launch {
            val page = firstReviewPage()
            updateContent { it.copy(reviewPage = page, isLoadingReviews = false) }
        }
    }

    private fun currentContent(): PlaceDetailContent? = (_uiState.value as? PlaceDetailUiState.Content)?.content

    private fun updateContent(transform: (PlaceDetailContent) -> PlaceDetailContent) {
        _uiState.update { state ->
            if (state is PlaceDetailUiState.Content) PlaceDetailUiState.Content(transform(state.content)) else state
        }
    }

    private companion object {
        const val FIRST_PAGE = 1
    }
}
