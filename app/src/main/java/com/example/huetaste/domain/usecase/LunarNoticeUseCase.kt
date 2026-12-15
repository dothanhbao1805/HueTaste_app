package com.example.huetaste.domain.usecase

import com.example.huetaste.domain.repository.NotificationRepository
import javax.inject.Inject

class LunarNoticeUseCase @Inject constructor(private val repository: NotificationRepository) {
    suspend fun wasShown(date: String) = repository.wasLunarNoticeShown(date)
    suspend fun markShown(date: String) = repository.markLunarNoticeShown(date)
}
