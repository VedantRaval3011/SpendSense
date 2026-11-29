package app.spendsense.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.repository.ReviewRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class AutomationViewModel @Inject constructor(reviews: ReviewRepository) : ViewModel() {
    val pendingCount: StateFlow<Int> = reviews.observeOpenCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
}
